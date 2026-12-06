package ch.benn0r.shoppinglist.data

import ch.benn0r.shoppinglist.BuildConfig
import ch.benn0r.shoppinglist.model.ProviderConfiguration
import ch.benn0r.shoppinglist.model.ProviderItem
import ch.benn0r.shoppinglist.model.ProviderKind
import ch.benn0r.shoppinglist.model.ProviderList
import ch.benn0r.shoppinglist.model.ShoppingItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.text.DecimalFormat

// A port of Providers.swift.

sealed class ProviderError(message: String) : Exception(message) {
    object NotConfigured : ProviderError("Sync provider is not configured.")
    object MissingBringApiKey :
        ProviderError("Bring API key is missing from this build. Set BRING_API_KEY and rebuild the app.")
    object InvalidResponse : ProviderError("The sync provider returned an invalid response.")
    class RequestFailed(val status: Int) : ProviderError("The sync provider request failed (HTTP $status).")
}

interface ShoppingProvider {
    suspend fun lists(): List<ProviderList>
    suspend fun items(listID: String): List<ProviderItem>
    suspend fun addItem(item: ShoppingItem, listID: String): ProviderItem
    suspend fun removeItem(item: ShoppingItem, listID: String)
    suspend fun restoreItem(item: ShoppingItem, listID: String): ProviderItem = addItem(item, listID)

    /** Creates a remote list; only providers whose lists the app can create support this. */
    suspend fun createList(name: String): ProviderList = throw ProviderError.NotConfigured
}

typealias ProviderFactory = (ProviderKind, ProviderConfiguration) -> ShoppingProvider

object Providers {
    val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
    }
    val http: OkHttpClient by lazy { OkHttpClient() }

    val factory: ProviderFactory = { kind, configuration ->
        when (kind) {
            ProviderKind.bring -> BringProvider(configuration)
            ProviderKind.mealie -> MealieProvider(configuration)
            ProviderKind.server, ProviderKind.cloud -> ShoppingListServerProvider(configuration)
        }
    }
}

private val JSON_TYPE = "application/json".toMediaType()

internal fun jsonBody(element: JsonElement): RequestBody = element.toString().toRequestBody(JSON_TYPE)

internal inline fun <reified T> jsonBody(value: T): RequestBody =
    Providers.json.encodeToString(value).toRequestBody(JSON_TYPE)

/** Runs a request off the main thread and returns its body; non-2xx responses throw. */
internal suspend fun OkHttpClient.fetch(request: Request): String = withContext(Dispatchers.IO) {
    newCall(request).execute().use { response ->
        if (!response.isSuccessful) throw ProviderError.RequestFailed(response.code)
        response.body.string()
    }
}

/** Collections come as a bare array or as `{ "items": [...] }`. */
internal fun <T> decodeCollection(body: String, serializer: KSerializer<T>): List<T> {
    val element = Providers.json.parseToJsonElement(body)
    val array = when (element) {
        is JsonArray -> element
        is JsonObject -> element["items"]?.jsonArray ?: JsonArray(emptyList())
        else -> throw ProviderError.InvalidResponse
    }
    return Providers.json.decodeFromJsonElement(ListSerializer(serializer), array)
}

private fun baseUrl(value: String): HttpUrl? = value.trim().trimEnd('/').toHttpUrlOrNull()

// MARK: Mealie

@Serializable private data class MealieName(val name: String? = null)
@Serializable private data class MealieExtras(val barcode: String? = null)

@Serializable
private data class MealieCreate(
    val shoppingListId: String,
    val checked: Boolean,
    val note: String,
    val quantity: Double,
    val extras: MealieExtras,
)

@Serializable
private data class MealieItem(
    val id: String,
    val shoppingListId: String,
    val checked: Boolean,
    val note: String? = null,
    val display: String? = null,
    val food: MealieName? = null,
    val quantity: Double? = null,
    val unit: MealieName? = null,
    val extras: MealieExtras? = null,
)

class MealieProvider(
    private val configuration: ProviderConfiguration,
    private val client: OkHttpClient = Providers.http,
) : ShoppingProvider {
    private fun request(path: String): Request.Builder {
        // Relative to the URL as a folder, so a server under a path (https://host/mealie) keeps it.
        val base = (configuration.serverURL.trim().trimEnd('/') + "/").toHttpUrlOrNull()
            ?: throw ProviderError.NotConfigured
        val url = base.resolve(path) ?: throw ProviderError.NotConfigured
        return Request.Builder().url(url)
            .header("Authorization", "Bearer ${configuration.secret}")
            .header("Accept", "application/json")
    }

    private fun itemsPath(listID: String) =
        "api/households/shopping/items?queryFilter=shoppingListId%3D$listID&perPage=-1"

    override suspend fun lists(): List<ProviderList> = decodeCollection(
        client.fetch(request("api/households/shopping/lists?perPage=-1").build()),
        ProviderList.serializer(),
    )

    override suspend fun items(listID: String): List<ProviderItem> =
        rawItems(listID).filter { !it.checked }.map {
            ProviderItem(
                id = it.id, label = it.food?.name ?: it.note ?: it.display ?: "Item",
                barcode = it.extras?.barcode, quantity = it.quantity, unit = it.unit?.name,
                specification = it.display,
            )
        }

    override suspend fun addItem(item: ShoppingItem, listID: String): ProviderItem {
        val body = jsonBody(
            MealieCreate(listID, false, item.label, item.quantity ?: 1.0, MealieExtras(item.barcode)),
        )
        val value = Providers.json.decodeFromString(
            MealieItem.serializer(),
            client.fetch(request("api/households/shopping/items").post(body).build()),
        )
        return ProviderItem(value.id, item.label, item.barcode, item.quantity, item.unit)
    }

    override suspend fun removeItem(item: ShoppingItem, listID: String) {
        val id = item.remoteItemID ?: return
        val path = "api/households/shopping/items/$id"
        val value = Providers.json.decodeFromString(
            MealieItem.serializer(), client.fetch(request(path).build()),
        )
        client.fetch(request(path).put(jsonBody(value.copy(checked = true))).build())
    }

    override suspend fun restoreItem(item: ShoppingItem, listID: String): ProviderItem {
        val label = item.label.trim().lowercase()
        val match = rawItems(listID).firstOrNull {
            it.checked && (it.id == item.remoteItemID ||
                (it.note ?: it.display ?: "").trim().lowercase() == label)
        } ?: return addItem(item, listID)
        val restored = match.copy(checked = false)
        client.fetch(request("api/households/shopping/items/${match.id}").put(jsonBody(restored)).build())
        return ProviderItem(
            id = match.id, label = match.food?.name ?: match.note ?: match.display ?: item.label,
            barcode = match.extras?.barcode ?: item.barcode, quantity = match.quantity,
            unit = match.unit?.name, specification = match.display,
        )
    }

    private suspend fun rawItems(listID: String): List<MealieItem> =
        decodeCollection(client.fetch(request(itemsPath(listID)).build()), MealieItem.serializer())
            .filter { it.shoppingListId == listID }
}

// MARK: Shopping List Server (and Cloud)

@Serializable
private data class ServerItemInput(
    val label: String,
    val quantity: Double? = null,
    val unit: String? = null,
    val barcode: String? = null,
)

@Serializable
private data class ServerItem(
    val id: String,
    val label: String,
    val quantity: Double? = null,
    val unit: String? = null,
    val barcode: String? = null,
    val note: String? = null,
    val checked: Boolean = false,
    val icon: String? = null,
    val iconUrl: String? = null,
    val category: String? = null,
    /** `pending`, `ready`, or `none`; older servers omit it. */
    val iconStatus: String? = null,
) {
    fun providerItem() = ProviderItem(
        id = id, label = label, barcode = barcode, quantity = quantity, unit = unit,
        specification = note, icon = icon, iconURL = iconUrl, category = category,
        iconPending = iconStatus == "pending",
    )
}

/** Self-hosted Shopping List Server (`/api/v1`), authenticated with a personal API token. Cloud is a
 * hosted Shopping List Server, so it uses this too. */
class ShoppingListServerProvider(
    private val configuration: ProviderConfiguration,
    private val client: OkHttpClient = Providers.http,
) : ShoppingProvider {
    private fun request(path: String, query: Map<String, String> = emptyMap()): Request.Builder {
        val base = baseUrl(configuration.serverURL)
        if (base == null || configuration.secret.isEmpty()) throw ProviderError.NotConfigured
        val url = base.newBuilder().addPathSegments("api/v1/$path").apply {
            query.forEach { (key, value) -> addQueryParameter(key, value) }
        }.build()
        return Request.Builder().url(url)
            .header("Authorization", "Bearer ${configuration.secret}")
            .header("Accept", "application/json")
    }

    override suspend fun lists() =
        decodeCollection(client.fetch(request("lists").build()), ProviderList.serializer())

    override suspend fun createList(name: String): ProviderList {
        val body = jsonBody(buildJsonObject { put("name", name) })
        return Providers.json.decodeFromString(
            ProviderList.serializer(), client.fetch(request("lists").post(body).build()),
        )
    }

    override suspend fun items(listID: String) = decodeCollection(
        client.fetch(request("lists/$listID/items", mapOf("filter" to "open")).build()),
        ServerItem.serializer(),
    ).filter { !it.checked }.map { it.providerItem() }

    override suspend fun addItem(item: ShoppingItem, listID: String): ProviderItem {
        val body = jsonBody(ServerItemInput(item.label, item.quantity, item.unit, item.barcode))
        return Providers.json.decodeFromString(
            ServerItem.serializer(), client.fetch(request("lists/$listID/items").post(body).build()),
        ).providerItem()
    }

    override suspend fun removeItem(item: ShoppingItem, listID: String) {
        setChecked(true, item.remoteItemID ?: return)
    }

    override suspend fun restoreItem(item: ShoppingItem, listID: String): ProviderItem {
        item.remoteItemID?.let { id ->
            try {
                return setChecked(false, id)
            } catch (error: ProviderError.RequestFailed) {
                // Deleted on the server in the meantime: add it again.
                if (error.status != 404) throw error
            }
        }
        return addItem(item, listID)
    }

    private suspend fun setChecked(checked: Boolean, itemID: String): ProviderItem {
        val body = jsonBody(buildJsonObject { put("checked", checked) })
        return Providers.json.decodeFromString(
            ServerItem.serializer(), client.fetch(request("items/$itemID").patch(body).build()),
        ).providerItem()
    }
}

// MARK: Bring

@Serializable
private data class BringSession(
    val uuid: String,
    @SerialName("access_token") val accessToken: String,
    @SerialName("publicUuid") val publicUUID: String? = null,
    @SerialName("token_type") val tokenType: String? = null,
)

@Serializable
private data class BringChange(
    val itemId: String,
    val uuid: String? = null,
    val spec: String,
    val operation: String,
    val accuracy: String = "0.0",
    val altitude: String = "0.0",
    val latitude: String = "0.0",
    val longitude: String = "0.0",
)

@Serializable private data class BringChanges(val changes: List<BringChange>, val sender: String = "")

class BringProvider(
    private val configuration: ProviderConfiguration,
    private val client: OkHttpClient = Providers.http,
    private val apiKey: String = BuildConfig.BRING_API_KEY,
) : ShoppingProvider {
    private val base: HttpUrl?
        get() = baseUrl(configuration.serverURL.ifEmpty { "https://api.getbring.com/rest/v2" })

    private suspend fun session(): BringSession {
        val url = base?.newBuilder()?.addPathSegment("bringauth")?.build()
            ?: throw ProviderError.NotConfigured
        val form = FormBody.Builder()
            .add("email", configuration.username).add("password", configuration.secret).build()
        return Providers.json.decodeFromString(
            BringSession.serializer(), client.fetch(Request.Builder().url(url).post(form).build()),
        )
    }

    private fun authorized(path: String, session: BringSession): Request.Builder {
        val url = base?.newBuilder()?.addPathSegments(path)?.build() ?: throw ProviderError.NotConfigured
        if (configuration.serverURL.isEmpty() && apiKey.isEmpty()) throw ProviderError.MissingBringApiKey
        return Request.Builder().url(url)
            .header("Authorization", "${session.tokenType ?: "Bearer"} ${session.accessToken}")
            .header("X-BRING-USER-UUID", session.uuid)
            .apply { session.publicUUID?.let { header("X-BRING-PUBLIC-USER-UUID", it) } }
            .header("X-BRING-CLIENT", "android")
            .header("X-BRING-APPLICATION", "bring")
            .header("X-BRING-COUNTRY", "CH")
            .header("X-BRING-API-KEY", apiKey)
            .header("Accept", "application/json")
    }

    override suspend fun lists(): List<ProviderList> {
        val auth = session()
        val body = Providers.json.parseToJsonElement(
            client.fetch(authorized("bringusers/${auth.uuid}/lists", auth).build()),
        ).jsonObject
        return (body["lists"]?.jsonArray ?: JsonArray(emptyList())).map { entry ->
            val value = entry.jsonObject
            ProviderList(value.string("listUuid") ?: "", value.string("name") ?: "Shopping list")
        }
    }

    override suspend fun items(listID: String): List<ProviderItem> {
        val auth = session()
        val body = Providers.json.parseToJsonElement(
            client.fetch(authorized("bringlists/$listID", auth).build()),
        ).jsonObject
        val purchase = body["items"]?.jsonObject?.get("purchase")?.jsonArray
            ?: body["purchase"]?.jsonArray ?: JsonArray(emptyList())
        return purchase.mapNotNull { entry ->
            val value = entry.jsonObject
            val id = value.string("uuid") ?: return@mapNotNull null
            val label = value.string("itemId") ?: value.string("name") ?: return@mapNotNull null
            val specification = value.string("specification") ?: value.string("spec")
            ProviderItem(id, label, specification?.let(::barcode), specification = specification)
        }
    }

    override suspend fun addItem(item: ShoppingItem, listID: String): ProviderItem {
        val auth = session()
        val metadata = listOfNotNull(
            item.quantity?.let { "${DecimalFormat("0.##").format(it)}×" },
            item.barcode?.let { "EAN:$it" },
        ).joinToString(" · ")
        val form = FormBody.Builder()
            .add("purchase", item.label).add("recently", "").add("specification", metadata)
            .add("remove", "").add("sender", "null").build()
        client.fetch(authorized("bringlists/$listID", auth).put(form).build())
        val candidates = items(listID)
        return candidates.firstOrNull { it.barcode != null && it.barcode == item.barcode }
            ?: candidates.lastOrNull { it.label.trim().equals(item.label.trim(), ignoreCase = true) }
            ?: ProviderItem(item.label, item.label, item.barcode)
    }

    private suspend fun change(item: ShoppingItem, listID: String, operation: String) {
        val auth = session()
        val body = BringChanges(
            listOf(BringChange(item.label, item.remoteItemID, item.remoteSpecification ?: "", operation)),
        )
        client.fetch(authorized("bringlists/$listID/items", auth).put(jsonBody(body)).build())
    }

    override suspend fun removeItem(item: ShoppingItem, listID: String) =
        change(item, listID, "TO_RECENTLY")

    override suspend fun restoreItem(item: ShoppingItem, listID: String): ProviderItem {
        change(item, listID, "TO_PURCHASE")
        return items(listID).firstOrNull {
            it.id == item.remoteItemID || it.label.equals(item.label, ignoreCase = true)
        } ?: ProviderItem(item.remoteItemID ?: item.label, item.label, item.barcode)
    }

    private fun barcode(specification: String): String? =
        Regex("EAN:\\s*[0-9]{8,14}").find(specification)?.value?.filter(Char::isDigit)
}

internal fun JsonObject.string(key: String): String? =
    (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
