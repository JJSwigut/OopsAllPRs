package com.jjswigut.oopsallprs.ui.progress

import com.jjswigut.oopsallprs.domain.model.EvidenceConfidence
import com.jjswigut.oopsallprs.domain.model.EvidenceCoverage
import com.jjswigut.oopsallprs.domain.model.EvidenceReading
import com.jjswigut.oopsallprs.domain.model.FoundationId
import com.jjswigut.oopsallprs.domain.model.ExerciseEvidenceComparison
import com.jjswigut.oopsallprs.domain.model.ProgressComparisonWindow
import com.jjswigut.oopsallprs.domain.model.ProgressionSummary
import com.jjswigut.oopsallprs.domain.model.ProgressTrendState
import com.jjswigut.oopsallprs.testing.instant
import kotlin.test.Test
import kotlin.test.assertEquals

class ProgressSummaryLabelTest {
    private val building = ProgressionSummary(
        reading = EvidenceReading.CAPABILITY,
        state = ProgressTrendState.BUILDING_TREND,
        changePercent = null,
        confidence = EvidenceConfidence.LOW,
        coverage = EvidenceCoverage(6, 35, 2),
        comparisonWindow = null,
        evidence = emptyList(),
        explanation = "Configurations differ"
    )

    @Test
    fun sufficientButIncomparableHistoryDoesNotAskForMoreHistory() {
        assertEquals("Need comparable workouts", building.displayStateLabel())
    }

    @Test
    fun sparseHistoryAndEstablishedTrendsKeepTheirOwnLabels() {
        assertEquals("Building a trend", building.copy(coverage = EvidenceCoverage(3, 14, 1)).displayStateLabel())
        assertEquals("Holding steady", building.copy(state = ProgressTrendState.HOLDING_STEADY).displayStateLabel())
    }

    @Test
    fun overallBuildingReadingsCanShareOneExplanation() {
        assertEquals(true, building.isBuildingEvidence)
        assertEquals(false, building.copy(state = ProgressTrendState.HOLDING_STEADY).isBuildingEvidence)
    }

    @Test
    fun flatOverallReadingRetainsPositiveExerciseComparisonsForSummary() {
        val comparison = ExerciseEvidenceComparison(
            exerciseCatalogId = FoundationId("bench"),
            exerciseName = "Bench Press",
            changePercent = 4.25,
            comparisonWindow = ProgressComparisonWindow(
                earlierStart = instant(1_000), earlierEnd = instant(2_000),
                recentStart = instant(3_000), recentEnd = instant(4_000)
            )
        )
        val flat = building.copy(state = ProgressTrendState.HOLDING_STEADY, exerciseComparisons = listOf(comparison))

        assertEquals(listOf(ExerciseImprovementRow("Bench Press", 4.25, comparison.comparisonWindow)),
            listOf(flat).flatExerciseImprovements())
        assertEquals(emptyList(), listOf(flat.copy(exerciseComparisons = emptyList())).flatExerciseImprovements())
    }
}
