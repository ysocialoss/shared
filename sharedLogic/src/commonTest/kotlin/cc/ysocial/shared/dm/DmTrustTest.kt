package cc.ysocial.shared.dm

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class DmTrustTest {
    private class MemoryStore : DmStore {
        val values = mutableMapOf<String, String>()
        override suspend fun get(key: String) = values[key]
        override suspend fun put(key: String, value: String) { values[key] = value }
        override suspend fun remove(key: String) { values.remove(key) }
    }

    private val owner = "11111111-1111-4111-8111-111111111111"
    private val contact = "22222222-2222-4222-8222-222222222222"

    @Test
    fun acceptsANewSecurityCodeWithoutAskingButRefusesAReplacedOne() = runTest {
        val trust = DmTrust(MemoryStore())
        val first = DmCrypto.generateDevice(contact)
        val second = DmCrypto.generateDevice(contact)

        assertTrue(trust.acceptRoot(owner, first))
        assertTrue(trust.acceptRoot(owner, second))
        assertTrue(trust.rootStatus(owner, second).trusted)
        // Going back to a replaced code can only be a replay.
        assertFalse(trust.acceptRoot(owner, first))
        assertTrue(trust.acceptRoot(owner, second))
    }
}
