package cc.ysocial.shared.contract.serialization

import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder

/*
 * Counterparts of zod's `z.catch(...)`: a value that fails to decode degrades instead of failing the whole response
 */

/**
 * Decodes a JSON array and drops elements that fail to decode.
 *
 * Use through a subclass so it can be named in `@Serializable(with = ...)`:
 * `object FooListSerializer : LenientListSerializer<Foo>(Foo.serializer())`
 */
abstract class LenientListSerializer<T>(private val element: KSerializer<T>) : KSerializer<List<T>> {
    private val delegate = ListSerializer(element)
    override val descriptor: SerialDescriptor = delegate.descriptor

    override fun deserialize(decoder: Decoder): List<T> {
        val json = decoder.asJsonDecoder()
        val array = json.decodeJsonElement() as? JsonArray ?: return emptyList()
        return array.mapNotNull { item ->
            try {
                json.json.decodeFromJsonElement(element, item)
            } catch (_: IllegalArgumentException) {
                // SerializationException and failed `require` checks both land here.
                null
            }
        }
    }

    override fun serialize(encoder: Encoder, value: List<T>) = delegate.serialize(encoder, value)
}

/**
 * Decodes a nullable value and falls back to `null` when it fails to decode.
 *
 * Use through a subclass: `object FooOrNullSerializer : OrNullSerializer<Foo>(Foo.serializer())`
 */
abstract class OrNullSerializer<T : Any>(private val element: KSerializer<T>) : KSerializer<T?> {
    private val delegate = element.nullable
    override val descriptor: SerialDescriptor = delegate.descriptor

    override fun deserialize(decoder: Decoder): T? {
        val json = decoder.asJsonDecoder()
        val item = json.decodeJsonElement()
        return try {
            json.json.decodeFromJsonElement(delegate, item)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    override fun serialize(encoder: Encoder, value: T?) = delegate.serialize(encoder, value)
}

private fun Decoder.asJsonDecoder(): JsonDecoder =
    this as? JsonDecoder ?: error("Lenient serializers only support the Json format")
