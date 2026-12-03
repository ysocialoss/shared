package cc.ysocial.shared.contract

import cc.ysocial.shared.contract.serialization.LenientListSerializer
import cc.ysocial.shared.contract.serialization.OrNullSerializer

internal object CatalogPaintListSerializer : LenientListSerializer<CatalogPaint>(CatalogPaint.serializer())

internal object PaintOrNullSerializer : OrNullSerializer<Paint>(Paint.serializer())

internal object EveStarOrNullSerializer : OrNullSerializer<EveStar>(EveStar.serializer())
