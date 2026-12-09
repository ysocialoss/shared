package cc.ysocial.shared.api

import cc.ysocial.shared.network.ApiError
import cc.ysocial.shared.network.ReconnectPolicy
import io.ktor.client.HttpClient
import io.ktor.client.plugins.retry
import io.ktor.client.plugins.sse.sse
import io.ktor.client.plugins.timeout
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What the feed stream reports. Events carry ids only; load the posts through the REST API. */
sealed interface LiveEvent {
    /** The stream is open, first or again. Nothing is replayed after a gap: see [Resync]. */
    data object Connected : LiveEvent

    /** The stream dropped, because of [cause] if it failed; it reconnects on its own. */
    data class Disconnected(val cause: Throwable? = null) : LiveEvent

    /** A visible post was written, or reposted when [reposted]. Replies have a [parentId]. */
    data class NewPost(
        val id: String,
        val parentId: String?,
        val authorId: String,
        val reposted: Boolean,
    ) : LiveEvent

    /** These posts changed (counts, edits, hidden or removed) and should be loaded again. */
    data class Changed(val ids: List<String>) : LiveEvent

    /** Events may have been missed: reload the head of the feed. Sent after every reconnect. */
    data object Resync : LiveEvent

    /** The viewer's account changed, e.g. banned or settings: read the session again. */
    data object Account : LiveEvent

    /** The viewer was approved and may now post. Only sent by [AuthApi.approvalEvents]. */
    data object Approval : LiveEvent

    /** The waitlist changed (staff views). */
    data object Waitlist : LiveEvent
}

/**
 * The feed stream, `GET /api/live` (server-sent events). Signed in, its events are filtered for
 * the viewer. Treat it as best effort: reconcile with the REST API on [LiveEvent.Resync] and when
 * the app comes back to the foreground.
 */
class LiveFeed(
    private val client: HttpClient,
    private val reconnect: ReconnectPolicy = ReconnectPolicy(),
) {
    /**
     * Connects while collected and reconnects after errors, with backoff. Cancel the collection
     * to close the stream (e.g. when the app goes to the background).
     */
    fun events(): Flow<LiveEvent> = client.liveEvents("api/live", reconnect)
}

/**
 * Collects the server-sent events at [path], reconnecting with [reconnect]'s backoff after network
 * errors, `503 live_unavailable` and dropped streams. When [isFinal] says an error won't go away by
 * connecting again, the flow sends [LiveEvent.Disconnected] and then fails with that [ApiError].
 */
internal fun HttpClient.liveEvents(
    path: String,
    reconnect: ReconnectPolicy,
    isFinal: (ApiError) -> Boolean = { false },
): Flow<LiveEvent> = channelFlow {
    var failures = 0
    var connectedBefore = false
    while (true) {
        var cause: Throwable? = null
        try {
            sse(
                urlString = path,
                request = {
                    // Reconnecting is done here, with its own backoff, and the stream has no end.
                    retry { noRetry() }
                    timeout { requestTimeoutMillis = Long.MAX_VALUE }
                },
            ) {
                failures = 0
                send(LiveEvent.Connected)
                if (connectedBefore) send(LiveEvent.Resync)
                connectedBefore = true
                incoming.collect { event -> parseLiveEvent(event.event, event.data)?.let { send(it) } }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            cause = error
        }
        send(LiveEvent.Disconnected(cause))
        val final = cause?.apiError()?.takeIf(isFinal)
        if (final != null) {
            // Not thrown: closing lets the collector receive Disconnected first, then fails it.
            close(final)
            return@channelFlow
        }
        delay(reconnect.delayFor(failures++))
    }
    @Suppress("UNREACHABLE_CODE")
    awaitClose()
}

/** The [ApiError] behind this failure: Ktor's SSE plugin may wrap the one the response validator throws. */
internal fun Throwable.apiError(): ApiError? =
    generateSequence(this) { it.cause?.takeIf { cause -> cause !== it } }.firstOrNull { it is ApiError } as ApiError?

private val liveJson = Json { ignoreUnknownKeys = true }

@Serializable
private data class NewPostData(
    val id: String,
    val parentId: String? = null,
    val authorId: String,
    val reposted: Boolean = false,
)

@Serializable
private data class ChangeData(val ids: List<String>)

/** One server-sent event as a [LiveEvent], or `null` for unknown or broken ones. */
internal fun parseLiveEvent(name: String?, data: String?): LiveEvent? = try {
    when (name) {
        "post" -> liveJson.decodeFromString<NewPostData>(data ?: "")
            .let { LiveEvent.NewPost(it.id, it.parentId, it.authorId, it.reposted) }
        "change" -> LiveEvent.Changed(liveJson.decodeFromString<ChangeData>(data ?: "").ids)
        "resync" -> LiveEvent.Resync
        "account" -> LiveEvent.Account
        "approval" -> LiveEvent.Approval
        "waitlist" -> LiveEvent.Waitlist
        else -> null
    }
} catch (_: IllegalArgumentException) {
    null
}
