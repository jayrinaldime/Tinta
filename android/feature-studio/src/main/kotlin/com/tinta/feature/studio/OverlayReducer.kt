package com.tinta.feature.studio

import com.tinta.core.model.ImageLayer
import com.tinta.core.model.ShapeLayer
import com.tinta.core.model.SlideItem
import com.tinta.core.model.TextLayer
import kotlin.math.abs

/**
 * Pure, stateless overlay reducers for [TextLayer], [ImageLayer], and [ShapeLayer] transforms
 * and unified `zIndex` ordering on a [SlideItem].
 */
object OverlayReducer {
    fun normalizeAngle(angleDeg: Float): Float {
        var normalized = angleDeg % 360f
        if (normalized > 180f) normalized -= 360f
        if (normalized < -180f) normalized += 360f
        return normalized
    }

    fun applySnappedRotation(
        currentDeg: Float,
        deltaDeg: Float,
    ): Float {
        val raw = normalizeAngle(currentDeg + deltaDeg)
        return if (abs(raw) <= ROTATION_SNAP_THRESHOLD_DEG) 0f else raw
    }

    fun clampPosition(value: Float): Float = value.coerceIn(0.05f, 0.95f)

    fun updateTextLayer(
        slide: SlideItem,
        layerId: String,
        transform: (TextLayer) -> TextLayer,
    ): SlideItem {
        val index = slide.textLayers.indexOfFirst { it.id == layerId }
        if (index < 0) return slide
        val updated = slide.textLayers.toMutableList()
        updated[index] = transform(updated[index])
        return slide.copy(textLayers = updated)
    }

    fun updateImageLayer(
        slide: SlideItem,
        layerId: String,
        transform: (ImageLayer) -> ImageLayer,
    ): SlideItem {
        val index = slide.imageLayers.indexOfFirst { it.id == layerId }
        if (index < 0) return slide
        val updated = slide.imageLayers.toMutableList()
        updated[index] = transform(updated[index])
        return slide.copy(imageLayers = updated)
    }

    fun updateShapeLayer(
        slide: SlideItem,
        layerId: String,
        transform: (ShapeLayer) -> ShapeLayer,
    ): SlideItem {
        val index = slide.shapeLayers.indexOfFirst { it.id == layerId }
        if (index < 0) return slide
        val updated = slide.shapeLayers.toMutableList()
        updated[index] = transform(updated[index])
        return slide.copy(shapeLayers = updated)
    }

    fun reorderOverlay(
        slide: SlideItem,
        overlayId: String,
        delta: Int,
    ): SlideItem {
        val ordered = slide.orderedOverlays().toMutableList()
        val index = ordered.indexOfFirst { it.id == overlayId }
        if (index < 0) return slide
        val targetIndex = (index + delta).coerceIn(0, ordered.lastIndex)
        if (targetIndex == index) return slide
        val moved = ordered.removeAt(index)
        ordered.add(targetIndex, moved)

        val newZById = ordered.mapIndexed { z, item -> item.id to z }.toMap()
        return slide.copy(
            textLayers = slide.textLayers.map { it.copy(zIndex = newZById[it.id] ?: it.zIndex) },
            imageLayers = slide.imageLayers.map { it.copy(zIndex = newZById[it.id] ?: it.zIndex) },
            shapeLayers = slide.shapeLayers.map { it.copy(zIndex = newZById[it.id] ?: it.zIndex) },
        )
    }
}
