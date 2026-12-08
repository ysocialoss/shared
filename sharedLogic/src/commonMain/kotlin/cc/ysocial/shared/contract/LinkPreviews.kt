package cc.ysocial.shared.contract

import cc.ysocial.shared.contract.serialization.LenientListSerializer
import kotlinx.serialization.Serializable

/**
 * Response of `GET /api/posts/:id/link-previews`: details for the website links in a post's text,
 * four links per page. Only the first page has [previews], a card for the post's first link.
 */
@Serializable
data class PostLinkPreviews(
    @Serializable(with = WebsiteLinkListSerializer::class)
    val links: List<WebsiteLink> = emptyList(),
    @Serializable(with = WebsitePreviewListSerializer::class)
    val previews: List<WebsitePreview> = emptyList(),
    /** Pass as `offset` for the next page of [links]; null at the end. */
    val nextOffset: Int? = null,
)

/** A link in a post's text, with its page title. [iconKey] loads the site's icon. */
@Serializable
data class WebsiteLink(val href: String, val title: String, val iconKey: String? = null)

/**
 * A preview card for a link. Images ([imageKey]) and icons ([iconKey]) load through
 * [cc.ysocial.shared.network.MediaUrl.linkPreviewImage] and
 * [cc.ysocial.shared.network.MediaUrl.linkPreviewIcon].
 */
@Serializable
data class WebsitePreview(
    /** `image` for a link straight to an image, shown as just the image; missing for web pages. */
    val kind: String? = null,
    val href: String,
    val title: String,
    val description: String? = null,
    val siteName: String? = null,
    val imageKey: String? = null,
    val iconKey: String? = null,
) {
    val isImage: Boolean get() = kind == "image"
}

internal object WebsiteLinkListSerializer : LenientListSerializer<WebsiteLink>(WebsiteLink.serializer())

internal object WebsitePreviewListSerializer : LenientListSerializer<WebsitePreview>(WebsitePreview.serializer())
