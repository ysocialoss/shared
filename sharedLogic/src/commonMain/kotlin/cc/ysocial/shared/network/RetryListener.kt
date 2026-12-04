package cc.ysocial.shared.network

import io.ktor.client.plugins.api.Send
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.util.AttributeKey

/** Per request: whether it is retrying, and how to tell the listener it's done. */
internal class RetryListenerState(private val onRetry: () -> (() -> Unit)) {
    private var finish: (() -> Unit)? = null

    fun started() {
        if (finish == null) finish = onRetry()
    }

    fun done() {
        finish?.invoke()
        finish = null
    }
}

// Retried requests copy the attributes of the first one, so all attempts share this state.
internal val RetryState = AttributeKey<RetryListenerState>("RetryListenerState")

/** Reports retrying requests to [RetryPolicy.onRetry]; see `HttpClientFactory`. */
internal fun retryListenerPlugin(onRetry: () -> (() -> Unit)) = createClientPlugin("RetryListener") {
    on(Send) { request ->
        val state = RetryListenerState(onRetry)
        request.attributes.put(RetryState, state)
        try {
            proceed(request)
        } finally {
            state.done()
        }
    }
}
