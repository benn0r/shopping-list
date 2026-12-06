package ch.benn0r.shoppinglist.data

import ch.benn0r.shoppinglist.model.AppLanguage
import ch.benn0r.shoppinglist.model.CustomBarcode
import ch.benn0r.shoppinglist.model.ProductLabelStyle
import ch.benn0r.shoppinglist.model.ProductLanguage
import ch.benn0r.shoppinglist.model.ProductLookupPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.Locale

// A port of ProductLookup.swift: Open Food Facts and its sister databases (API v3,
// product_type=all), with the names in the chosen language.

@Serializable
data class ProductMetadata(
    val label: String,
    val exactLabel: String,
    val genericLabel: String? = null,
    val brand: String? = null,
    val imageURL: String? = null,
    val stores: List<String> = emptyList(),
    val source: String,
    val productType: String? = null,
    val categoryHints: List<String> = emptyList(),
)

class ProductLookup(
    private val cache: ProductMetadataCache,
    private val client: OkHttpClient = Providers.http,
    private val baseURL: String = "https://world.openfoodfacts.org",
    private val deviceLanguage: () -> String = { Locale.getDefault().language },
    private val region: () -> String = { Locale.getDefault().country.lowercase().ifEmpty { "ch" } },
) {
    suspend fun find(
        barcode: String,
        preferences: ProductLookupPreferences = ProductLookupPreferences(),
        customBarcodes: List<CustomBarcode> = emptyList(),
        appLanguage: AppLanguage = AppLanguage.automatic,
    ): ProductMetadata? {
        val normalized = barcode.filter(Char::isDigit)
        customBarcodes.firstOrNull { it.barcode == normalized }?.let { custom ->
            return ProductMetadata(
                label = custom.label, exactLabel = custom.label, genericLabel = custom.label,
                source = "Custom barcode", productType = "custom",
            )
        }
        val language = resolvedLanguage(preferences.language, appLanguage)
        val cacheKey = "$normalized|$language|${preferences.labelStyle.name}"
        cache.value(cacheKey)?.let { return it }
        val localizedFields = SUPPORTED_LANGUAGES.flatMap { listOf("product_name_$it", "generic_name_$it") }
        val fields = listOf(
            "product_name", "generic_name", "brands", "image_front_small_url", "image_front_url",
            "product_type", "stores", "stores_tags", "categories", "categories_tags",
            "categories_hierarchy", "food_groups", "food_groups_tags", "pnns_groups_1", "pnns_groups_2",
        ) + localizedFields
        val url = "${baseURL.trimEnd('/')}/api/v3/product/$normalized".toHttpUrl().newBuilder()
            .addQueryParameter("product_type", "all")
            .addQueryParameter("lc", language)
            .addQueryParameter("cc", region())
            .addQueryParameter("tags_lc", language)
            .addQueryParameter("fields", fields.joinToString(","))
            .build()
        val request = Request.Builder().url(url).header("User-Agent", "ShoppingList/1.0 (Android)").build()
        val body = withContext(Dispatchers.IO) {
            client.newCall(request).execute().use { response ->
                if (response.code == 404) return@withContext null
                if (!response.isSuccessful) throw ProviderError.RequestFailed(response.code)
                response.body.string()
            }
        } ?: return null
        val product = Providers.json.parseToJsonElement(body).jsonObject["product"] as? JsonObject
            ?: return null
        val exact = localizedValue("product_name", language, product)
        val generic = localizedValue("generic_name", language, product)
        val exactLabel = exact ?: generic ?: return null
        val label = if (preferences.labelStyle == ProductLabelStyle.generic) generic ?: exactLabel else exactLabel
        val stores = product.strings("stores_tags") + (product.text("stores")?.split(",") ?: emptyList())
        val categoryHints = listOfNotNull(
            product.text("categories"), product.text("food_groups"),
            product.text("pnns_groups_1"), product.text("pnns_groups_2"),
        ) + product.strings("categories_tags") + product.strings("categories_hierarchy") +
            product.strings("food_groups_tags")
        val metadata = ProductMetadata(
            label = label, exactLabel = exactLabel, genericLabel = generic,
            brand = product.text("brands"),
            imageURL = product.text("image_front_small_url") ?: product.text("image_front_url"),
            stores = stores.map(String::trim).filter(String::isNotEmpty).toSortedSet().toList(),
            source = sourceName(product.text("product_type")),
            productType = product.text("product_type"),
            categoryHints = categoryHints.distinct(),
        )
        cache.store(metadata, cacheKey)
        return metadata
    }

    /** "Automatic" follows the app language, then the device language, then English. */
    fun resolvedLanguage(preference: ProductLanguage, appLanguage: AppLanguage = AppLanguage.automatic): String {
        if (preference != ProductLanguage.automatic) return preference.name
        val identifier = if (appLanguage == AppLanguage.automatic) deviceLanguage() else appLanguage.tag
        var language = identifier.substringBefore('-').substringBefore('_').lowercase()
        if (language == "no" || language == "nn") language = "nb"
        return if (language in SUPPORTED_LANGUAGES) language else "en"
    }

    private fun localizedValue(field: String, language: String, product: JsonObject): String? =
        product.text("${field}_$language")
            ?: product.text("${field}_en")
            ?: product.text(field)
            ?: SUPPORTED_LANGUAGES.firstNotNullOfOrNull { product.text("${field}_$it") }

    private fun sourceName(productType: String?) = when (productType?.lowercase()) {
        "beauty" -> "Open Beauty Facts"
        "petfood", "pet-food" -> "Open Pet Food Facts"
        "product", "products" -> "Open Products Facts"
        else -> "Open Food Facts"
    }

    private fun JsonObject.text(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.strings(key: String): List<String> =
        (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList()

    companion object {
        val SUPPORTED_LANGUAGES = ProductLanguage.entries.filter { it != ProductLanguage.automatic }.map { it.name }
    }
}

/** Lookups by barcode, language and label style, kept in the cache folder. */
class ProductMetadataCache(private val file: File?) {
    private val mutex = Mutex()
    private var values: MutableMap<String, ProductMetadata>? = null
    private val serializer = MapSerializer(String.serializer(), ProductMetadata.serializer())

    suspend fun value(key: String): ProductMetadata? = mutex.withLock { load()[key] }

    suspend fun store(metadata: ProductMetadata, key: String) = mutex.withLock {
        val values = load()
        values[key] = metadata
        val file = file ?: return@withLock
        withContext(Dispatchers.IO) {
            runCatching { file.writeText(Providers.json.encodeToString(serializer, values)) }
        }
    }

    private fun load(): MutableMap<String, ProductMetadata> = values ?: run {
        val loaded = file?.takeIf { it.exists() }?.let {
            runCatching { Providers.json.decodeFromString(serializer, it.readText()) }.getOrNull()
        }
        (loaded?.toMutableMap() ?: mutableMapOf()).also { values = it }
    }
}
