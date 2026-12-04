package cc.ysocial.shared.api

import cc.ysocial.shared.contract.Session
import cc.ysocial.shared.network.HttpClientFactory
import cc.ysocial.shared.network.RetryPolicy
import kotlin.js.Promise
import kotlinx.browser.window
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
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

private fun toPlain(json: JsonElement): dynamic = JSON.parse(json.toString())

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

/** Client for the API at the page's own origin, reporting retries to the listener above. */
internal fun webClient() =
    HttpClientFactory.create(
        window.location.origin,
        retry = RetryPolicy(onRetry = { connectionRetryListener?.invoke() ?: {} }),
    )

/**
 * Runs [block] as a promise that [signal] can cancel. An aborted call rejects with
 * `signal.reason` (an `AbortError`/`TimeoutError` DOMException), like `fetch` does.
 * Other failures reject with an `ApiError`.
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
