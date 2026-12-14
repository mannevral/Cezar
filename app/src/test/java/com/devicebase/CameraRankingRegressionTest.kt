package com.devicebase

import com.devicebase.data.remote.parsePhoneArenaCameraRows
import com.devicebase.data.remote.applyPhoneArenaCameraScores
import com.devicebase.data.settings.CameraCriterion
import com.devicebase.data.settings.CameraCriteriaSettings
import com.devicebase.domain.usecase.Scoring
import com.devicebase.domain.usecase.RatingKind
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraRankingRegressionTest {

    @Test
    fun honor90DoesNotInheritScoresFromHonor90LiteOrPro() {
        val document = Jsoup.parse(
            """
            <table>
              <thead><tr><th>Model</th><th>Photo score</th><th>Video score</th><th>Zoom</th></tr></thead>
              <tbody>
                <tr><td>HONOR 90 Lite</td><td>151</td><td>149</td><td>150</td></tr>
                <tr><td>HONOR 90 Pro</td><td>158</td><td>157</td><td>159</td></tr>
                <tr><td>HONOR 90 5G</td><td>91</td><td>88</td><td>84</td></tr>
              </tbody>
            </table>
            """.trimIndent()
        )

        val scores = parsePhoneArenaCameraRows(document, "HONOR 90")
        assertEquals("91", scores?.get("phonearena.photoScore"))
        assertEquals("88", scores?.get("phonearena.videoScore"))
        assertEquals("84", scores?.get("phonearena.zoom"))
    }

    @Test
    fun ambiguousDuplicateModelRowsAreRejectedInsteadOfUsingLastRow() {
        val document = Jsoup.parse(
            """
            <table>
              <thead><tr><th>Model</th><th>Photo score</th><th>Video score</th></tr></thead>
              <tbody>
                <tr><td>HONOR 90</td><td>91</td><td>88</td></tr>
                <tr><td>HONOR 90 5G</td><td>151</td><td>149</td></tr>
              </tbody>
            </table>
            """.trimIndent()
        )

        assertNull(parsePhoneArenaCameraRows(document, "HONOR 90"))
    }

    @Test
    fun legacyFuzzyMatchedPhoneArenaScoresAreIgnoredUntilExactModelIsVerified() {
        val legacy = testDevice("honor-90").copy(
            brand = "HONOR",
            name = "90",
            benchmarks = mapOf(
                "phonearena.photoScore" to "159",
                "phonearena.videoScore" to "158"
            )
        )
        val legacyBreakdown = testScoring.cameraBreakdown(legacy)
        assertNull(legacyBreakdown.photo)
        assertNull(legacyBreakdown.video)

        val verified = legacy.copy(
            benchmarks = legacy.benchmarks + ("phonearena.model" to legacy.fullName)
        )
        val verifiedBreakdown = testScoring.cameraBreakdown(verified)
        assertEquals(99.375, verifiedBreakdown.photo!!, 0.001)
        assertEquals(98.75, verifiedBreakdown.video!!, 0.001)
    }

    @Test
    fun successfulRefreshRemovesPreviouslyMisMatchedPhoneArenaScoresWhenNoExactRowExists() {
        val stale = testDevice("honor-90").copy(
            benchmarks = mapOf(
                "phonearena.photoScore" to "159",
                "phonearena.videoScore" to "158",
                "dxomark.photoScore" to "110"
            ),
            fieldSources = mapOf(
                "phonearena.photoScore" to "phonearena-measured",
                "phonearena.videoScore" to "phonearena-measured",
                "dxomark.photoScore" to "dxomark-measured"
            ),
            sources = listOf("PhoneArena camera tests", "DXOMARK camera tests")
        )

        val cleaned = applyPhoneArenaCameraScores(stale, emptyMap())!!
        assertNull(cleaned.benchmarks["phonearena.photoScore"])
        assertNull(cleaned.benchmarks["phonearena.videoScore"])
        assertEquals("110", cleaned.benchmarks["dxomark.photoScore"])
        assertTrue(cleaned.sources.none { it == "PhoneArena camera tests" })
        assertEquals("dxomark-measured", cleaned.fieldSources["dxomark.photoScore"])
    }

    @Test
    fun cameraSliderWeightsChangeScoreWithoutOrderDependentState() {
        val baseDevice = testDevice("weighted-camera")
        val device = baseDevice.copy(
            benchmarks = mapOf(
                "phonearena.photoScore" to "160",
                "phonearena.videoScore" to "80",
                "phonearena.model" to baseDevice.fullName
            )
        )
        val photoPriority = CameraCriteriaSettings(
            photo = CameraCriterion(true, 90),
            video = CameraCriterion(true, 10),
            zoom = CameraCriterion(false, 15),
            night = CameraCriterion(false, 15),
            versatility = CameraCriterion(false, 10)
        )
        val videoPriority = CameraCriteriaSettings(
            photo = CameraCriterion(true, 10),
            video = CameraCriterion(true, 90),
            zoom = CameraCriterion(false, 15),
            night = CameraCriterion(false, 15),
            versatility = CameraCriterion(false, 10)
        )

        val photoFirst = Scoring(emptyMap(), photoPriority).score(device, com.devicebase.domain.usecase.Category.CAMERA)
        val videoFirst = Scoring(emptyMap(), videoPriority).score(device, com.devicebase.domain.usecase.Category.CAMERA)

        assertEquals(95.0, photoFirst!!, 0.001)
        assertEquals(55.0, videoFirst!!, 0.001)
    }

    @Test
    fun oneLabDimensionIsShownButNotPublishedAsOverallCameraRanking() {
        val device = testDevice("honor-90").copy(
            brand = "HONOR",
            name = "90",
            benchmarks = mapOf(
                "phonearena.photoScore" to "159",
                "phonearena.model" to "HONOR 90"
            )
        )

        val breakdown = testScoring.cameraBreakdown(device)
        assertEquals(99.375, breakdown.photo!!, 0.001)
        assertNull(breakdown.total)
        assertTrue(breakdown.evidence.contains("недостаточно независимых тестов"))
        assertNull(testScoring.rating(device, RatingKind.CAMERA))
    }
}
