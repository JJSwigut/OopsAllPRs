package com.jjswigut.oopsallprs.ui.ai

import com.jjswigut.oopsallprs.domain.model.*
import kotlinx.datetime.Instant
import kotlin.test.*

class AiWorkoutCodecTest {
    private val now = Instant.parse("2026-12-13T12:00:00Z")
    private fun item(id: String, mode: ExerciseLoggingMode) = ExerciseCatalogItem(
        id = FoundationId(id), canonicalName = id, displayName = id,
        muscleGroup = "Legs", equipment = "None", movementPattern = "Squat",
        exerciseType = "Strength", experienceLevel = "Beginner", bodyRegion = "Lower",
        isBodyweight = mode == ExerciseLoggingMode.BODYWEIGHT, loggingMode = mode,
        isUserCreated = false, createdAt = now, updatedAt = now, userNotes = "private note"
    )
    private val catalog = listOf(
        item("squat", ExerciseLoggingMode.WEIGHTED),
        item("pushup", ExerciseLoggingMode.BODYWEIGHT),
        item("plank", ExerciseLoggingMode.TIMED)
    )
    private val response = """{"version":1,"name":"Session","unit":"lb","exercises":[{"catalogId":"squat","sets":[{"reps":8,"weight":22.046226}]},{"catalogId":"pushup","sets":[{"reps":10}]},{"catalogId":"plank","sets":[{"seconds":30}]}]}"""

    @Test fun importsPlainAndFencedAsNewDraft() {
        val draft = AiWorkoutCodec.parse(response, catalog)
        assertNull(draft.routineId)
        assertEquals("Session", draft.name)
        assertEquals(10.0, draft.exercises[0].plannedSets.single().targetWeight!!.value, 0.001)
        assertEquals(10, draft.exercises[1].plannedSets.single().targetReps)
        assertEquals(30_000L, draft.exercises[2].plannedSets.single().targetDurationMs)
        assertEquals(draft.name, AiWorkoutCodec.parse("```json\n$response\n```", catalog).name)
    }

    @Test fun rejectsInvalidResponses() {
        val invalid = listOf(
            response.replace("\"version\":1", "\"version\":2"),
            response.replace("\"version\":1", "\"version\":1,\"version\":1"),
            response.replace("\"squat\"", "\"missing\""),
            response.replace("\"lb\"", "\"stone\""),
            response.replace("\"reps\":8", "\"reps\":0"),
            response.replace("\"weight\":22.046226", "\"weight\":-1"),
            response.replace("\"seconds\":30", "\"seconds\":30,\"reps\":1"),
            response.replace("\"name\":\"Session\"", "\"name\":\"\""),
            " ".repeat(AiWorkoutFiles.MAX_BYTES + 1),
            "```json\n$response\n``` trailing"
        )
        invalid.forEach { assertFailsWith<IllegalArgumentException> { AiWorkoutCodec.parse(it, catalog) } }
    }

    @Test fun exportIncludesCatalogWithoutPrivateNotes() {
        val prompt = AiWorkoutCodec.export(emptyList(), catalog, WeightUnit.KILOGRAMS, now)
        assertTrue(prompt.contains("\"catalog\""))
        assertTrue(prompt.contains("\"squat\""))
        assertFalse(prompt.contains("private note"))
        assertTrue(prompt.contains("\"version\":1"))
        val privateItem = catalog.first().copy(id = FoundationId("private"), displayName = "Private custom",
            isUserCreated = true, origin = ExerciseDefinitionOrigin.USER, seedKey = null)
        assertFalse(AiWorkoutCodec.export(emptyList(), catalog + privateItem, WeightUnit.KILOGRAMS, now).contains("Private custom"))
    }
}
