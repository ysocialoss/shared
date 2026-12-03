package cc.ysocial.shared.network

import io.ktor.client.HttpClientConfig
import kotlinx.io.IOException

internal actual fun Throwable.isNetworkFailure(): Boolean = this is IOException

internal actual fun HttpClientConfig<*>.installPlatformDefaults() = Unit
