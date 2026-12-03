@file:OptIn(ExperimentalJsExport::class)

package cc.ysocial.shared.contract

import kotlin.js.ExperimentalJsExport
import kotlin.js.JsExport
import kotlinx.serialization.Serializable

/** A user as embedded in posts, activity and profiles. */
@JsExport
@Serializable
data class User(
    val id: String,
    val handle: String,
    val displayName: String,
    val avatarUrl: String?,
    @Serializable(with = PaintOrNullSerializer::class)
    val paint: Paint? = null,
    @Serializable(with = EveStarOrNullSerializer::class)
    val eveStar: EveStar? = null,
)

/** Advent calendar badge: the year and how many doors were opened. */
@JsExport
@Serializable
data class EveStar(
    val year: Int,
    val doors: Int,
)

/** The visible part of a profile banner, in image pixels. */
@JsExport
@Serializable
data class BannerCrop(
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
)
