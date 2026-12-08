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

    @Test
    fun postMediaPaths() {
        assertEquals("https://ysocial.cc/api/post-images/i%201", MediaUrl.postImage(base, "i 1"))
        assertEquals("https://ysocial.cc/api/songs/42/preview", MediaUrl.songPreview(base, 42))
        assertEquals("https://ysocial.cc/api/posts/p1/link-preview-image/k", MediaUrl.linkPreviewImage(base, "p1", "k"))
        assertEquals("https://ysocial.cc/api/posts/p1/link-preview-icon/k", MediaUrl.linkPreviewIcon(base, "p1", "k"))
    }

    @Test
    fun songCoversUseAServedSize() {
        assertEquals("https://ysocial.cc/api/songs/covers/abc?size=120", MediaUrl.songCover(base, "abc", 100))
        assertEquals("https://ysocial.cc/api/songs/covers/abc?size=500", MediaUrl.songCover(base, "abc", 2000))
        assertNull(MediaUrl.songCover(base, null))
    }
}
