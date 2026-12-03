@file:OptIn(ExperimentalJsExport::class, ExperimentalSerializationApi::class)

package cc.ysocial.shared.contract

import kotlin.js.ExperimentalJsExport
import kotlin.js.JsExport
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonClassDiscriminator

private val HEX_COLOR = Regex("^#[0-9a-fA-F]{6}$")
private val STOP_COUNT = 2..8

@JsExport
@Serializable
data class PaintStop(
    val color: String,
    val at: Double,
) {
    init {
        require(HEX_COLOR.matches(color)) { "Paint stop color must be #RRGGBB, was '$color'" }
        require(at in 0.0..1.0) { "Paint stop position must be within 0..1, was $at" }
    }
}

@JsExport
@Serializable
@JsonClassDiscriminator("kind")
sealed class PaintDefinition {
    abstract val stops: List<PaintStop>

    @Serializable
    @SerialName("linear")
    data class Linear(
        val angle: Double,
        override val stops: List<PaintStop>,
        // Absent rather than null when encoded, as the API sends it.
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val interpolation: Interpolation? = null,
    ) : PaintDefinition() {
        init {
            require(angle in 0.0..360.0) { "Linear paint angle must be within 0..360, was $angle" }
            requireStopCount(stops)
        }
    }

    @Serializable
    @SerialName("radial")
    data class Radial(
        val shape: Shape,
        override val stops: List<PaintStop>,
    ) : PaintDefinition() {
        init {
            requireStopCount(stops)
        }
    }

    @Serializable
    enum class Interpolation {
        @SerialName("step")
        STEP,
    }

    @Serializable
    enum class Shape {
        @SerialName("circle")
        CIRCLE,

        @SerialName("ellipse")
        ELLIPSE,
    }
}

private fun requireStopCount(stops: List<PaintStop>) {
    require(stops.size in STOP_COUNT) { "A paint needs ${STOP_COUNT.first}..${STOP_COUNT.last} stops, had ${stops.size}" }
}

/** A name paint as shown on a user. */
@JsExport
@Serializable
data class Paint(
    val id: String,
    val name: String,
    val definition: PaintDefinition,
)

/** A paint in the catalog of `GET /api/paints`, with the current user's ownership. */
@JsExport
@Serializable
data class CatalogPaint(
    val id: String,
    val name: String,
    val definition: PaintDefinition,
    val isFree: Boolean,
    val owned: Boolean,
)

/** Response of `GET /api/paints`. Paints that fail to decode are left out, not fatal. */
@Serializable
internal data class PaintCatalogResponse(
    @Serializable(with = CatalogPaintListSerializer::class)
    val paints: List<CatalogPaint>,
)

/** Response of `PUT /api/paints/me`. */
@Serializable
internal data class SelectedPaint(
    val paintId: String?,
)
