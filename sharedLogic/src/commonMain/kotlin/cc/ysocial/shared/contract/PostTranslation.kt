package cc.ysocial.shared.contract

import kotlinx.serialization.Serializable

/**
 * A post's text in another language. [source] is the language the server detected, as a language
 * code, or null when it couldn't tell. When the post already was in [target], [translated] is
 * false and [text] is the original.
 */
@Serializable
data class PostTranslation(
    val text: String,
    val source: String? = null,
    val target: String,
    val translated: Boolean = true,
)
