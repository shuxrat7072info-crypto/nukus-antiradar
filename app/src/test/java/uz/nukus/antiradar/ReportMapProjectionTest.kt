package uz.nukus.antiradar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uz.nukus.antiradar.integration.ReportImageGenerator

class ReportMapProjectionTest {

    @Test
    fun webMercatorMonotonicityAcrossNukusCoords() {
        val xWest = ReportImageGenerator.lonToWorldX(59.55, 13)
        val xEast = ReportImageGenerator.lonToWorldX(59.65, 13)
        assertTrue(xEast > xWest)

        // North has smaller Y than South in Web Mercator
        val yNorth = ReportImageGenerator.latToWorldY(42.50, 13)
        val ySouth = ReportImageGenerator.latToWorldY(42.42, 13)
        assertTrue(ySouth > yNorth)
    }

    @Test
    fun pickMapZoomFitsCityAndHighwaySpans() {
        val tightZoom = ReportImageGenerator.pickMapZoom(42.461, 42.462, 59.615, 59.616, 960f, 390f)
        assertEquals(15, tightZoom)

        val cityZoom = ReportImageGenerator.pickMapZoom(42.42, 42.50, 59.56, 59.66, 960f, 390f)
        assertTrue(cityZoom in 11..14)

        val highwayZoom = ReportImageGenerator.pickMapZoom(41.20, 42.50, 59.50, 69.30, 960f, 390f)
        assertTrue(highwayZoom in 7..9)
    }
}
