package cc.ysocial.shared.network

import io.ktor.client.call.body
import io.ktor.client.statement.HttpResponse
import io.ktor.serialization.ContentConvertException

/**
 * Reads the body as [T], like `body()`, but a body that breaks the contract (wrong shape or a
 * failed `require` in an `init` block) throws `ApiError(502, "unexpected_response")`.
 * Use this instead of `body()` in API classes.
 */
suspend inline fun <reified T> HttpResponse.decode(): T =
    try {
        body<T>()
    } catch (cause: ContentConvertException) {
        throw unexpectedResponse(cause)
    } catch (cause: IllegalArgumentException) {
        throw unexpectedResponse(cause)
    }

@PublishedApi
internal fun HttpResponse.unexpectedResponse(cause: Throwable) = ApiError(
    status = 502,
    code = ApiError.UNEXPECTED_RESPONSE,
    endpoint = "${call.request.method.value} ${call.request.url.encodedPath}",
    cause = cause,
)
