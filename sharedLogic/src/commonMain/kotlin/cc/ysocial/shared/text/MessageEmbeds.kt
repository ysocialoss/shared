package cc.ysocial.shared.text

/** A card under a direct message for one of its links. [host] labels it, e.g. `youtube.com`. */
sealed interface MessageEmbed {
    val href: String
    val host: String

    /** A post on this site: show a preview of it. */
    data class Post(override val href: String, override val host: String, val postId: String) : MessageEmbed

    /** A profile on this site (`/@handle`): show its card. */
    data class Profile(override val href: String, override val host: String, val handle: String) : MessageEmbed

    /** A YouTube video. Nothing loads from YouTube until the user asks. */
    data class YouTube(override val href: String, override val host: String, val videoId: String) : MessageEmbed

    /** An image file on another site. Nothing loads from it until the user asks. */
    data class Image(override val href: String, override val host: String) : MessageEmbed

    /** Another website: the API's link preview card. */
    data class Website(override val href: String, override val host: String) : MessageEmbed
}

/**
 * Which links in a direct message get a card, like on the web: posts and profiles on this site,
 * YouTube videos, images and other https websites. Other links (events, local hosts, ports,
 * credentials, plain http) stay text only.
 */
object MessageEmbeds {
    /** At most this many links per message are looked at, cards or not. */
    const val MAX = 3

    /** The cards for [text]'s links, in order. [ownHosts] as in [PostText.parse]. */
    fun of(text: String, ownHosts: Set<String> = emptySet()): List<MessageEmbed> =
        PostText.links(text, ownHosts).distinctBy { it.href }.take(MAX).mapNotNull(::embed)

    /** The message is nothing but one post or profile link: show only its card, not the text. */
    fun isOnlyCard(text: String, ownHosts: Set<String> = emptySet()): Boolean {
        val link = PostText.links(text, ownHosts).singleOrNull() ?: return false
        val embed = embed(link)
        return (embed is MessageEmbed.Post || embed is MessageEmbed.Profile) && text.trim() == link.text
    }

    private val profilePath = Regex("^/@([a-z0-9_]{3,32})/?$")
    private val localHost = Regex("\\.(?:local|localhost|internal)$", RegexOption.IGNORE_CASE)
    private val imagePath = Regex("\\.(?:png|jpe?g|gif|webp|avif)$", RegexOption.IGNORE_CASE)
    private val youtubeHosts = setOf("youtube.com", "www.youtube.com", "m.youtube.com")
    private val youtubePath = Regex("^/(?:shorts|live|embed)/([^/]+)/?$")
    private val youtuBePath = Regex("^/([^/]+)/?$")
    private val videoId = Regex("^[\\w-]{11}$")

    private fun embed(link: PostInline.Link): MessageEmbed? {
        val rest = link.href.substringAfter("://")
        val authority = rest.substringBefore('/').substringBefore('?').substringBefore('#')
        if ('@' in authority) return null
        val host = authority.substringBefore(':').lowercase().trimEnd('.')
        val path = rest.drop(authority.length).substringBefore('?').substringBefore('#')
        return when (val target = link.target) {
            is LinkTarget.Post -> MessageEmbed.Post(link.href, host, target.postId)
            LinkTarget.Owned -> profilePath.find(path)?.let { MessageEmbed.Profile(link.href, host, it.groupValues[1]) }
            LinkTarget.External -> when {
                !link.href.startsWith("https://", ignoreCase = true) || !PostText.isWebsite(link.href) || localHost.containsMatchIn(host) -> null
                else -> youtubeId(host, path, rest)?.let { MessageEmbed.YouTube(link.href, host, it) }
                    ?: if (imagePath.containsMatchIn(path)) MessageEmbed.Image(link.href, host) else MessageEmbed.Website(link.href, host)
            }
            is LinkTarget.Event -> null
        }
    }

    private fun youtubeId(host: String, path: String, rest: String): String? {
        val id = when (host) {
            "youtu.be" -> youtuBePath.find(path)?.groupValues?.get(1)
            in youtubeHosts ->
                if (path == "/watch") {
                    rest.substringAfter('?', "").substringBefore('#').split('&')
                        .firstOrNull { it.startsWith("v=") }?.removePrefix("v=")
                } else {
                    youtubePath.find(path)?.groupValues?.get(1)
                }
            else -> null
        }
        return id?.takeIf { videoId.matches(it) }
    }
}
