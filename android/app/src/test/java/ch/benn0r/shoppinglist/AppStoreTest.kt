package ch.benn0r.shoppinglist

import ch.benn0r.shoppinglist.data.AppStore
import ch.benn0r.shoppinglist.data.CloudService
import ch.benn0r.shoppinglist.data.GoogleSignInCredential
import ch.benn0r.shoppinglist.data.InviteLink
import ch.benn0r.shoppinglist.data.MemoryCredentialVault
import ch.benn0r.shoppinglist.data.ServerEvent
import ch.benn0r.shoppinglist.model.ProviderConfiguration
import ch.benn0r.shoppinglist.model.ProviderItem
import ch.benn0r.shoppinglist.model.ProviderKind
import ch.benn0r.shoppinglist.model.ProviderList
import ch.benn0r.shoppinglist.model.ShoppingItem
import ch.benn0r.shoppinglist.model.StorageMode
import ch.benn0r.shoppinglist.model.SyncTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class AppStoreTest {
    private lateinit var file: File
    private val vault = MemoryCredentialVault()
    private val providers = mutableMapOf<ProviderKind, FakeProvider>()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        file = File.createTempFile("shopping-list", ".json").also { it.delete() }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        file.delete()
    }

    private fun TestScope.store(cloud: CloudService = CloudService({ "https://cloud.invalid" })) = AppStore(
        storageFile = file, vault = vault, scope = backgroundScope,
        providerFactory = { kind, _ -> providers.getOrPut(kind) { FakeProvider() } },
        cloudService = cloud,
    )

    private fun AppStore.enable(kind: ProviderKind, secret: String = "key") =
        updateProvider(kind, ProviderConfiguration(enabled = true, serverURL = "https://x.invalid", secret = secret))

    @Test
    fun freshInstallStartsWithOneListAndOneTapShopping() = runTest {
        val store = store()
        assertEquals(listOf("Groceries"), store.lists.map { it.name })
        assertTrue(store.oneTapShopping)
        assertTrue(store.needsModeChoice)
    }

    @Test
    fun stateAndSecretsSurviveARestart() = runTest {
        val store = store()
        store.addItem("Milk")
        store.enable(ProviderKind.server, secret = "slt_secret")
        store.chooseOffline()
        store.flushPersistence()
        assertFalse("Secrets stay out of the JSON file", file.readText().contains("slt_secret"))
        val reloaded = store()
        assertEquals(listOf("Milk"), reloaded.activeItems.map { it.label })
        assertEquals("slt_secret", reloaded.providerConfigurations[ProviderKind.server]?.secret)
        assertEquals(StorageMode.offline, reloaded.storageMode)
    }

    @Test
    fun oneTapCheckOffRemovesAndUndoRestores() = runTest {
        val store = store()
        store.addItem("Bread")
        store.addItem("Milk")
        val bread = store.activeItems.first()
        store.checkOff(bread)
        assertEquals(listOf("Milk"), store.activeItems.map { it.label })
        store.undoCheckOff(bread)
        assertEquals(setOf("Bread", "Milk"), store.activeItems.map { it.label }.toSet())
        assertEquals(bread.id, store.activeItems.first { it.label == "Bread" }.id)
    }

    @Test
    fun shoppingTripBuysAndRestoresItems() = runTest {
        val store = store()
        store.addItem("Soap")
        store.createStore("Market")
        store.startShopping(store.stores.first(), setOf(store.activeListID))
        store.checkOff(store.activeItems.first())
        assertEquals(listOf("Soap"), store.activeSession?.purchasedItems?.map { it.item.label })
        store.restore(store.activeSession!!.purchasedItems.first())
        assertEquals(listOf("Soap"), store.activeItems.map { it.label })
        store.finishShopping()
        assertNull(store.activeSession)
    }

    @Test
    fun syncUploadsLocalItemsLinksMatchesAndAddsRemoteOnes() = runTest {
        val store = store()
        store.enable(ProviderKind.server)
        val list = store.createList("Server", SyncTarget(ProviderKind.server, "s1", "S"))
        val provider = providers.getOrPut(ProviderKind.server) { FakeProvider() }
        provider.items["s1"] = mutableListOf(ProviderItem("x1", "Eggs"))
        store.updateList(list)
        store.selectList(list.id)
        provider.failing = true
        store.addItem("Milk") // fails to upload, stays local
        store.errorMessage = null
        provider.failing = false
        store.sync()
        val items = store.items[list.id].orEmpty()
        assertEquals(setOf("Milk", "Eggs"), items.map { it.label }.toSet())
        assertTrue(items.all { it.remoteItemID != null })
        assertEquals("milk", items.first { it.label == "Milk" }.iconName)
    }

    @Test
    fun syncResultKeepsItemsAddedAndRemovedWhileItRan() {
        val a = ShoppingItem(label = "A", sourceListID = "l")
        val b = ShoppingItem(label = "B", sourceListID = "l")
        val c = ShoppingItem(label = "C", sourceListID = "l")
        val remote = ShoppingItem(label = "Remote", sourceListID = "l")
        // B was removed during the sync, C added.
        val merged = AppStore.merge(listOf(a, b, remote), current = listOf(a, c), snapshot = listOf(a, b))
        assertEquals(listOf("A", "Remote", "C"), merged.map { it.label })
    }

    @Test
    fun goingOnlineMovesLocalListsAndAddsCloudLists() = runTest {
        val store = store()
        store.addItem("Milk")
        store.createList("Party")
        val bring = store.createList("Bring", SyncTarget(ProviderKind.bring, "b1", "B"))
        store.enable(ProviderKind.cloud)
        store.cloudAccount = ch.benn0r.shoppinglist.model.CloudAccount("u1", "g1", "Alex")
        val cloud = providers.getOrPut(ProviderKind.cloud) { FakeProvider() }
        cloud.lists += listOf(ProviderList("r9", "groceries"), ProviderList("r5", "Work"))
        store.goOnline()
        assertEquals(StorageMode.online, store.storageMode)
        assertEquals(listOf("Groceries", "Party", "Bring", "Work"), store.lists.map { it.name })
        assertEquals("r9", store.lists[0].syncTarget?.remoteListID)
        assertEquals(ProviderKind.bring, store.lists.first { it.id == bring.id }.syncTarget?.provider)
        assertTrue("Online keeps no local lists", store.lists.all { it.syncTarget != null })
        assertTrue("Milk was uploaded", cloud.items["r9"].orEmpty().any { it.label == "Milk" })
    }

    @Test
    fun signOutKeepsCloudListsLocally() = runTest {
        val store = store()
        store.enable(ProviderKind.cloud)
        store.cloudAccount = ch.benn0r.shoppinglist.model.CloudAccount("u1")
        store.storageMode = StorageMode.online
        val list = store.createList("Cloud", SyncTarget(ProviderKind.cloud, "c1", "Cloud"))
        store.signOutOfCloud()
        assertNull(store.lists.first { it.id == list.id }.syncTarget)
        assertEquals(StorageMode.offline, store.storageMode)
        assertFalse(store.isCloudSignedIn)
    }

    @Test
    fun liveEventsSyncRenameAndDeleteCloudLists() = runTest {
        val store = store()
        store.enable(ProviderKind.cloud)
        store.storageMode = StorageMode.online
        val party = store.createList("Party", SyncTarget(ProviderKind.cloud, "c1", "Party"))
        providers.getOrPut(ProviderKind.cloud) { FakeProvider() }.items["c1"] = mutableListOf(ProviderItem("i1", "Cake"))
        store.handle(ServerEvent("item.created", """{"item":{"id":"i1","listId":"c1"}}"""), ProviderKind.cloud)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(listOf("Cake"), store.items[party.id]?.map { it.label })
        store.handle(ServerEvent("list.updated", """{"list":{"id":"c1","name":"Birthday"}}"""), ProviderKind.cloud)
        assertEquals("Birthday", store.lists.first { it.id == party.id }.name)
        store.handle(ServerEvent("list.deleted", """{"id":"c1"}"""), ProviderKind.cloud)
        assertTrue(store.lists.none { it.id == party.id })
    }

    @Test
    fun googleSignInSendsTheIdTokenAndStoresTheAccount() = runTest {
        val server = MockWebServer()
        server.start()
        server.enqueue(MockResponse.Builder().code(200).body("""{"token":"slt_session","user":{"id":"u1","name":"Alex"}}""").build())
        val store = store(CloudService({ server.url("/").toString() }))
        store.signInToCloud(GoogleSignInCredential("g1", "id-token", "Alex"))
        val request = server.takeRequest()
        assertEquals("/api/v1/auth/google", request.url.encodedPath)
        assertTrue(request.body!!.utf8().contains("\"idToken\":\"id-token\""))
        assertTrue(store.isCloudSignedIn)
        assertEquals("slt_session", store.providerConfigurations[ProviderKind.cloud]?.secret)
        server.close()
    }

    @Test
    fun inviteLinks() {
        assertEquals("abc123", InviteLink.token("https://shopping-list.tueftli.com/app/invite/abc123"))
        assertEquals("abc123", InviteLink.token("shoppinglist://invite/abc123"))
        assertNull(InviteLink.token("https://example.com/invite/abc"))
        assertNull(InviteLink.token("shoppinglist://lists/abc"))
    }
}
