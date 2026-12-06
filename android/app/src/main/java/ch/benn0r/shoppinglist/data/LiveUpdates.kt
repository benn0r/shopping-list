package ch.benn0r.shoppinglist.data

import ch.benn0r.shoppinglist.model.ProviderConfiguration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import kotlin.math.min
import kotlin.math.pow

// A port of LiveUpdates.swift: Server-Sent Events from `GET /api/v1/events`.

data class ServerEvent(val name: String = "message", val data: String = "", val id: String? = null) {
    private val payload: JsonObject?
        get() = runCatching { Providers.json.parseToJsonElement(data).jsonObject }.getOrNull()

    /** The remote list an event refers to: `item.listId` and `listId` for item events, `list.id` for
     * list events, and `id` for `list.deleted`. Null for `ready` and unknown events. */
    val listID: String?
        get() {
            val value = payload ?: return null
            if (name == "list.deleted") return value.string("id")
            return (value["item"] as? JsonObject)?.string("listId")
                ?: value.string("listId")
                ?: (value["list"] as? JsonObject)?.string("id")
        }

    /** The list's name in `list.created` and `list.updated`. */
    val listName: String? get() = (payload?.get("list") as? JsonObject)?.string("name")
}

/** Turns the lines of a `text/event-stream` body into events, following the WHATWG rules: fields
 * until a blank line, `:` comments ignored, several `data:` lines joined by newlines. */
class ServerEventParser {
    private var event = ServerEvent()
    private val dataLines = mutableListOf<String>()
    private var hasData = false
    var lastEventID: String? = null
        private set
    var retryMillis: Long? = null
        private set

    fun consume(line: String): ServerEvent? {
        if (line.isEmpty()) return dispatch()
        if (line.startsWith(":")) return null
        val colon = line.indexOf(':')
        val field = if (colon >= 0) line.substring(0, colon) else line
        var value = if (colon >= 0) line.substring(colon + 1) else ""
        if (value.startsWith(" ")) value = value.substring(1)
        when (field) {
            "event" -> event = event.copy(name = value.ifEmpty { "message" })
            "data" -> {
                dataLines += value
                hasData = true
            }
            "id" -> if (!value.contains('\u0000')) event = event.copy(id = value)
            "retry" -> value.toLongOrNull()?.let { retryMillis = it }
        }
        return null
    }

    private fun dispatch(): ServerEvent? {
        val finished = event.copy(data = dataLines.joinToString("\n"))
        val dispatchable = hasData
        event.id?.let { lastEventID = it }
        event = ServerEvent()
        dataLines.clear()
        hasData = false
        return if (dispatchable) finished else null
    }
}

/** Keeps a Shopping List Server's event stream open and reconnects after errors, until the calling
 * coroutine is cancelled, which closes the connection. */
class ServerEventStream(
    private val configuration: ProviderConfiguration,
    client: OkHttpClient = Providers.http,
) {
    // The stream stays open for as long as the app is in the foreground; only the server ends it.
    private val streaming = client.newBuilder().readTimeout(0, TimeUnit.MILLISECONDS).build()

    suspend fun run(onConnect: suspend () -> Unit, onEvent: suspend (ServerEvent) -> Unit) {
        var lastEventID: String? = null
        var retry = 1_000L
        var failures = 0
        while (currentCoroutineContext().isActive) {
            try {
                val request = request(lastEventID) ?: return
                val call = streaming.newCall(request)
                val stop = coroutineScope {
                    // Blocking reads ignore cancellation: cancelling the call ends them.
                    val watcher = launch {
                        try {
                            awaitCancellation()
                        } finally {
                            call.cancel()
                        }
                    }
                    try {
                        withContext(Dispatchers.IO) { call.execute() }.use {
                            // Without the stream on the server (older versions) or with a revoked
                            // key, stop quietly: the regular sync still works. 429 is retried.
                            if (it.code in listOf(401, 403, 404, 405)) return@coroutineScope true
                            if (!it.isSuccessful) throw ProviderError.RequestFailed(it.code)
                            failures = 0
                            onConnect()
                            val parser = ServerEventParser()
                            val source = it.body.source()
                            while (true) {
                                val line = withContext(Dispatchers.IO) { source.readUtf8Line() } ?: break
                                parser.consume(line)?.let { event -> onEvent(event) }
                                lastEventID = parser.lastEventID ?: lastEventID
                                parser.retryMillis?.let { value -> retry = value }
                            }
                            false
                        }
                    } finally {
                        watcher.cancel()
                    }
                }
                if (stop) return
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                failures += 1
            }
            // Back off after repeated failures: 1 s, 2 s, 4 s … up to 60 s, or the server's `retry`.
            val wait = if (failures == 0) retry else min(retry * 2.0.pow(failures - 1).toLong(), 60_000L)
            delay(wait)
        }
    }

    private fun request(lastEventID: String?): Request? {
        val base = configuration.serverURL.trim().trimEnd('/').toHttpUrlOrNull()
        if (configuration.secret.isEmpty() || base == null) return null
        return Request.Builder().url(base.newBuilder().addPathSegments(PATH).build())
            .header("Authorization", "Bearer ${configuration.secret}")
            .header("Accept", "text/event-stream")
            .header("Cache-Control", "no-cache")
            .apply { lastEventID?.let { header("Last-Event-ID", it) } }
            .build()
    }

    companion object {
        const val PATH = "api/v1/events"
    }
}
