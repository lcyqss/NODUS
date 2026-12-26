package com.mihomo.gateway.ui.connections

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Test

class TopologyZoomTest {

    @Test
    fun singleFingerPanMovesGraphOneToOne() {
        val (scale, offset) = zoomAround(
            centroid = Offset(100f, 200f),
            pan = Offset(14f, -9f),
            zoom = 1f,
            scale = 0.8f,
            offset = Offset(12f, 30f)
        )
        assertEquals(0.8f, scale, 0.0001f)
        assertEquals(Offset(26f, 21f), offset)
    }

    @Test
    fun pinchKeepsWorldPointUnderCentroid() {
        val centroid = Offset(540f, 720f)
        val oldScale = 0.75f
        val oldOffset = Offset(32f, -18f)
        val world = (centroid - oldOffset) / oldScale

        val (newScale, newOffset) = zoomAround(
            centroid = centroid,
            pan = Offset.Zero,
            zoom = 1.6f,
            scale = oldScale,
            offset = oldOffset
        )

        assertEquals(1.2f, newScale, 0.0001f)
        val screenAfter = world * newScale + newOffset
        assertEquals(centroid.x, screenAfter.x, 0.01f)
        assertEquals(centroid.y, screenAfter.y, 0.01f)
    }

    @Test
    fun pinchWithPanMovesCentroidByPan() {
        val centroid = Offset(300f, 400f)
        val pan = Offset(25f, -40f)
        val world = (centroid - Offset(5f, 5f)) / 1f

        val (newScale, newOffset) = zoomAround(
            centroid = centroid,
            pan = pan,
            zoom = 2f,
            scale = 1f,
            offset = Offset(5f, 5f)
        )

        assertEquals(2f, newScale, 0.0001f)
        val screenAfter = world * newScale + newOffset
        assertEquals(centroid.x + pan.x, screenAfter.x, 0.01f)
        assertEquals(centroid.y + pan.y, screenAfter.y, 0.01f)
    }

    @Test
    fun zoomScaleIsClamped() {
        val (maxScale, _) = zoomAround(
            centroid = Offset.Zero,
            pan = Offset.Zero,
            zoom = 100f,
            scale = 1f,
            offset = Offset.Zero
        )
        assertEquals(2.5f, maxScale, 0.0001f)

        val (minScale, _) = zoomAround(
            centroid = Offset.Zero,
            pan = Offset.Zero,
            zoom = 0.001f,
            scale = 1f,
            offset = Offset.Zero
        )
        assertEquals(0.3f, minScale, 0.0001f)
    }
}
