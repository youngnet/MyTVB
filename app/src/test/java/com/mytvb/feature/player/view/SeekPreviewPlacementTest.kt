package com.mytvb.feature.player.view

import org.junit.Assert.assertEquals
import org.junit.Test

class SeekPreviewPlacementTest {
    @Test
    fun frameFollowsThePlayhead() {
        assertEquals(785f, seekPreviewLeft(960.0, 350, 1920, 96), 0f)
        assertEquals(935.5f, seekPreviewLeft(1110.5, 350, 1920, 96), 0f)
    }

    @Test
    fun previewStaysInsideBothEndsOfTheTrack() {
        assertEquals(96f, seekPreviewLeft(96.0, 350, 1920, 96), 0f)
        assertEquals(1474f, seekPreviewLeft(1824.0, 350, 1920, 96), 0f)
    }

    @Test
    fun smallPlayerRelaxesMarginsWithoutInvertingTheBounds() {
        assertEquals(25f, seekPreviewLeft(96.0, 350, 400, 96), 0f)
        assertEquals(0f, seekPreviewLeft(310.0, 350, 320, 96), 0f)
        assertEquals(0f, seekPreviewLeft(-8.0, 350, 1920, -8), 0f)
    }
}
