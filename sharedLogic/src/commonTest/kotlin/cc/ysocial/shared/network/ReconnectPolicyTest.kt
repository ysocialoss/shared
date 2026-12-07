package cc.ysocial.shared.network

import kotlin.test.Test
import kotlin.test.assertEquals

class ReconnectPolicyTest {
    @Test
    fun doublesUpToTheCap() {
        val policy = ReconnectPolicy(baseDelayMs = 1_000, maxDelayMs = 30_000)
        assertEquals(listOf(1_000L, 2_000, 4_000, 8_000, 16_000, 30_000, 30_000), (0..6).map(policy::delayFor))
        assertEquals(30_000L, policy.delayFor(1_000))
    }
}
