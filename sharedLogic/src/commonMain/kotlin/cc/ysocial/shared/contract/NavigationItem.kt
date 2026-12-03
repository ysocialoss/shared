@file:OptIn(ExperimentalJsExport::class)

package cc.ysocial.shared.contract

import kotlin.js.ExperimentalJsExport
import kotlin.js.JsExport
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonNull

/** An entry the user can pin to their navigation. */
@JsExport
@Serializable
enum class NavigationItem {
    @SerialName("feed") FEED,
    @SerialName("following") FOLLOWING,
    @SerialName("search") SEARCH,
    @SerialName("messages") MESSAGES,
    @SerialName("activity") ACTIVITY,
    @SerialName("communities") COMMUNITIES,
    @SerialName("profile") PROFILE,
    @SerialName("saved") SAVED,
}

/**
 * The user's navigation: `null` means the default layout. Unknown entries (from a newer API) are
 * dropped and duplicates removed, so an old client never fails on them.
 */
internal object NavigationItemsSerializer : KSerializer<List<NavigationItem>?> {
    private val delegate = ListSerializer(NavigationItem.serializer()).nullable
    override val descriptor: SerialDescriptor = delegate.descriptor

    override fun deserialize(decoder: Decoder): List<NavigationItem>? {
        val json = decoder as? JsonDecoder ?: error("NavigationItemsSerializer only supports Json")
        return when (val element = json.decodeJsonElement()) {
            is JsonNull -> null
            is JsonArray -> element.mapNotNull { item ->
                try {
                    json.json.decodeFromJsonElement(NavigationItem.serializer(), item)
                } catch (_: IllegalArgumentException) {
                    null
                }
            }.distinct()
            else -> throw SerializationException("navigation must be an array or null")
        }
    }

    override fun serialize(encoder: Encoder, value: List<NavigationItem>?) = delegate.serialize(encoder, value)
}
