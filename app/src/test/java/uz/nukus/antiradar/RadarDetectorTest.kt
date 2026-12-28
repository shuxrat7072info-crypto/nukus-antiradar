package uz.nukus.antiradar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uz.nukus.antiradar.engine.AlertStage
import uz.nukus.antiradar.engine.GeoUtils
import uz.nukus.antiradar.engine.RadarDetector
import uz.nukus.antiradar.model.BeamDirection
import uz.nukus.antiradar.model.CameraType
import uz.nukus.antiradar.model.RadarCamera
import uz.nukus.antiradar.navigation.LatLon
import uz.nukus.antiradar.navigation.NavRoute
import uz.nukus.antiradar.navigation.NavStep
import uz.nukus.antiradar.navigation.RouteEngine

class RadarDetectorTest {

    @Test
    fun ignoresAlertsWhenStationaryOrBelowMinSpeed() {
        val detector = RadarDetector()
        val cam = RadarCamera("c1", 42.4628, 59.6166, speedLimit = 60, bearing = 0.0)
        val alert = detector.evaluate(
            lat = 42.4619,
            lon = 59.6166,
            speedKmh = 3,
            carBearing = 0f,
            hasBearing = true,
            cameras = listOf(cam),
            baseAlertDistanceMeters = 550,
            highwayModeAuto = true,
            toleranceKmh = 5
        )
        assertNull(alert)
    }

    @Test
    fun dropsPassedFrontCameraAndSelectsNextAhead() {
        val detector = RadarDetector()
        // User at 42.4619 heading North (bearing 0).
        // camPassed is 30m behind user (south: 42.46163).
        // camAhead is 120m ahead of user (north: 42.46298).
        val camPassed = RadarCamera("passed", 42.46163, 59.6166, speedLimit = 60, bearing = 0.0)
        val camAhead = RadarCamera("ahead", 42.46298, 59.6166, speedLimit = 60, bearing = 0.0)

        val alert = detector.evaluate(
            lat = 42.4619,
            lon = 59.6166,
            speedKmh = 68,
            carBearing = 0f,
            hasBearing = true,
            cameras = listOf(camPassed, camAhead),
            baseAlertDistanceMeters = 550,
            highwayModeAuto = true,
            toleranceKmh = 5
        )
        assertNotNull(alert)
        assertEquals("ahead", alert!!.camera.id)
        assertTrue(alert.isOverspeed)
        assertEquals(AlertStage.OVERSPEED, alert.stage)
    }

    @Test
    fun appliesTruckSpeedCapAndHazardNoOverspeedRule() {
        val detector = RadarDetector()
        val highwayCam = RadarCamera("h1", 42.4640, 59.6166, speedLimit = 100, bearing = 0.0)
        val truckAlert = detector.evaluate(
            lat = 42.4619,
            lon = 59.6166,
            speedKmh = 78,
            carBearing = 0f,
            hasBearing = true,
            cameras = listOf(highwayCam),
            baseAlertDistanceMeters = 550,
            highwayModeAuto = true,
            toleranceKmh = 5,
            truckMode = true
        )
        assertNotNull(truckAlert)
        assertEquals(70, truckAlert!!.effectiveSpeedLimit)
        assertTrue(truckAlert.isOverspeed)

        val bumpDetector = RadarDetector()
        val speedBump = RadarCamera(
            id = "b1",
            lat = 42.4626,
            lon = 59.6166,
            speedLimit = 30,
            bearing = 0.0,
            type = CameraType.SPEED_BUMP
        )
        val bumpAlert = bumpDetector.evaluate(
            lat = 42.4619,
            lon = 59.6166,
            speedKmh = 45,
            carBearing = 0f,
            hasBearing = true,
            cameras = listOf(speedBump),
            baseAlertDistanceMeters = 550,
            highwayModeAuto = true,
            toleranceKmh = 5
        )
        assertNotNull(bumpAlert)
        assertFalse(bumpAlert!!.isOverspeed)
    }

    @Test
    fun prefersRealCameraOverCloserDummy() {
        val detector = RadarDetector()
        val dummyNear = RadarCamera(
            "d1",
            42.4624,
            59.6166,
            speedLimit = 60,
            bearing = 0.0,
            type = CameraType.DUMMY_RADAR
        )
        val realFar = RadarCamera(
            "r1",
            42.4632,
            59.6166,
            speedLimit = 60,
            bearing = 0.0,
            type = CameraType.SPEED
        )
        val alert = detector.evaluate(
            lat = 42.4619,
            lon = 59.6166,
            speedKmh = 55,
            carBearing = 0f,
            hasBearing = true,
            cameras = listOf(dummyNear, realFar),
            baseAlertDistanceMeters = 550,
            highwayModeAuto = false,
            toleranceKmh = 5
        )
        assertNotNull(alert)
        assertEquals("r1", alert!!.camera.id)
    }

    @Test
    fun rearBeamTriggersPostPassAlert() {
        val detector = RadarDetector()
        val rearCam = RadarCamera(
            id = "rear1",
            lat = 42.4622,
            lon = 59.6166,
            speedLimit = 60,
            bearing = 180.0,
            beamDirection = BeamDirection.REAR
        )
        val t0 = 100_000L
        // Approaching within 55m
        val approachAlert = detector.evaluate(
            lat = 42.4619,
            lon = 59.6166,
            speedKmh = 58,
            carBearing = 0f,
            hasBearing = true,
            cameras = listOf(rearCam),
            baseAlertDistanceMeters = 550,
            highwayModeAuto = false,
            toleranceKmh = 5,
            nowMs = t0
        )
        assertNotNull(approachAlert)
        // Passed 50m north (driving north, camera now behind)
        val postPassAlert = detector.evaluate(
            lat = 42.46265,
            lon = 59.6166,
            speedKmh = 58,
            carBearing = 0f,
            hasBearing = true,
            cameras = listOf(rearCam),
            baseAlertDistanceMeters = 550,
            highwayModeAuto = false,
            toleranceKmh = 5,
            nowMs = t0 + 3000L
        )
        assertNotNull(postPassAlert)
        assertTrue(postPassAlert!!.isRearPostPass)
    }

    @Test
    fun detectsSpecificCityAndDistanceCorrectly() {
        assertEquals("Nukus", GeoUtils.detectRegionName(42.4619, 59.6166, "uz"))
        assertEquals("Nókis", GeoUtils.detectRegionName(42.4619, 59.6166, "kaa"))
        assertEquals("Ходжейли", GeoUtils.detectRegionName(42.3980, 59.4480, "ru"))
        assertEquals("Toshkent", GeoUtils.detectRegionName(41.3111, 69.2797, "uz"))
        assertEquals(90.0, GeoUtils.angleDifference(350.0, 80.0), 0.1)
    }

    @Test
    fun cameraModelAndHazardMetadataWorkCorrectly() {
        val cam = RadarCamera(
            id = "user_test_1",
            lat = 42.465123,
            lon = 59.614987,
            speedLimit = 90,
            bearing = 185.0,
            type = CameraType.fromString("RAILWAY_CROSS"),
            name = "Temir yo'l",
            source = "user",
            beamDirection = BeamDirection.fromString("REAR"),
            pairId = "p1"
        )
        assertEquals(CameraType.RAILWAY_CROSS, cam.type)
        assertEquals(BeamDirection.REAR, cam.beamDirection)
        assertTrue(cam.type.isHazardOnly)
        assertEquals(70, cam.effectiveSpeedLimit(truckMode = true))
        assertEquals(90, cam.effectiveSpeedLimit(truckMode = false))
        assertEquals(CameraType.RED_LIGHT, CameraType.fromString("TRAFFIC_CAM"))
    }

    @Test
    fun shortCityRangeAlertsAt300mAndAgainAt150m() {
        val detector = RadarDetector()
        val cam = RadarCamera("c1", 42.4700, 59.6166, 60, -1.0, CameraType.SPEED, "Test", "user")
        fun at(meters: Double, t: Long) = detector.evaluate(
            lat = 42.4700 - meters / 111195.0, lon = 59.6166, speedKmh = 50, carBearing = 0f,
            hasBearing = true, cameras = listOf(cam), baseAlertDistanceMeters = 300,
            highwayModeAuto = true, toleranceKmh = 5, nowMs = t
        )
        assertEquals(null, at(350.0, 100_000L))
        assertEquals(true, at(290.0, 104_000L)!!.shouldTriggerSound)
        assertEquals(false, at(200.0, 110_000L)!!.shouldTriggerSound)
        assertEquals(true, at(140.0, 115_000L)!!.shouldTriggerSound)
    }

    @Test
    fun slowingDownDoesNotRepeatTheSameCameraAlert() {
        val detector = RadarDetector()
        val cam = RadarCamera("c1", 42.4700, 59.6166, 70, -1.0, CameraType.SPEED, "Test", "user")
        // About 800 m before the camera; the range is 950 m at 75 km/h and 550 m at 65 km/h
        fun at(speed: Int, t: Long) = detector.evaluate(
            lat = 42.4628, lon = 59.6166, speedKmh = speed, carBearing = 0f, hasBearing = true,
            cameras = listOf(cam), baseAlertDistanceMeters = 550, highwayModeAuto = true,
            toleranceKmh = 20, nowMs = t
        )
        assertNotNull(at(75, 100_000L))
        for (i in 1..60) at(65, 100_000L + i * 1000L)
        assertEquals(false, at(75, 161_000L)!!.shouldTriggerSound)
        assertEquals(1, detector.totalAlertedCameras)
    }

    @Test
    fun distanceToSegmentIgnoresVertexSpacing() {
        // Middle of a ~1.1 km straight segment: on the road, though both ends are >500 m away
        assertEquals(0.0, GeoUtils.distanceToSegmentMeters(42.465, 59.6, 42.46, 59.6, 42.47, 59.6), 1.0)
        // Past the end of the segment the distance is measured to the end point
        assertEquals(111.2, GeoUtils.distanceToSegmentMeters(42.471, 59.6, 42.46, 59.6, 42.47, 59.6), 1.0)
    }

    @Test
    fun creepingPastCameraDoesNotAlertForCameraBehind() {
        val behind = RadarCamera("b", 42.4610, 59.6166, speedLimit = 60, bearing = -1.0)
        val alert = RadarDetector().evaluate(
            lat = 42.4619, lon = 59.6166, speedKmh = 6, carBearing = 0f, hasBearing = true,
            cameras = listOf(behind), baseAlertDistanceMeters = 300, highwayModeAuto = true, toleranceKmh = 5
        )
        assertNull(alert)
    }

    @Test
    fun oppositeCameraStaysSilentWhileDrivingPastIt() {
        val detector = RadarDetector()
        // About 8 m to the side of the car's path, controls southbound traffic
        val opposite = RadarCamera("opp", 42.4635, 59.6167, bearing = 180.0, source = "ucam")
        val own = opposite.copy(id = "own", bearing = 0.0)
        fun at(cam: RadarCamera, meters: Int) = detector.evaluate(
            lat = 42.4635 - meters / 111195.0, lon = 59.6166, speedKmh = 50, carBearing = 0f, hasBearing = true,
            cameras = listOf(cam), baseAlertDistanceMeters = 300, highwayModeAuto = true, toleranceKmh = 5
        )
        for (m in 300 downTo -60 step 5) assertNull("$m m", at(opposite, m))
        assertNotNull(at(own, 20))
        assertNotNull(at(own, 5))
    }

    @Test
    fun osmCameraWithOppositeDirectionTagStillAlerts() {
        fun alertFor(source: String) = RadarDetector().evaluate(
            lat = 42.4619, lon = 59.6166, speedKmh = 50, carBearing = 0f, hasBearing = true,
            cameras = listOf(RadarCamera("o", 42.4635, 59.6166, bearing = 180.0, source = source)),
            baseAlertDistanceMeters = 300, highwayModeAuto = true, toleranceKmh = 5
        )
        assertNotNull(alertFor("osm"))
        assertNull(alertFor("doppler_2026"))
    }

    /** North 1112 m, east 123 m, back south 1112 m: a narrow U where the end is beside the start. */
    private fun uShapedRoute(destLat: Double = 42.46, destLon: Double = 59.6015) = NavRoute(
        destinationName = "Test",
        destLat = destLat,
        destLon = destLon,
        points = listOf(LatLon(42.46, 59.6), LatLon(42.47, 59.6), LatLon(42.47, 59.6015), LatLon(42.46, 59.6015)),
        steps = listOf(
            NavStep("depart", "", "", 42.46, 59.6, 1112.0),
            NavStep("turn", "right", "", 42.47, 59.6, 123.0),
            NavStep("turn", "right", "", 42.47, 59.6015, 1112.0),
            NavStep("arrive", "", "", 42.46, 59.6015, 0.0)
        ),
        totalDistanceMeters = 2347.0,
        totalDurationSeconds = 240.0,
        camerasOnRouteCount = 0
    )

    @Test
    fun navigationDoesNotSkipTurnsWhenLaterRoadIsCloser() {
        val route = uShapedRoute()
        val start = RouteEngine.evaluateProgress(route, 0, 42.462, 59.6)
        assertEquals(1, start.currentStepIndex)
        assertEquals(890.0, start.distanceToManeuverMeters.toDouble(), 10.0)
        assertEquals(2125.0, start.remainingDistanceMeters.toDouble(), 15.0)
        assertFalse(start.needsReroute)

        val back = RouteEngine.evaluateProgress(route, 2, 42.465, 59.6015)
        assertEquals(3, back.currentStepIndex)
        assertEquals(556.0, back.remainingDistanceMeters.toDouble(), 10.0)

        assertTrue(RouteEngine.evaluateProgress(route, 1, 42.465, 59.59).needsReroute)
    }

    @Test
    fun navigationArrivesWhenRoadEndsBeforeDestination() {
        // The building is about 120 m away from the end of the road
        val route = uShapedRoute(destLat = 42.46, destLon = 59.603)
        assertFalse(RouteEngine.evaluateProgress(route, 3, 42.463, 59.6015).arrived)
        assertTrue(RouteEngine.evaluateProgress(route, 3, 42.4601, 59.6015).arrived)
    }

    @Test
    fun routeCameraCountSeesLongSegmentsAndDirection() {
        val road = listOf(LatLon(42.46, 59.6), LatLon(42.47, 59.6))
        fun cam(bearing: Double, lon: Double = 59.6) =
            RadarCamera("c$bearing$lon", 42.465, lon, bearing = bearing, source = "ucam")
        assertEquals(1, RouteEngine.countCamerasAlongRoute(road, listOf(cam(0.0))))
        assertEquals(1, RouteEngine.countCamerasAlongRoute(road, listOf(cam(-1.0))))
        assertEquals(0, RouteEngine.countCamerasAlongRoute(road, listOf(cam(180.0))))
        assertEquals(0, RouteEngine.countCamerasAlongRoute(road, listOf(cam(0.0, lon = 59.602))))
    }

    @Test
    fun roadSpeedFallbackMatchesUzbekistanLimits() {
        assertEquals(60, RouteEngine.inferHighwayFallbackLimit("primary"))
        assertEquals(60, RouteEngine.inferHighwayFallbackLimit("secondary"))
        assertEquals(60, RouteEngine.inferHighwayFallbackLimit("residential"))
        assertEquals(20, RouteEngine.inferHighwayFallbackLimit("living_street"))
        assertEquals(90, RouteEngine.inferHighwayFallbackLimit("trunk"))
        assertEquals(100, RouteEngine.inferHighwayFallbackLimit("motorway"))
    }
}
