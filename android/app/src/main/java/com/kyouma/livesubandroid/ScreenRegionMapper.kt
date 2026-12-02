package com.kyouma.livesubandroid

import kotlin.math.ceil
import kotlin.math.floor

/** Maps a rectangle selected in overlay-local pixels to the actual captured image. */
object ScreenRegionMapper {
    data class PixelRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width: Int get() = right - left
        val height: Int get() = bottom - top
    }

    fun map(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        overlayWidth: Int,
        overlayHeight: Int,
        imageWidth: Int,
        imageHeight: Int
    ): PixelRect {
        require(overlayWidth > 0 && overlayHeight > 0) { "Overlay dimensions must be positive" }
        require(imageWidth > 0 && imageHeight > 0) { "Image dimensions must be positive" }
        require(left.isFinite() && top.isFinite() && right.isFinite() && bottom.isFinite()) {
            "Selection coordinates must be finite"
        }
        require(right > left && bottom > top) { "Selection rectangle must have positive area" }

        val clippedLeft = left.coerceIn(0f, overlayWidth.toFloat())
        val clippedTop = top.coerceIn(0f, overlayHeight.toFloat())
        val clippedRight = right.coerceIn(0f, overlayWidth.toFloat())
        val clippedBottom = bottom.coerceIn(0f, overlayHeight.toFloat())
        require(clippedRight > clippedLeft && clippedBottom > clippedTop) {
            "Selection does not intersect the overlay"
        }

        val pixelLeft = floor(clippedLeft / overlayWidth * imageWidth)
            .toInt().coerceIn(0, imageWidth - 1)
        val pixelTop = floor(clippedTop / overlayHeight * imageHeight)
            .toInt().coerceIn(0, imageHeight - 1)
        val pixelRight = ceil(clippedRight / overlayWidth * imageWidth)
            .toInt().coerceIn(pixelLeft + 1, imageWidth)
        val pixelBottom = ceil(clippedBottom / overlayHeight * imageHeight)
            .toInt().coerceIn(pixelTop + 1, imageHeight)

        return PixelRect(pixelLeft, pixelTop, pixelRight, pixelBottom)
    }
}
