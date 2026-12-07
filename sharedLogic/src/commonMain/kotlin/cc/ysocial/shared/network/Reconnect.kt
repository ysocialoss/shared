package cc.ysocial.shared.network

/** How long realtime connections wait before reconnecting: 1s, 2s, 4s, ... up to [maxDelayMs]. */
data class ReconnectPolicy(
    val baseDelayMs: Long = 1_000,
    val maxDelayMs: Long = 30_000,
) {
    /** [attempt] counts failed attempts in a row, from 0. */
    internal fun delayFor(attempt: Int): Long =
        (baseDelayMs shl attempt.coerceIn(0, 10)).coerceAtMost(maxDelayMs)
}
