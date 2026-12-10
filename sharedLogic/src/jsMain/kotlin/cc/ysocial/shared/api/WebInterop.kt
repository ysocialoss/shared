package cc.ysocial.shared.api

import cc.ysocial.shared.contract.Session
import cc.ysocial.shared.network.HttpClientFactory
import cc.ysocial.shared.network.RetryPolicy
import kotlin.js.Promise
import kotlinx.browser.window
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.await
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerializationStrategy
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import web.abort.AbortSignal

/*
 * The JS facades hand out plain objects shaped like the API's JSON, the same shape the web's zod
 * schemas produce: `kind: "linear"`, string enums, arrays and `null` defaults. Web code written
 * against the zod types keeps working, including narrowing on `authenticated` and object spreads.
 */

/** Encodes every field, defaults and nulls included, as zod's parse output has them. */
private val plainJson = Json {
    encodeDefaults = true
    explicitNulls = true
}

internal fun <T> toPlain(serializer: SerializationStrategy<T>, value: T): dynamic =
    toPlain(plainJson.encodeToJsonElement(serializer, value))

internal fun Session.toPlain(): dynamic = toPlain(toJson())

internal fun toPlain(json: JsonElement): dynamic = JSON.parse(json.toString())

/**
 * Reads a plain object from web code, e.g. a post's `poll` or a `PostInput`. Missing and
 * `undefined` fields take their defaults; a value of the wrong shape throws.
 */
internal fun <T> fromPlain(deserializer: DeserializationStrategy<T>, value: dynamic): T {
    // JSON.stringify(undefined) is undefined, which would fail with an unhelpful TypeError.
    require(value != null) { "Expected an object, got $value" }
    return HttpClientFactory.json.decodeFromString(deserializer, JSON.stringify(value))
}

/**
 * The bytes of a `Blob` (or `File`), `ArrayBuffer` or typed array such as `Uint8Array`, copied.
 * Anything else throws.
 */
internal suspend fun bytesOf(data: dynamic): ByteArray {
    val isBlob = js("typeof Blob !== 'undefined' && data instanceof Blob") as Boolean
    val source: dynamic = if (isBlob) data.arrayBuffer().unsafeCast<Promise<dynamic>>().await() else data
    val bytes: dynamic = js(
        "source instanceof ArrayBuffer ? new Int8Array(source.slice(0)) : " +
            "ArrayBuffer.isView(source) ? new Int8Array(source.buffer.slice(source.byteOffset, source.byteOffset + source.byteLength)) : null",
    )
    require(bytes != null) { "Expected a Blob, ArrayBuffer or typed array" }
    return bytes.unsafeCast<ByteArray>()
}

/** [bytes] as a `Uint8Array` over the same memory. */
internal fun uint8Array(bytes: ByteArray): dynamic =
    js("new Uint8Array(bytes.buffer, bytes.byteOffset, bytes.length)")

/**
 * Collects [flow] until the returned function is called, handing each item to [onEvent] as
 * [plain] makes it (items it maps to `null` are skipped). A failure other than stopping goes to
 * [onError] and ends the watch.
 */
internal fun <T> CoroutineScope.watch(
    flow: Flow<T>,
    onEvent: (dynamic) -> Unit,
    onError: ((Throwable) -> Unit)?,
    plain: (T) -> dynamic,
): () -> Unit {
    val job = launch {
        try {
            flow.collect { item ->
                // Not `?.let`: on a dynamic value that would call a JS method named `let`.
                val value: dynamic = plain(item)
                if (value != null) onEvent(value)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            onError?.invoke(error)
        }
    }
    return { job.cancel() }
}

/** A plain object with these fields; `null` values are kept. */
internal fun plainObject(vararg fields: Pair<String, Any?>): dynamic {
    val result: dynamic = js("({})")
    for ((name, value) in fields) result[name] = value
    return result
}

/** `Session` has no serializer for writing: `authenticated` and `needsOnboarding` are put back here. */
internal fun Session.toJson(): JsonObject = when (this) {
    Session.Anonymous -> JsonObject(mapOf("authenticated" to JsonPrimitive(false)))
    is Session.Onboarding -> JsonObject(
        mapOf("authenticated" to JsonPrimitive(true), "needsOnboarding" to JsonPrimitive(true), "user" to JsonNull) +
            plainJson.encodeToJsonElement(Session.Onboarding.serializer(), this).jsonObject,
    )
    is Session.Active -> JsonObject(
        mapOf("authenticated" to JsonPrimitive(true), "needsOnboarding" to JsonPrimitive(false)) +
            plainJson.encodeToJsonElement(Session.Active.serializer(), this).jsonObject,
    )
}

private var connectionRetryListener: (() -> (() -> Unit))? = null

/**
 * Tells the web app when requests start retrying, e.g. to show a "reconnecting" banner:
 * [listener] is called when a request starts retrying and returns the function to call once
 * it is done. Applies to `AuthApi`, `PaintsApi` and every other facade.
 */
@JsExport
fun setConnectionRetryListener(listener: (() -> (() -> Unit))?) {
    connectionRetryListener = listener
}

/** The client for the API at the page's own origin, reporting retries to the listener above. */
private val sharedWebClient by lazy {
    HttpClientFactory.create(
        window.location.origin,
        retry = RetryPolicy(onRetry = { connectionRetryListener?.invoke() ?: {} }),
    )
}

/** The one client every facade shares; the browser carries the session in cookies. */
internal fun webClient() = sharedWebClient

/**
 * Runs [block] as a promise that [signal] can cancel. An aborted call rejects with
 * `signal.reason` (an `AbortError`/`TimeoutError` DOMException), like `fetch` does.
 * Request failures reject with an `ApiError`; a call used wrongly rejects with an
 * `IllegalArgumentException` or `IllegalStateException`, and a plain object of the wrong shape
 * with a `SerializationException`.
 */
internal fun <T> CoroutineScope.abortablePromise(signal: AbortSignal?, block: suspend () -> T): Promise<T> =
    Promise { resolve, reject ->
        fun aborted() = signal != null && signal.asDynamic().aborted == true
        fun abortReason() = signal.asDynamic().reason.unsafeCast<Throwable>()

        if (aborted()) {
            reject(abortReason())
            return@Promise
        }
        lateinit var job: Job
        val onAbort: (dynamic) -> Unit = {
            job.cancel()
            reject(abortReason())
        }
        job = launch {
            try {
                resolve(block())
            } catch (cause: CancellationException) {
                if (!aborted()) reject(cause)
            } catch (cause: Throwable) {
                reject(cause)
            } finally {
                signal?.asDynamic()?.removeEventListener("abort", onAbort)
            }
        }
        signal?.asDynamic()?.addEventListener("abort", onAbort)
    }
