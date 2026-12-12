package ch.benn0r.shoppinglist.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ch.benn0r.shoppinglist.model.AppLanguage
import ch.benn0r.shoppinglist.model.AppStateSnapshot
import ch.benn0r.shoppinglist.model.CloudAccount
import ch.benn0r.shoppinglist.model.CustomBarcode
import ch.benn0r.shoppinglist.model.ListViewMode
import ch.benn0r.shoppinglist.model.ProductLookupPreferences
import ch.benn0r.shoppinglist.model.ProviderConfiguration
import ch.benn0r.shoppinglist.model.ProviderItem
import ch.benn0r.shoppinglist.model.ProviderKind
import ch.benn0r.shoppinglist.model.PurchasedItem
import ch.benn0r.shoppinglist.model.ShoppingItem
import ch.benn0r.shoppinglist.model.ShoppingListDefinition
import ch.benn0r.shoppinglist.model.ShoppingSession
import ch.benn0r.shoppinglist.model.StorageMode
import ch.benn0r.shoppinglist.model.StoreDefinition
import ch.benn0r.shoppinglist.model.SyncTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/**
 * Lists, items, stores, shopping trips and settings, with the providers that sync them: a port of the
 * Apple app's AppStore.swift. State is Compose state, changed on the main thread; network calls switch
 * to a background thread themselves.
 */
class AppStore(
    private val storageFile: File,
    private val vault: CredentialVault,
    private val scope: CoroutineScope,
    private val providerFactory: ProviderFactory = Providers.factory,
    private val cloudService: CloudService = CloudService(),
    private val lookup: ProductLookup = ProductLookup(ProductMetadataCache(null)),
    /** The name of the first list, in the app's language. */
    private val defaultListName: () -> String = { "Groceries" },
    /** Demo data for screenshots is never saved, synced or streamed. */
    val isDemo: Boolean = false,
) {
    var lists by mutableStateOf(listOf<ShoppingListDefinition>())
    var stores by mutableStateOf(listOf<StoreDefinition>())
    var items by mutableStateOf(mapOf<String, List<ShoppingItem>>())
    var sessions by mutableStateOf(listOf<ShoppingSession>())
    var activeListID by mutableStateOf("")
    var viewMode by mutableStateOf(ListViewMode.list)
    var showCategoryLabels by mutableStateOf(true)
    var oneTapShopping by mutableStateOf(false)
    var providerConfigurations by mutableStateOf(mapOf<ProviderKind, ProviderConfiguration>())
    var lookupPreferences by mutableStateOf(ProductLookupPreferences())
    var customBarcodes by mutableStateOf(listOf<CustomBarcode>())
    var appLanguage by mutableStateOf(AppLanguage.automatic)
    var cloudAccount by mutableStateOf<CloudAccount?>(null)
    var storageMode by mutableStateOf<StorageMode?>(null)
    var household by mutableStateOf<Household?>(null)
    var households by mutableStateOf(listOf<HouseholdSummary>())
    var errorMessage by mutableStateOf<String?>(null)

    private val persistence = StatePersistence(vault)
    private var persistenceJob: Job? = null
    private val syncingListIDs = mutableSetOf<String>()
    /** Items whose [addItem] request is still running; a sync must not upload them a second time. */
    private val uploadingItemIDs = mutableSetOf<String>()
    private val liveDirtyListIDs = mutableSetOf<String>()
    private val liveSyncingListIDs = mutableSetOf<String>()
    private var isBackgroundSyncing = false

    init {
        val snapshot = storageFile.takeIf { it.exists() }?.let {
            runCatching { Providers.json.decodeFromString(AppStateSnapshot.serializer(), it.readText()) }.getOrNull()
        }
        if (snapshot != null) {
            lists = snapshot.lists
            stores = snapshot.stores
            items = snapshot.items
            sessions = snapshot.sessions
            activeListID = snapshot.activeListID
            viewMode = snapshot.viewMode
            showCategoryLabels = snapshot.showCategoryLabels
            oneTapShopping = snapshot.oneTapShopping
            providerConfigurations = ProviderKind.entries.associateWith { kind ->
                (snapshot.providerConfigurations[kind] ?: ProviderConfiguration()).copy(secret = vault.read(kind))
            }
            lookupPreferences = snapshot.lookupPreferences
            customBarcodes = snapshot.customBarcodes
            appLanguage = snapshot.appLanguage
            cloudAccount = snapshot.cloudAccount
            storageMode = snapshot.storageMode
        } else {
            val initial = ShoppingListDefinition(name = defaultListName())
            lists = listOf(initial)
            items = mapOf(initial.id to emptyList())
            activeListID = initial.id
            // New installs start with one-tap shopping.
            oneTapShopping = true
            providerConfigurations = ProviderKind.entries.associateWith { ProviderConfiguration() }
        }
    }

    val activeList: ShoppingListDefinition
        get() = lists.firstOrNull { it.id == activeListID } ?: lists.first()
    val activeItems: List<ShoppingItem> get() = items[activeListID].orEmpty()

    /** Whether the active list has items whose icon the server is still making. */
    val activeListHasPendingIcons: Boolean
        get() = activeList.syncTarget != null && activeItems.any { it.iconPending == true }
    val activeSession: ShoppingSession? get() = sessions.firstOrNull { it.completedAt == null }

    private fun setItems(listID: String, values: List<ShoppingItem>?) {
        items = if (values == null) items - listID else items + (listID to values)
    }

    private fun updateItem(listID: String, itemID: String, change: (ShoppingItem) -> ShoppingItem) {
        val values = items[listID] ?: return
        setItems(listID, values.map { if (it.id == itemID) change(it) else it })
    }

    private fun setConfiguration(kind: ProviderKind, configuration: ProviderConfiguration) {
        providerConfigurations = providerConfigurations + (kind to configuration)
    }

    // MARK: Persistence

    fun save() {
        if (isDemo) return
        val (snapshot, secrets) = persistenceState()
        persistenceJob?.cancel()
        persistenceJob = scope.launch {
            delay(150)
            runCatching { persistence.write(snapshot, secrets, storageFile) }
                .onFailure { if (it !is CancellationException) errorMessage = it.message }
        }
    }

    suspend fun flushPersistence() {
        if (isDemo) return
        persistenceJob?.cancel()
        val (snapshot, secrets) = persistenceState()
        try {
            persistence.write(snapshot, secrets, storageFile)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            errorMessage = error.message
        }
    }

    /** Saves now, in the store's own scope: a screen going away (rotation, backgrounding) can't cut
     * the write short. */
    fun flushInBackground() {
        scope.launch { flushPersistence() }
    }

    private fun persistenceState(): Pair<AppStateSnapshot, Map<ProviderKind, String>> {
        val secrets = providerConfigurations.mapValues { it.value.secret }
        val snapshot = AppStateSnapshot(
            lists = lists, stores = stores, items = items, sessions = sessions,
            activeListID = activeListID, viewMode = viewMode, showCategoryLabels = showCategoryLabels,
            oneTapShopping = oneTapShopping,
            providerConfigurations = providerConfigurations.mapValues { it.value.copy(secret = "") },
            lookupPreferences = lookupPreferences, customBarcodes = customBarcodes,
            appLanguage = appLanguage, cloudAccount = cloudAccount, storageMode = storageMode,
        )
        return snapshot to secrets
    }

    // MARK: Items

    suspend fun addItem(
        label: String,
        barcode: String? = null,
        imageURL: String? = null,
        brand: String? = null,
        stores: List<String> = emptyList(),
        quantity: Double? = null,
        unit: String? = null,
        exactLabel: String? = null,
        genericLabel: String? = null,
        productSource: String? = null,
        productType: String? = null,
        categoryHints: List<String>? = null,
        metadataResolved: Boolean? = null,
        listID: String? = null,
    ) {
        val value = label.trim()
        if (value.isEmpty()) return
        val targetID = listID?.takeIf { id -> lists.any { it.id == id } } ?: activeListID
        val targetList = lists.firstOrNull { it.id == targetID } ?: activeList
        val item = ShoppingItem(
            barcode = barcode, label = value, brand = brand, imageURL = imageURL, quantity = quantity,
            unit = unit, stores = stores, exactLabel = exactLabel, genericLabel = genericLabel,
            productSource = productSource, productType = productType, categoryHints = categoryHints,
            metadataResolved = metadataResolved, sourceListID = targetID,
        )
        setItems(targetID, items[targetID].orEmpty() + item)
        save()
        val target = targetList.syncTarget ?: return
        uploadingItemIDs += item.id
        try {
            val remote = provider(target.provider).addItem(item, target.remoteListID)
            // Update the item as it is now: a sync may have linked or refreshed it meanwhile.
            val current = items[targetID]?.firstOrNull { it.id == item.id }
            if (current != null && current.remoteItemID == null) {
                updateItem(targetID, item.id) { it.copy(remoteItemID = remote.id).adoptingPresentation(remote) }
                save()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            errorMessage = error.message
        } finally {
            uploadingItemIDs -= item.id
        }
    }

    /** Changes an item's name or quantity. A new name drops the product details of the old one. On a
     * synced list the item is replaced, since the providers can't edit items in place. */
    suspend fun updateItem(item: ShoppingItem, listID: String, label: String, quantity: Double?) {
        val value = label.trim()
        val list = lists.firstOrNull { it.id == listID } ?: return
        val current = items[listID]?.firstOrNull { it.id == item.id } ?: return
        if (value.isEmpty()) return
        val renamed = current.label != value
        if (list.syncTarget == null) {
            val updated = (if (renamed) ShoppingItem(label = value, sourceListID = listID) else current)
                .copy(id = current.id, addedAt = current.addedAt, quantity = quantity)
            updateItem(listID, current.id) { updated }
            save()
            return
        }
        remove(current, listID)
        if (renamed) {
            addItem(label = value, quantity = quantity, listID = listID)
        } else {
            addItem(
                label = value, barcode = current.barcode, imageURL = current.imageURL, brand = current.brand,
                stores = current.stores, quantity = quantity, unit = current.unit,
                exactLabel = current.exactLabel, genericLabel = current.genericLabel,
                productSource = current.productSource, productType = current.productType,
                categoryHints = current.categoryHints, metadataResolved = current.metadataResolved,
                listID = listID,
            )
        }
    }

    suspend fun remove(item: ShoppingItem, listID: String? = null) {
        val id = listID ?: item.sourceListID
        val list = lists.firstOrNull { it.id == id } ?: return
        setItems(id, items[id].orEmpty().filter { it.id != item.id })
        save()
        val target = list.syncTarget ?: return
        try {
            provider(target.provider).removeItem(item, target.remoteListID)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            errorMessage = error.message
        }
    }

    // MARK: Sync

    suspend fun sync(list: ShoppingListDefinition? = null, reportErrors: Boolean = true) {
        val syncList = list ?: activeList
        val target = syncList.syncTarget ?: return
        if (isDemo || !syncingListIDs.add(syncList.id)) return
        try {
            val adapter = provider(target.provider)
            val existing = items[syncList.id].orEmpty().toMutableList()
            var remote = adapter.items(target.remoteListID)
            var uploadedItem = false
            val inFlightIDs = mutableSetOf<String>()
            // Remote items already linked to a local item can't be claimed by another one.
            val linkedRemoteIDs = existing.mapNotNull { it.remoteItemID }.toMutableSet()
            for (index in existing.indices) {
                val local = existing[index]
                if (local.remoteItemID != null) continue
                val match = remote.firstOrNull {
                    it.id !in linkedRemoteIDs && ((local.barcode != null && local.barcode == it.barcode) ||
                        normalized(local.label) == normalized(it.label))
                }
                if (match != null) {
                    linkedRemoteIDs += match.id
                    existing[index] = local.copy(remoteItemID = match.id, remoteSpecification = match.specification)
                        .adoptingPresentation(match)
                } else if (local.id in uploadingItemIDs) {
                    inFlightIDs += local.id
                } else {
                    // Items still being added by addItem are left to it (above): uploading them here
                    // as well would create a duplicate on the server.
                    val added = adapter.addItem(local, target.remoteListID)
                    existing[index] = local.copy(remoteItemID = added.id, remoteSpecification = added.specification)
                        .adoptingPresentation(added)
                    uploadedItem = true
                }
            }
            if (uploadedItem) remote = adapter.items(target.remoteListID)
            val synchronized = mutableListOf<ShoppingItem>()
            // Each local item belongs to at most one remote item: two remote items with the same label
            // must not both map to one local item, or the list would hold that item's ID twice.
            val claimedLocalIDs = mutableSetOf<String>()
            val remoteIDs = remote.map { it.id }.toSet()
            for (remoteItem in remote) {
                val local = existing.firstOrNull { it.id !in claimedLocalIDs && it.remoteItemID == remoteItem.id }
                    ?: existing.firstOrNull {
                        it.id !in claimedLocalIDs &&
                            (it.remoteItemID == null || it.remoteItemID !in remoteIDs) &&
                            ((it.barcode != null && it.barcode == remoteItem.barcode) ||
                                normalized(it.label) == normalized(remoteItem.label))
                    }
                if (local != null) {
                    claimedLocalIDs += local.id
                    var updated = local.copy(
                        remoteItemID = remoteItem.id,
                        remoteSpecification = remoteItem.specification,
                        barcode = remoteItem.barcode ?: local.barcode,
                        quantity = remoteItem.quantity ?: local.quantity,
                        unit = remoteItem.unit ?: local.unit,
                    ).adoptingPresentation(remoteItem)
                    if (local.imageURL == null && local.brand == null) updated = updated.copy(label = remoteItem.label)
                    synchronized += updated
                    continue
                }
                synchronized += newLocalItem(remoteItem, syncList.id)
            }
            // Still being uploaded and not on the server yet: keep them, addItem links them.
            synchronized += existing.filter { it.id in inFlightIDs && it.id !in claimedLocalIDs }
            setItems(syncList.id, merge(synchronized, items[syncList.id].orEmpty(), existing))
            save()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (reportErrors) errorMessage = error.message
        } finally {
            syncingListIDs -= syncList.id
        }
    }

    private suspend fun newLocalItem(remoteItem: ProviderItem, listID: String): ShoppingItem {
        var item = ShoppingItem(
            barcode = remoteItem.barcode, label = remoteItem.label, quantity = remoteItem.quantity,
            unit = remoteItem.unit, remoteItemID = remoteItem.id, remoteSpecification = remoteItem.specification,
            sourceListID = listID,
        ).adoptingPresentation(remoteItem)
        val barcode = remoteItem.barcode ?: return item
        val metadata = runCatching { lookup.find(barcode, lookupPreferences, customBarcodes, appLanguage) }
            .getOrNull() ?: return item
        item = item.copy(
            label = metadata.label, brand = metadata.brand, imageURL = metadata.imageURL,
            stores = metadata.stores, exactLabel = metadata.exactLabel, genericLabel = metadata.genericLabel,
            productSource = metadata.source, productType = metadata.productType,
            categoryHints = metadata.categoryHints, metadataResolved = true,
        )
        return item
    }

    suspend fun syncAll(reportErrors: Boolean = true) {
        for (list in lists.filter { it.syncTarget != null }) sync(list, reportErrors)
    }

    suspend fun backgroundSync() {
        if (isBackgroundSyncing) return
        isBackgroundSyncing = true
        try {
            syncAll(reportErrors = false)
            enrichMissingCategoryMetadata()
        } finally {
            isBackgroundSyncing = false
        }
    }

    suspend fun enrichMissingCategoryMetadata() {
        var changed = false
        for (listID in lists.map { it.id }) {
            for (item in items[listID].orEmpty()) {
                val barcode = item.barcode ?: continue
                if (item.categoryHints != null) continue
                val metadata = runCatching { lookup.find(barcode, lookupPreferences, customBarcodes, appLanguage) }
                    .getOrNull() ?: continue
                // Write into the item as it is now: syncs may have changed the list during the lookup.
                if (items[listID]?.any { it.id == item.id } != true) continue
                updateItem(listID, item.id) {
                    it.copy(
                        categoryHints = metadata.categoryHints, productType = metadata.productType,
                        productSource = metadata.source,
                    )
                }
                changed = true
            }
        }
        if (changed) save()
    }

    // MARK: Lists and stores

    fun createList(name: String, target: SyncTarget? = null): ShoppingListDefinition {
        val list = ShoppingListDefinition(name = name, syncTarget = target)
        lists = lists + list
        setItems(list.id, emptyList())
        save()
        return list
    }

    fun updateList(list: ShoppingListDefinition) {
        if (lists.none { it.id == list.id }) return
        lists = lists.map { if (it.id == list.id) list else it }
        save()
    }

    fun deleteList(list: ShoppingListDefinition) {
        if (lists.size <= 1) return
        lists = lists.filter { it.id != list.id }
        setItems(list.id, null)
        if (activeListID == list.id) activeListID = lists.first().id
        save()
    }

    fun selectList(id: String) {
        activeListID = id
        save()
    }

    fun createStore(name: String) {
        stores = stores + StoreDefinition(name = name.trim())
        save()
    }

    fun updateStore(store: StoreDefinition) {
        stores = stores.map { if (it.id == store.id) store else it }
        save()
    }

    fun deleteStore(store: StoreDefinition) {
        stores = stores.filter { it.id != store.id }
        save()
    }

    fun saveCustomBarcode(barcode: String, label: String) {
        val code = barcode.filter(Char::isDigit)
        val value = label.trim()
        if (code.length !in 8..14 || value.isEmpty()) return
        customBarcodes = (customBarcodes.filter { it.barcode != code } + CustomBarcode(code, value))
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
        save()
    }

    fun deleteCustomBarcode(value: CustomBarcode) {
        customBarcodes = customBarcodes.filter { it.barcode != value.barcode }
        save()
    }

    fun updateProvider(kind: ProviderKind, configuration: ProviderConfiguration) {
        setConfiguration(kind, configuration)
        save()
    }

    // MARK: Shopping

    fun startShopping(store: StoreDefinition, listIDs: Set<String>) {
        sessions = sessions + ShoppingSession(
            store = store, listIDs = listIDs.toList(),
            listNames = lists.filter { it.id in listIDs }.map { it.name },
        )
        save()
    }

    /** One-tap shopping: the item leaves the list (checked off on a synced list). During a shopping
     * trip it counts as bought. */
    suspend fun checkOff(item: ShoppingItem) {
        if (activeSession != null) purchase(item) else remove(item)
    }

    /** Undoes [checkOff]: puts the item back, on its server too, and out of the trip's basket. */
    suspend fun undoCheckOff(item: ShoppingItem) {
        val purchase = activeSession?.purchasedItems?.lastOrNull { it.item.id == item.id }
        if (purchase != null) restore(purchase) else restore(PurchasedItem(item = item), fromSession = false)
    }

    suspend fun purchase(item: ShoppingItem) {
        val session = activeSession ?: return
        replaceSession(session.copy(purchasedItems = session.purchasedItems + PurchasedItem(item = item)))
        save()
        remove(item)
    }

    suspend fun restore(purchase: PurchasedItem, fromSession: Boolean = true) {
        if (fromSession) {
            val session = activeSession ?: return
            replaceSession(session.copy(purchasedItems = session.purchasedItems.filter { it.id != purchase.id }))
        }
        val listID = purchase.item.sourceListID
        setItems(listID, items[listID].orEmpty() + purchase.item)
        save()
        val target = lists.firstOrNull { it.id == listID }?.syncTarget ?: return
        try {
            val remote = provider(target.provider).restoreItem(purchase.item, target.remoteListID)
            if (items[listID]?.any { it.id == purchase.item.id } == true) {
                updateItem(listID, purchase.item.id) {
                    it.copy(remoteItemID = remote.id, remoteSpecification = remote.specification)
                        .adoptingPresentation(remote)
                }
                save()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            errorMessage = error.message
        }
    }

    fun finishShopping() {
        val session = activeSession ?: return
        replaceSession(session.copy(completedAt = System.currentTimeMillis()))
        save()
    }

    fun deleteSessions(ids: Set<String>) {
        sessions = sessions.filter { it.id !in ids }
        save()
    }

    private fun replaceSession(session: ShoppingSession) {
        sessions = sessions.map { if (it.id == session.id) session else it }
    }

    // MARK: Live updates

    /** Providers whose servers push changes: Shopping List Cloud and your own Shopping List Server. */
    private val liveProviders: List<ProviderKind>
        get() = listOf(ProviderKind.cloud, ProviderKind.server).filter { kind ->
            val configuration = providerConfigurations[kind] ?: return@filter false
            configuration.enabled && configuration.secret.isNotEmpty() &&
                lists.any { it.syncTarget?.provider == kind }
        }

    /** Changes when a stream has to be reopened: app activity, server, key, or linked providers. */
    fun liveUpdateKey(isActive: Boolean): String = buildString {
        append(isActive)
        for (kind in liveProviders) {
            val configuration = providerConfigurations[kind] ?: ProviderConfiguration()
            append("|${kind.name}|${configuration.serverURL}|${configuration.secret.hashCode()}")
        }
    }

    /** Holds one event stream per live provider until the calling coroutine is cancelled. */
    suspend fun runLiveUpdates() {
        if (isDemo) return
        val streams = liveProviders.mapNotNull { kind ->
            providerConfigurations[kind]?.let { kind to ServerEventStream(it) }
        }
        coroutineScope {
            for ((kind, stream) in streams) {
                launch {
                    stream.run(
                        // A (re)connect may have missed events: catch up on every list of that server.
                        onConnect = { catchUp(kind) },
                        onEvent = { handle(it, kind) },
                    )
                }
            }
        }
    }

    private suspend fun catchUp(kind: ProviderKind) {
        if (kind == ProviderKind.cloud) importNewCloudLists()
        for (list in lists.filter { it.syncTarget?.provider == kind }) syncSoon(list.id)
    }

    /** Events from `GET /api/v1/events`. They also echo this app's own changes, which only costs a
     * quick re-fetch. */
    suspend fun handle(event: ServerEvent, kind: ProviderKind) {
        // `ready` comes once per connection; onConnect already caught up.
        if (event.name == "ready") return
        val remoteListID = event.listID ?: return catchUp(kind)
        val matching = lists.filter {
            it.syncTarget?.provider == kind && it.syncTarget.remoteListID == remoteListID
        }
        if (event.name == "list.deleted") {
            // Online, a Cloud list deleted elsewhere goes here too; the last list stays.
            if (kind == ProviderKind.cloud && storageMode == StorageMode.online) matching.forEach(::deleteList)
            return
        }
        if (matching.isEmpty() && kind == ProviderKind.cloud) return importNewCloudLists()
        if (event.name.startsWith("list.")) {
            // `list.updated` also follows every item change, which the item event already covers;
            // only a rename needs applying here.
            val name = event.listName
            if (kind == ProviderKind.cloud && storageMode == StorageMode.online && name != null) {
                for (list in matching.filter { it.name != name }) {
                    updateList(list.copy(name = name, syncTarget = list.syncTarget?.copy(remoteListName = name)))
                }
            }
            return
        }
        matching.forEach { syncSoon(it.id) }
    }

    /** Syncs a list shortly, folding bursts of events into one sync and never dropping an event that
     * arrives while the list is already syncing. */
    fun syncSoon(listID: String) {
        liveDirtyListIDs += listID
        if (!liveSyncingListIDs.add(listID)) return
        scope.launch {
            try {
                delay(250)
                while (liveDirtyListIDs.remove(listID)) {
                    while (listID in syncingListIDs) delay(200)
                    val list = lists.firstOrNull { it.id == listID } ?: break
                    sync(list, reportErrors = false)
                }
            } finally {
                liveSyncingListIDs -= listID
            }
        }
    }

    /** Online, every Cloud list belongs on this phone: adds lists created elsewhere and follows renames. */
    suspend fun importNewCloudLists() {
        if (storageMode != StorageMode.online) return
        val remote = runCatching { provider(ProviderKind.cloud).lists() }.getOrNull() ?: return
        var changed = false
        for (list in remote) {
            val existing = lists.firstOrNull {
                it.syncTarget?.provider == ProviderKind.cloud && it.syncTarget.remoteListID == list.id
            }
            if (existing != null) {
                if (existing.syncTarget?.remoteListName != list.name) {
                    lists = lists.map {
                        if (it.id == existing.id) {
                            it.copy(name = list.name, syncTarget = it.syncTarget?.copy(remoteListName = list.name))
                        } else {
                            it
                        }
                    }
                    changed = true
                }
            } else {
                val added = ShoppingListDefinition(
                    name = list.name, syncTarget = SyncTarget(ProviderKind.cloud, list.id, list.name),
                )
                lists = lists + added
                setItems(added.id, emptyList())
                changed = true
                syncSoon(added.id)
            }
        }
        if (changed) save()
    }

    // MARK: Households (sharing)

    private val cloudToken: String get() = providerConfigurations[ProviderKind.cloud]?.secret ?: ""

    suspend fun refreshHousehold() {
        if (!isCloudSignedIn || isDemo) return
        household = cloudService.household(cloudToken)
        households = runCatching { cloudService.households(cloudToken) }.getOrDefault(emptyList())
    }

    /** A single-use link that lets someone join this household. */
    suspend fun createInvite(): String {
        val invite = cloudService.createInvite(cloudToken)
        household = household?.let { it.copy(pendingInvites = (it.pendingInvites ?: 0) + 1) }
        return invite.url
    }

    suspend fun revokeInvites() {
        cloudService.revokeInvites(cloudToken)
        household = household?.copy(pendingInvites = 0)
    }

    suspend fun removeMember(member: Household.Member) {
        cloudService.removeMember(member.id, cloudToken)
        household = household?.let { value -> value.copy(members = value.members.filter { it.id != member.id }) }
    }

    suspend fun switchHousehold(id: String) = adopt(cloudService.session(id, cloudToken))

    suspend fun lookUpInvite(invite: String): InviteDetails = cloudService.lookUpInvite(invite, cloudToken)

    /** Joins a household from an invite link and switches to it. Returns its name. */
    suspend fun acceptInvite(invite: String): String {
        val session = cloudService.acceptInvite(invite, cloudToken)
        adopt(session)
        return session.household.name
    }

    /** Leaves the current household for another one the account belongs to. The token stops working
     * once the membership is gone, so the session for the next household comes first. */
    suspend fun leaveHousehold() {
        val current = household ?: return
        val userID = cloudAccount?.userID ?: return
        val next = cloudService.households(cloudToken).firstOrNull { it.id != current.id }
            ?: throw OnlyHouseholdException()
        val session = cloudService.session(next.id, cloudToken)
        cloudService.removeMember(userID, cloudToken)
        adopt(session)
    }

    /** Uses another household's session: its Cloud lists replace the ones on this phone. Lists from
     * Bring and Mealie stay. Nothing changes when the new household's lists can't be loaded. */
    private suspend fun adopt(session: HouseholdSession) {
        val configuration = (providerConfigurations[ProviderKind.cloud] ?: ProviderConfiguration())
            .copy(enabled = true, secret = session.token)
        val cloud = providerFactory(ProviderKind.cloud, configuration)
        var remote = cloud.lists()
        val oldCloudLists = lists.filter { it.syncTarget?.provider == ProviderKind.cloud }.map { it.id }.toSet()
        if (remote.isEmpty() && lists.size == oldCloudLists.size) remote = listOf(cloud.createList(defaultListName()))
        setConfiguration(ProviderKind.cloud, configuration)
        val added = remote.map {
            ShoppingListDefinition(name = it.name, syncTarget = SyncTarget(ProviderKind.cloud, it.id, it.name))
        }
        lists = lists.filter { it.id !in oldCloudLists } + added
        items = items.filterKeys { it !in oldCloudLists } + added.associate { it.id to emptyList() }
        if (lists.none { it.id == activeListID }) lists.firstOrNull()?.let { activeListID = it.id }
        household = null
        save()
        added.forEach { syncSoon(it.id) }
        runCatching { refreshHousehold() }
    }

    // MARK: Shopping List Cloud

    val isCloudSignedIn: Boolean
        get() = cloudAccount != null && providerConfigurations[ProviderKind.cloud]?.secret?.isNotEmpty() == true

    suspend fun signInToCloud(credential: GoogleSignInCredential) {
        val session = cloudService.signIn(credential)
        cloudAccount = CloudAccount(session.user.id, credential.googleUserID, session.user.name)
        setConfiguration(
            ProviderKind.cloud,
            ProviderConfiguration(enabled = true, serverURL = cloudService.baseURL(), secret = session.token),
        )
        save()
    }

    /** Creates a new list directly in Cloud. Nothing is created if the server can't be reached. */
    suspend fun createCloudList(name: String) {
        val remote = provider(ProviderKind.cloud).createList(name)
        createList(name, SyncTarget(ProviderKind.cloud, remote.id, remote.name))
    }

    /** Whether the user still has to choose between offline and online. */
    val needsModeChoice: Boolean get() = storageMode == null

    /** Keeps everything on this phone. Signs out of Cloud if a session is left from before. */
    fun chooseOffline() {
        if (cloudAccount != null) signOutOfCloud()
        storageMode = StorageMode.offline
        save()
    }

    /** Switches to online after signing in: every list on this phone moves to Cloud. A local list
     * whose name matches a Cloud list not yet on this phone is linked to it instead of creating a
     * copy, and the remaining Cloud lists are added. If the server fails part way, lists already moved
     * stay moved and calling this again finishes the rest. */
    suspend fun goOnline() {
        val cloud = provider(ProviderKind.cloud)
        val linked = lists.mapNotNull { list ->
            list.syncTarget?.takeIf { it.provider == ProviderKind.cloud }?.remoteListID
        }.toSet()
        val remaining = cloud.lists().filter { it.id !in linked }.toMutableList()
        for (listID in lists.filter { it.syncTarget == null }.map { it.id }) {
            val list = lists.firstOrNull { it.id == listID } ?: continue
            val match = remaining.indexOfFirst { normalized(it.name) == normalized(list.name) }
            val remote = if (match >= 0) remaining.removeAt(match) else cloud.createList(list.name)
            updateList(list.copy(syncTarget = SyncTarget(ProviderKind.cloud, remote.id, remote.name)))
        }
        for (remote in remaining) createList(remote.name, SyncTarget(ProviderKind.cloud, remote.id, remote.name))
        storageMode = StorageMode.online
        save()
        // Items already on the moved lists have no remote ID yet, so syncing uploads them.
        for (list in lists.filter { it.syncTarget?.provider == ProviderKind.cloud }) sync(list, reportErrors = false)
    }

    /** Signs out of Cloud and switches to offline. Cloud lists stay on this phone as local lists. */
    fun signOutOfCloud() {
        val cloudIDs = lists.filter { it.syncTarget?.provider == ProviderKind.cloud }.map { it.id }.toSet()
        lists = lists.map { if (it.id in cloudIDs) it.copy(syncTarget = null) else it }
        items = items.mapValues { (id, values) ->
            if (id in cloudIDs) values.map { it.copy(remoteItemID = null, remoteSpecification = null) } else values
        }
        cloudAccount = null
        household = null
        households = emptyList()
        setConfiguration(ProviderKind.cloud, ProviderConfiguration())
        if (storageMode == StorageMode.online) storageMode = StorageMode.offline
        save()
    }

    /** Deletes the Cloud account and its server data; local copies of the lists are kept. */
    suspend fun deleteCloudAccount() {
        if (cloudToken.isNotEmpty()) cloudService.deleteAccount(cloudToken)
        signOutOfCloud()
    }

    private fun provider(kind: ProviderKind): ShoppingProvider {
        val configuration = providerConfigurations[kind]
        if (configuration == null || !configuration.enabled) throw ProviderError.NotConfigured
        return providerFactory(kind, configuration)
    }

    companion object {
        /** Applies a sync result to the list as it is now rather than as it was when the sync started:
         * items added while the request ran are kept, and items removed meanwhile stay removed. */
        fun merge(
            synchronized: List<ShoppingItem>,
            current: List<ShoppingItem>,
            snapshot: List<ShoppingItem>,
        ): List<ShoppingItem> {
            val snapshotIDs = snapshot.map { it.id }.toSet()
            val currentIDs = current.map { it.id }.toSet()
            val kept = synchronized.filter { it.id !in snapshotIDs || it.id in currentIDs }
            val keptIDs = kept.map { it.id }.toSet()
            return kept + current.filter { it.id !in snapshotIDs && it.id !in keptIDs }
        }

        private fun normalized(value: String) = value.trim().lowercase()
    }
}
