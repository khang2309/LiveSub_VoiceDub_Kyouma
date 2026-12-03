package com.kyouma.livesubandroid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ScreenRegionMapperTest {
    @Test
    fun mapsOverlayCoordinatesToDifferentCaptureResolution() {
        val mapped = ScreenRegionMapper.map(
            left = 100f, top = 50f, right = 500f, bottom = 250f,
            overlayWidth = 1000, overlayHeight = 500,
            imageWidth = 2000, imageHeight = 1000
        )
        assertEquals(200, mapped.left)
        assertEquals(100, mapped.top)
        assertEquals(1000, mapped.right)
        assertEquals(500, mapped.bottom)
    }

    @Test
    fun clipsSelectionToOverlayAndRoundsOutward() {
        val mapped = ScreenRegionMapper.map(
            left = -5f, top = 10.2f, right = 20.1f, bottom = 30.1f,
            overlayWidth = 100, overlayHeight = 100,
            imageWidth = 300, imageHeight = 300
        )
        assertEquals(0, mapped.left)
        assertEquals(30, mapped.top)
        assertEquals(61, mapped.right)
        assertEquals(91, mapped.bottom)
    }

    @Test
    fun keepsAtLeastOnePixelForSmallValidSelection() {
        val mapped = ScreenRegionMapper.map(
            left = 99.9f, top = 99.9f, right = 100f, bottom = 100f,
            overlayWidth = 100, overlayHeight = 100,
            imageWidth = 50, imageHeight = 50
        )
        assertEquals(49, mapped.left)
        assertEquals(49, mapped.top)
        assertEquals(50, mapped.right)
        assertEquals(50, mapped.bottom)
    }

    @Test
    fun mapsFullDisplayOverlayIntoAppWindowWithDifferentAspectRatio() {
        val mapped = ScreenRegionMapper.map(
            left = 270f, top = 520f, right = 810f, bottom = 1040f,
            overlayWidth = 1080, overlayHeight = 2400,
            imageWidth = 1080, imageHeight = 1920
        )
        assertEquals(270, mapped.left)
        assertEquals(416, mapped.top)
        assertEquals(810, mapped.right)
        assertEquals(832, mapped.bottom)
    }

    @Test
    fun rejectsInvalidDimensionsAndEmptySelection() {
        assertThrows(IllegalArgumentException::class.java) {
            ScreenRegionMapper.map(0f, 0f, 1f, 1f, 0, 10, 10, 10)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ScreenRegionMapper.map(5f, 5f, 5f, 10f, 10, 10, 10, 10)
        }
    }
}
