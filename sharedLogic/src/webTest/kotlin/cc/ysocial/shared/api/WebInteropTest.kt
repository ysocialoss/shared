package cc.ysocial.shared.api

import cc.ysocial.shared.contract.CatalogPaint
import cc.ysocial.shared.contract.Session
import cc.ysocial.shared.network.HttpClientFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.await
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.builtins.ListSerializer

/** The JS facades must hand out the same shapes the web's zod schemas produce. */
class WebInteropTest {

    private fun session(json: String): Session = HttpClientFactory.json.decodeFromString(Session.serializer(), json)

    @Test
    fun activeSessionIsPlainObjectWithFlags() {
        val plain = session(
            """
            {"authenticated": true, "needsOnboarding": false, "translation": true, "avatarUrl": null,
             "suggestedHandle": "d",
             "user": {"id": "u1", "handle": "d", "displayName": "D", "avatarUrl": null,
                      "bannerUrl": null, "bannerCrop": null, "navigation": ["search", "feed"],
                      "paint": {"id": "p", "name": "P", "definition":
                        {"kind": "linear", "angle": 90, "stops": [{"color": "#000000", "at": 0}, {"color": "#ffffff", "at": 1}]}}}}
            """,
        ).toPlain()

        assertEquals(true, plain.authenticated)
        assertEquals(false, plain.needsOnboarding)
        assertEquals(true, plain.translation)
        assertEquals(false, plain.pendingApproval)
        assertNull(plain.ban)
        assertEquals(true, plain.termsCurrent)
        val navigation = plain.user.navigation
        assertTrue(js("Array.isArray(navigation)") as Boolean)
        assertEquals("search,feed", navigation.join(",") as String)
        val definition = plain.user.paint.definition
        assertEquals("linear", definition.kind)
        assertEquals(undefined, definition.interpolation)
        assertEquals("#ffffff", definition.stops[1].color)
        assertNull(plain.user.eveStar)
        assertEquals("", plain.user.pronouns)
    }

    @Test
    fun anonymousAndOnboardingSessions() {
        assertEquals("""{"authenticated":false}""", JSON.stringify(session("""{"authenticated":false}""").toPlain()))

        val onboarding = session(
            """{"authenticated":true,"needsOnboarding":true,"user":null,"avatarUrl":null,"suggestedHandle":"d"}""",
        ).toPlain()
        assertEquals(true, onboarding.needsOnboarding)
        assertNull(onboarding.user)
        assertEquals("d", onboarding.suggestedHandle)
        assertEquals("", onboarding.termsVersion)
    }

    @Test
    fun catalogPaintKeepsEnumStrings() {
        val paints = HttpClientFactory.json.decodeFromString(
            ListSerializer(CatalogPaint.serializer()),
            """[{"id":"p","name":"P","isFree":true,"owned":false,"definition":
               {"kind":"radial","shape":"ellipse","stops":[{"color":"#000000","at":0},{"color":"#ffffff","at":1}]}}]""",
        )
        val plain = toPlain(ListSerializer(CatalogPaint.serializer()), paints)

        assertEquals("radial", plain[0].definition.kind)
        assertEquals("ellipse", plain[0].definition.shape)
        assertEquals(false, plain[0].owned)
    }

    @Test
    fun abortedSignalRejectsWithItsReason() = runTest {
        val controller: dynamic = js("new AbortController()")
        val started = CompletableDeferred<Unit>()
        val promise = MainScope().abortablePromise(controller.signal) {
            started.complete(Unit)
            CompletableDeferred<String>().await()
        }
        started.await()

        controller.abort()

        val reason = runCatching { promise.await() }.exceptionOrNull()
        assertEquals("AbortError", reason.asDynamic().name)
    }

    @Test
    fun alreadyAbortedSignalRejectsWithoutRunning() = runTest {
        val controller: dynamic = js("new AbortController()")
        controller.abort()
        var ran = false

        val reason = runCatching {
            MainScope().abortablePromise(controller.signal) { ran = true }.await()
        }.exceptionOrNull()

        assertEquals("AbortError", reason.asDynamic().name)
        assertEquals(false, ran)
    }

    @Test
    fun resolvesWithoutSignal() = runTest {
        assertEquals("ok", MainScope().abortablePromise(null) { "ok" }.await())
    }
}
