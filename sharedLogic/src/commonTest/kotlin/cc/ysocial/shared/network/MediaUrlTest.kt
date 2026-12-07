package cc.ysocial.shared.network

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MediaUrlTest {
    private val base = "https://ysocial.cc/"

    @Test
    fun uploadsResolveAgainstTheApi() =
        assertEquals("https://ysocial.cc/api/avatars/a.avif", MediaUrl.resolve(base, "/api/avatars/a.avif"))

    @Test
    fun providerPicturesStayAsTheyAre() =
        assertEquals("https://cdn.example.com/p.png", MediaUrl.resolve(base, "https://cdn.example.com/p.png"))

    @Test
    fun otherValuesAreRefused() {
        for (value in listOf(null, "", "  ", "//evil.example/x.png", "javascript:alert(1)", "data:image/png;base64,AA", "api/avatars/a.avif")) {
            assertNull(MediaUrl.resolve(base, value), value)
        }
    }

    @Test
    fun klipyGifsGoThroughTheProxy() {
        assertEquals(
            "https://api.example/api/gifs/media?u=https%3A%2F%2Fstatic2.klipy.com%2Fa.gif",
            MediaUrl.gif("https://api.example/", "https://static2.klipy.com/a.gif"),
        )
        assertEquals("https://media.example/a.gif", MediaUrl.gif("https://api.example", "https://media.example/a.gif"))
        assertEquals(null, MediaUrl.gif("https://api.example", "http://static.klipy.com/a.gif"))
    }
}
