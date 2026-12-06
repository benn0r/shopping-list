package ch.benn0r.shoppinglist

import android.content.Context
import ch.benn0r.shoppinglist.data.AppStore
import ch.benn0r.shoppinglist.model.CloudAccount
import ch.benn0r.shoppinglist.model.ListViewMode
import ch.benn0r.shoppinglist.model.ProviderConfiguration
import ch.benn0r.shoppinglist.model.ProviderKind
import ch.benn0r.shoppinglist.model.PurchasedItem
import ch.benn0r.shoppinglist.model.ShoppingItem
import ch.benn0r.shoppinglist.model.ShoppingListDefinition
import ch.benn0r.shoppinglist.model.ShoppingSession
import ch.benn0r.shoppinglist.model.StorageMode
import ch.benn0r.shoppinglist.model.StoreDefinition
import ch.benn0r.shoppinglist.model.SyncTarget

/** Fictional data for screenshots (debug builds, `demo` launch extra), as in the Apple app. Nothing is
 * saved or synced while it is active. */
object Demo {
    private fun language(context: Context): String {
        val locale = context.resources.configuration.locales[0]
        return if (locale.language == "pt" && locale.country == "BR") "pt-BR" else locale.language
    }

    private fun text(values: Map<String, String>, context: Context) = values[language(context)] ?: values.getValue("en")

    fun storeTitle(context: Context) = text(DemoData.storeName, context)
    fun productLabel(context: Context) = text(DemoData.productLabel, context)

    fun seed(store: AppStore, context: Context) {
        val groceries = ShoppingListDefinition(
            name = context.getString(R.string.groceries),
            syncTarget = SyncTarget(ProviderKind.cloud, "demo", "Groceries"),
        )
        val shop = StoreDefinition(name = storeTitle(context))
        val listItems = DemoData.items.map {
            ShoppingItem(
                label = text(it.names, context), iconName = it.icon, providerCategory = it.category,
                sourceListID = groceries.id,
            )
        }
        store.lists = listOf(groceries)
        store.activeListID = groceries.id
        store.stores = listOf(shop)
        store.viewMode = ListViewMode.tiles
        store.showCategoryLabels = true
        val configurations = store.providerConfigurations.toMutableMap()
        if (DebugOptions.demoScreen == "welcome") {
            // A first launch: not signed in, so the welcome screen offers Continue with Google.
            store.cloudAccount = null
            configurations[ProviderKind.cloud] = ProviderConfiguration()
            store.storageMode = null
        } else {
            store.cloudAccount = CloudAccount("demo", "demo", "Alex")
            configurations[ProviderKind.cloud] =
                ProviderConfiguration(enabled = true, serverURL = "https://demo.invalid", secret = "demo")
            store.storageMode = StorageMode.online
        }
        store.providerConfigurations = configurations
        if (DebugOptions.demoScreen == "shopping") {
            // Mid-trip: the first three items are already in the basket.
            store.items = mapOf(groceries.id to listItems.drop(3))
            store.sessions = listOf(
                ShoppingSession(
                    store = shop, listIDs = listOf(groceries.id), listNames = listOf(groceries.name),
                    purchasedItems = listItems.take(3).map { PurchasedItem(item = it) },
                ),
            )
        } else {
            store.items = mapOf(groceries.id to listItems)
            store.sessions = emptyList()
        }
    }
}
