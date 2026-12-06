package ch.benn0r.shoppinglist

import ch.benn0r.shoppinglist.data.ProviderError
import ch.benn0r.shoppinglist.data.ShoppingListServerProvider
import ch.benn0r.shoppinglist.model.ProviderConfiguration
import ch.benn0r.shoppinglist.model.ShoppingItem
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class ServerProviderTest {
    private val server = MockWebServer()
    private lateinit var provider: ShoppingListServerProvider

    @Before
    fun setUp() {
        server.start()
        provider = ShoppingListServerProvider(ProviderConfiguration(true, server.url("/").toString(), secret = "slt_key"))
    }

    @After
    fun tearDown() = server.close()

    private fun respond(body: String, code: Int = 200) =
        server.enqueue(MockResponse.Builder().code(code).body(body).build())

    @Test
    fun listsSendBearerTokenAndDecodeEnvelope() = runTest {
        respond("""{"items":[{"id":"l1","name":"Groceries"}]}""")
        assertEquals(listOf("Groceries"), provider.lists().map { it.name })
        val request = server.takeRequest()
        assertEquals("Bearer slt_key", request.headers["Authorization"])
        assertEquals("/api/v1/lists", request.url.encodedPath)
    }

    @Test
    fun itemsRequestOpenItemsAndKeepIconAndPendingState() = runTest {
        respond("""[{"id":"i1","label":"Milk","checked":false,"icon":"milk","category":"dairyEggs","iconStatus":"pending"},{"id":"i2","label":"Old","checked":true}]""")
        val items = provider.items("l1")
        assertEquals(listOf("Milk"), items.map { it.label })
        assertEquals("milk", items[0].icon)
        assertEquals(true, items[0].iconPending)
        assertEquals("open", server.takeRequest().url.queryParameter("filter"))
    }

    @Test
    fun removeAndRestoreToggleChecked() = runTest {
        val item = ShoppingItem(label = "Milk", remoteItemID = "i1", sourceListID = "x")
        respond("""{"id":"i1","label":"Milk","checked":true}""")
        provider.removeItem(item, "l1")
        val remove = server.takeRequest()
        assertEquals("PATCH", remove.method)
        assertTrue(remove.body!!.utf8().contains("\"checked\":true"))
        respond("""{"id":"i1","label":"Milk","checked":false}""")
        assertEquals("i1", provider.restoreItem(item, "l1").id)
    }

    @Test
    fun restoreAddsTheItemAgainWhenTheServerDeletedIt() = runTest {
        respond("", 404)
        respond("""{"id":"i9","label":"Milk","checked":false}""", 201)
        val restored = provider.restoreItem(ShoppingItem(label = "Milk", remoteItemID = "i1", sourceListID = "x"), "l1")
        assertEquals("i9", restored.id)
    }

    @Test
    fun missingKeyIsNotConfigured() = runTest {
        try {
            ShoppingListServerProvider(ProviderConfiguration(true, "https://x.invalid")).lists()
            fail()
        } catch (_: ProviderError.NotConfigured) {
        }
    }
}
