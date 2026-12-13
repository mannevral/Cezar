package com.devicebase

import com.devicebase.domain.model.Device
import com.devicebase.domain.model.Soc
import com.devicebase.domain.usecase.RatingKind
import com.devicebase.domain.usecase.Scoring
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScoringTest {
    @Test
    fun cameraRatingUsesPublishedCameraScore() {
        val device = Device(id = "camera", brand = "Test", name = "Camera Phone", benchmarks = mapOf("cameraScore" to "87"))
        assertEquals(87.0, Scoring(emptyMap()).rating(device, RatingKind.CAMERA)!!, 0.001)
    }

    @Test
    fun cameraMegapixelsDoNotInventCameraRating() {
        val device = Device(id = "camera", brand = "Test", name = "Camera Phone", mainCameraMp = 200, cameras = listOf("Main 200 MP"))
        assertNull(Scoring(emptyMap()).rating(device, RatingKind.CAMERA))
    }

    @Test
    fun editorSocClassIndexDoesNotBecomePhoneBenchmark() {
        val soc = Soc(name = "Snapdragon Test", vendor = "Qualcomm", classIndex = 100)
        val device = Device(id = "phone", brand = "Test", name = "Test Phone", soc = soc.name)
        assertNull(Scoring(mapOf(soc.name to soc)).rating(device, RatingKind.PERFORMANCE))
    }

    @Test
    fun chipsetLookupMatchesNamesWithVendorPrefixes() {
        val soc = Soc(name = "Snapdragon 8 Elite", vendor = "Qualcomm", classIndex = 0)
        val device = Device(id = "phone", brand = "Test", name = "Test Phone", soc = "Qualcomm Snapdragon 8 Elite")
        assertEquals(soc, Scoring(mapOf(soc.name to soc)).soc(device))
    }
    @Test
    fun performanceUsesPublishedNanoReviewScore() {
        val device = Device(id = "phone", brand = "Test", name = "Test Phone", benchmarks = mapOf("nanoReviewPerformance" to "96"))
        assertEquals(96.0, Scoring(emptyMap()).rating(device, RatingKind.PERFORMANCE)!!, 0.001)
    }
}
