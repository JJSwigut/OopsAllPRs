package com.jjswigut.oopsallprs.data.exercise

import com.jjswigut.oopsallprs.domain.model.ExerciseCatalogItem
import com.jjswigut.oopsallprs.domain.model.ExerciseLoggingMode
import com.jjswigut.oopsallprs.domain.model.ExerciseSeedImport
import com.jjswigut.oopsallprs.domain.model.ExerciseSeedRow
import com.jjswigut.oopsallprs.domain.model.FoundationResult
import com.jjswigut.oopsallprs.domain.model.LegacyLoggingConfigurations
import com.jjswigut.oopsallprs.domain.model.LoggingConfigurationId
import com.jjswigut.oopsallprs.domain.model.MeasureKind
import com.jjswigut.oopsallprs.domain.model.MeasureRequirement
import com.jjswigut.oopsallprs.domain.model.foundationSuccess
import com.jjswigut.oopsallprs.domain.model.newFoundationId
import com.jjswigut.oopsallprs.domain.model.toLegacyLoggingConfiguration
import com.jjswigut.oopsallprs.domain.repository.ExerciseRepository
import kotlinx.datetime.Clock

class ExerciseSeedIngestion(
    private val repository: ExerciseRepository,
    private val sourceName: String = "oopsallprs-baseline"
) {
    suspend fun ingest(
        csv: String,
        sourceVersion: String = contentHash(csv),
        onlyCanonicalNames: Set<String>? = null,
        loggingDefaultsOnly: Set<String> = emptySet()
    ): FoundationResult<ExerciseSeedImport> {
        val report = ExerciseCsvParser.parse(csv)
        val now = Clock.System.now()
        val items = report.acceptedRows.filter { onlyCanonicalNames == null || it.canonicalName in onlyCanonicalNames }.map { row ->
            ExerciseCatalogItem(
                id = newFoundationId("exercise"),
                canonicalName = row.canonicalName,
                displayName = row.exerciseName,
                muscleGroup = row.muscleGroup,
                equipment = row.equipment,
                movementPattern = row.movementPattern,
                exerciseType = row.exerciseType,
                experienceLevel = row.experienceLevel,
                bodyRegion = row.bodyRegion,
                isBodyweight = row.isBodyweight,
                loggingMode = row.loggingMode,
                isUserCreated = false,
                createdAt = now,
                updatedAt = now,
                sourceSeedVersion = sourceVersion,
                defaultLoggingConfiguration = if (row.usesOptionalBandLoad()) optionalBandLoad else row.loggingMode.toLegacyLoggingConfiguration()
            )
        }
        val import = ExerciseSeedImport(
            id = newFoundationId("seed"),
            sourceName = sourceName,
            sourceHash = sourceVersion,
            importedAt = now,
            rowCount = items.size,
            rejectedRowCount = report.rejectedRows.size,
            warnings = report.rejectedRows.map { "row ${it.rowNumber}: ${it.reason}" } +
                report.duplicateCanonicalNames.map { "duplicate canonical name: $it" }
        )
        return when (val saved = repository.saveSeedItems(items, import, loggingDefaultsOnly)) {
            is FoundationResult.Failure -> saved
            is FoundationResult.Success -> foundationSuccess(saved.value)
        }
    }
}

internal fun ExerciseSeedRow.usesOptionalBandLoad(): Boolean =
    equipment.equals("Resistance Band", ignoreCase = true) && loggingMode == ExerciseLoggingMode.WEIGHTED

private val optionalBandLoad = LegacyLoggingConfigurations.weighted.copy(
    id = LoggingConfigurationId("band_optional_resistance_v1"),
    measures = LegacyLoggingConfigurations.weighted.measures.map { measure ->
        if (measure.kind == MeasureKind.LOAD) measure.copy(requirement = MeasureRequirement.OPTIONAL) else measure
    }
)

fun contentHash(content: String): String =
    content.fold(0) { acc, char -> (acc * 31) + char.code }.toUInt().toString(16)
