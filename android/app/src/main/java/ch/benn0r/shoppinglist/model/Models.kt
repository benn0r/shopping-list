package ch.benn0r.shoppinglist.model

import androidx.annotation.StringRes
import ch.benn0r.shoppinglist.R
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.UUID

// The same data as the Apple app (apple/ShoppingListApp/Models.swift), stored as JSON.

fun newID(): String = UUID.randomUUID().toString()

@Serializable
enum class ListViewMode { list, tiles }

/** The app's own language, listed by native name; Automatic follows the system. */
@Serializable
enum class AppLanguage(val tag: String, val title: String) {
    automatic("", "Automatic"),
    da("da", "Dansk"),
    de("de", "Deutsch"),
    en("en", "English"),
    es("es", "Español"),
    fr("fr", "Français"),
    hr("hr", "Hrvatski"),
    it("it", "Italiano"),
    nl("nl", "Nederlands"),
    nb("nb", "Norsk"),
    pl("pl", "Polski"),
    pt("pt", "Português"),

    @SerialName("pt-BR")
    ptBR("pt-BR", "Português (Brasil)"),
    fi("fi", "Suomi"),
    sv("sv", "Svenska"),
    ja("ja", "日本語"),
}

/** The language product names are looked up in. */
@Serializable
enum class ProductLanguage(@StringRes val title: Int) {
    automatic(R.string.automatic),
    da(R.string.danish),
    de(R.string.german),
    en(R.string.english),
    es(R.string.spanish),
    fr(R.string.french),
    hr(R.string.croatian),
    it(R.string.italian),
    nl(R.string.dutch),
    nb(R.string.norwegian),
    pl(R.string.polish),
    pt(R.string.portuguese),
    fi(R.string.finnish),
    sv(R.string.swedish),
    ja(R.string.japanese),
}

@Serializable
enum class ProductLabelStyle(@StringRes val title: Int) {
    generic(R.string.generic_name),
    exact(R.string.exact_product),
    ask(R.string.ask_every_time),
}

@Serializable
data class ProductLookupPreferences(
    val language: ProductLanguage = ProductLanguage.automatic,
    val labelStyle: ProductLabelStyle = ProductLabelStyle.generic,
)

@Serializable
data class CustomBarcode(val barcode: String, val label: String)

@Serializable
enum class ProviderKind(val title: String) {
    bring("Bring"),
    mealie("Mealie"),
    server("Shopping List Server"),
    cloud("Shopping List Cloud");

    companion object {
        /** Providers the user connects by hand in Settings; Cloud is set up by signing in. */
        val connectable = listOf(bring, mealie, server)
    }
}

/** The signed-in Shopping List Cloud account. The session token lives in the credential vault. */
@Serializable
data class CloudAccount(
    val userID: String,
    /** The Google account's ID (the Apple app stores the Apple ID's here). */
    val providerUserID: String? = null,
    val name: String? = null,
)

@Serializable
data class SyncTarget(
    val provider: ProviderKind,
    val remoteListID: String,
    val remoteListName: String,
)

@Serializable
data class ShoppingListDefinition(
    val id: String = newID(),
    val name: String,
    val syncTarget: SyncTarget? = null,
)

@Serializable
data class StoreDefinition(val id: String = newID(), val name: String)

@Serializable
data class ShoppingItem(
    val id: String = newID(),
    val barcode: String? = null,
    val label: String,
    val brand: String? = null,
    val imageURL: String? = null,
    val quantity: Double? = null,
    val unit: String? = null,
    val stores: List<String> = emptyList(),
    val exactLabel: String? = null,
    val genericLabel: String? = null,
    val productSource: String? = null,
    val productType: String? = null,
    val categoryHints: List<String>? = null,
    val metadataResolved: Boolean? = null,
    val addedAt: Long = System.currentTimeMillis(),
    val remoteItemID: String? = null,
    val remoteSpecification: String? = null,
    val iconName: String? = null,
    val iconURL: String? = null,
    val providerCategory: String? = null,
    /** True while the provider is still matching or generating this item's icon. */
    val iconPending: Boolean? = null,
    val sourceListID: String,
) {
    /** Takes the provider's icon and category; null values fall back to the app's own matching. */
    fun adoptingPresentation(remote: ProviderItem) = copy(
        iconName = remote.icon,
        iconURL = remote.iconURL,
        providerCategory = remote.category,
        iconPending = if (remote.iconPending == true) true else null,
    )
}

@Serializable
data class PurchasedItem(
    val id: String = newID(),
    val item: ShoppingItem,
    val purchasedAt: Long = System.currentTimeMillis(),
)

@Serializable
data class ShoppingSession(
    val id: String = newID(),
    val store: StoreDefinition,
    val listIDs: List<String>,
    val listNames: List<String>,
    val startedAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null,
    val purchasedItems: List<PurchasedItem> = emptyList(),
)

@Serializable
data class ProviderList(val id: String, val name: String)

@Serializable
data class ProviderItem(
    val id: String,
    val label: String,
    val barcode: String? = null,
    val quantity: Double? = null,
    val unit: String? = null,
    val specification: String? = null,
    /** Name of a bundled food icon, or of a server-generated one that only [iconURL] can load. */
    val icon: String? = null,
    val iconURL: String? = null,
    /** A [ch.benn0r.shoppinglist.catalog.GroceryCategory] key such as `dairyEggs`. */
    val category: String? = null,
    /** True while the provider is still matching or generating the icon. */
    val iconPending: Boolean? = null,
)

@Serializable
data class ProviderConfiguration(
    val enabled: Boolean = false,
    val serverURL: String = "",
    val username: String = "",
    /** Kept out of the JSON file: [ch.benn0r.shoppinglist.data.CredentialVault] stores it. */
    val secret: String = "",
)

/** Offline keeps lists on this phone; online keeps them in Shopping List Cloud. Bring and Mealie
 * lists work in both. */
@Serializable
enum class StorageMode { offline, online }

@Serializable
data class AppStateSnapshot(
    val lists: List<ShoppingListDefinition>,
    val stores: List<StoreDefinition>,
    val items: Map<String, List<ShoppingItem>>,
    val sessions: List<ShoppingSession>,
    val activeListID: String,
    val viewMode: ListViewMode,
    val showCategoryLabels: Boolean = true,
    /** Tapping an item checks it off instead of opening its details. */
    val oneTapShopping: Boolean = false,
    val providerConfigurations: Map<ProviderKind, ProviderConfiguration>,
    val lookupPreferences: ProductLookupPreferences = ProductLookupPreferences(),
    val customBarcodes: List<CustomBarcode> = emptyList(),
    val appLanguage: AppLanguage = AppLanguage.automatic,
    val cloudAccount: CloudAccount? = null,
    /** Offline or online; null until the user has chosen. */
    val storageMode: StorageMode? = null,
)
