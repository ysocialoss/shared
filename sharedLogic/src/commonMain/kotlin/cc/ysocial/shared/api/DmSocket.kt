package cc.ysocial.shared.api

import cc.ysocial.shared.network.ApiError
import cc.ysocial.shared.network.ReconnectPolicy
import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.http.URLBuilder
import io.ktor.http.URLProtocol
import io.ktor.http.appendPathSegments
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** What the DM socket reports. */
sealed interface DmEvent {
    /** Connected and accepted (`{"type":"ready"}`). Messages missed meanwhile are not replayed. */
    data object Ready : DmEvent

    /** The socket dropped, because of [cause] if it failed; it reconnects on its own. */
    data class Disconnected(val cause: Throwable? = null) : DmEvent

    /**
     * A server event, e.g. `conversation` (`{ id, roster }`), `typing` (`{ id, userId }`),
     * receipts, reactions or device changes. [payload] is the whole frame.
     */
    data class Event(val type: String, val payload: JsonObject) : DmEvent {
        /** A string field of the frame, e.g. `id` (conversation) or `userId` (typing). */
        fun string(name: String): String? = (payload[name] as? JsonPrimitive)?.takeIf { it.isString }?.content

        /** Whether a yes-or-no field of the frame is set. */
        fun flag(name: String): Boolean = (payload[name] as? JsonPrimitive)?.content == "true"
    }
}

/**
 * The direct-message socket, `/api/dms/live` (WebSocket). Needs an approved, unbanned account:
 * in the browser the session cookie, in apps the bearer token (`SessionAuth.Token`).
 * Best effort: after [DmEvent.Ready] following a gap, load conversations through the REST API.
 */
class DmSocket(
    private val client: HttpClient,
    baseUrl: String,
    private val reconnect: ReconnectPolicy = ReconnectPolicy(),
) {
    private val url = URLBuilder(baseUrl).apply {
        protocol = if (protocol == URLProtocol.HTTPS) URLProtocol.WSS else URLProtocol.WS
        appendPathSegments("api", "dms", "live")
    }.buildString()

    // Frames to send; only the newest matters, and none is kept while disconnected.
    private val pending = Channel<String>(Channel.CONFLATED)

    /**
     * Connects while collected and reconnects after drops, with backoff. Fails with an
     * [ApiError] (401 or 403) when the account may not connect; collect again after signing in.
     */
    fun events(): Flow<DmEvent> = channelFlow {
        var failures = 0
        while (true) {
            var cause: Throwable? = null
            try {
                client.webSocket(urlString = url) {
                    // Drop what was queued while offline: typing is only meaningful now.
                    while (pending.tryReceive().isSuccess) { }
                    val sender = launch { for (text in pending) send(Frame.Text(text)) }
                    try {
                        for (frame in incoming) {
                            if (frame !is Frame.Text) continue
                            val event = parseDmFrame(frame.readText()) ?: continue
                            if (event == DmEvent.Ready) failures = 0
                            this@channelFlow.send(event)
                        }
                    } finally {
                        sender.cancel()
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: ApiError) {
                if (error.status == 401 || error.status == 403) throw error
                cause = error
            } catch (error: Throwable) {
                // Network errors and closed connections reconnect.
                cause = error
            }
            send(DmEvent.Disconnected(cause))
            delay(reconnect.delayFor(failures++))
        }
        @Suppress("UNREACHABLE_CODE")
        awaitClose()
    }

    /** Tells the other members of [conversationId] that the viewer is typing. Dropped while disconnected. */
    fun typing(conversationId: String) {
        pending.trySend("""{"type":"typing","id":"$conversationId"}""")
    }
}

/** One socket frame as a [DmEvent], or `null` if it isn't a JSON object with a `type`. */
internal fun parseDmFrame(text: String): DmEvent? {
    val payload = try {
        Json.parseToJsonElement(text).jsonObject
    } catch (_: IllegalArgumentException) {
        return null
    }
    val type = (payload["type"] ?: return null).let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() } ?: return null
    return if (type == "ready") DmEvent.Ready else DmEvent.Event(type, payload)
}
