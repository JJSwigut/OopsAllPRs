package com.jjswigut.oopsallprs.ui.profile

import com.jjswigut.oopsallprs.data.backup.ActiveWorkoutDto
import com.jjswigut.oopsallprs.data.backup.BackupPackageCodec
import com.jjswigut.oopsallprs.data.backup.BackupSyncCoordinator
import com.jjswigut.oopsallprs.data.backup.FakeBackupRepository
import com.jjswigut.oopsallprs.data.backup.FakeDocumentAdapter
import com.jjswigut.oopsallprs.data.backup.FakeSyncRepository
import com.jjswigut.oopsallprs.data.backup.packageWithRevision
import com.jjswigut.oopsallprs.data.repository.InMemoryFoundationStore
import com.jjswigut.oopsallprs.domain.model.BackupLinkedFile
import com.jjswigut.oopsallprs.domain.model.FULL_ACCESS_FREE_COMPLETED_WORKOUT_LIMIT
import com.jjswigut.oopsallprs.domain.model.FoundationResult
import com.jjswigut.oopsallprs.domain.model.foundationFailure
import com.jjswigut.oopsallprs.domain.usecase.FullAccessUseCases
import com.jjswigut.oopsallprs.domain.validation.FoundationError
import com.jjswigut.oopsallprs.platform.BackupDocumentAdapter
import com.jjswigut.oopsallprs.testing.successValue
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ProfileBackupRestoreStateTest {
    @Test
    fun exhaustedTrialCanSaveAndRestoreAStandaloneFileAfterConfirmation() = runTest {
        val local = packageWithRevision("local-1")
        val remote = packageWithRevision("remote-2")
        val codec = BackupPackageCodec()
        val documents = FakeDocumentAdapter(codec.encode(remote).successValue())
        val repository = FakeBackupRepository(local)
        val sync = FakeSyncRepository()
        val store = InMemoryFoundationStore()
        store.updateFullAccess { it.copy(completedFreeWorkouts = FULL_ACCESS_FREE_COMPLETED_WORKOUT_LIMIT) }
            .successValue()
        val holder = ProfileStateHolder(
            backupSync = BackupSyncCoordinator(repository, sync, documents),
            fullAccess = FullAccessUseCases(store)
        )

        holder.saveBackupFile().successValue()
        assertEquals("Backup file saved", holder.state.value.backupFileMessage)
        assertEquals(local, codec.decode(documents.content).successValue())
        assertNull(sync.loadSyncState().linkedFile)

        documents.content = codec.encode(remote).successValue()
        holder.prepareRestoreFromFile().successValue()
        assertNotNull(holder.state.value.manualRestorePlan)
        assertEquals(0, repository.restoreCount)
        assertEquals(1, documents.createCount, "Selecting a file does not create a safety copy")
        holder.cancelManualRestore()
        assertIs<FoundationResult.Failure>(holder.confirmManualRestore())
        assertEquals(0, repository.restoreCount)

        holder.prepareRestoreFromFile().successValue()
        holder.confirmManualRestore().successValue()

        assertEquals(remote, repository.createPackage().successValue())
        assertEquals(local, codec.decode(documents.content).successValue(), "Safety copy contains previous local data")
        assertEquals(2, documents.createCount)
        assertEquals(0, documents.writeCount)
        assertNull(sync.loadSyncState().linkedFile)
        assertNull(holder.state.value.manualRestorePlan)
        assertFalse(holder.state.value.isUnlockDialogVisible)
    }

    @Test
    fun canceledSafetyCopyPreventsReplacingLocalData() = runTest {
        val local = packageWithRevision("local-1")
        val remote = packageWithRevision("remote-2")
        val delegate = FakeDocumentAdapter(BackupPackageCodec().encode(remote).successValue())
        val documents = object : BackupDocumentAdapter by delegate {
            override suspend fun createBackupDocument(
                suggestedName: String,
                content: String
            ): FoundationResult<BackupLinkedFile> =
                foundationFailure(FoundationError.Platform("Backup file creation canceled"))
        }
        val repository = FakeBackupRepository(local)
        val holder = ProfileStateHolder(
            backupSync = BackupSyncCoordinator(repository, FakeSyncRepository(), documents)
        )

        holder.prepareRestoreFromFile().successValue()

        assertIs<FoundationResult.Failure>(holder.confirmManualRestore())
        assertEquals(0, repository.restoreCount)
        assertEquals(local, repository.createPackage().successValue())
        assertFalse(holder.state.value.isBackupBusy)
        assertNull(holder.state.value.lastRestoreMessage)
    }

    @Test
    fun restoreFromFileExportsSafetyBackupAndReportsActiveWorkoutReplacement() = runTest {
        val empty = packageWithRevision("local-1")
        val pkg = empty.copy(
            activeWorkout = ActiveWorkoutDto(
                id = "restored-active",
                startedAt = 1_000,
                routineId = null,
                routineSnapshotName = null,
                exercises = emptyList(),
                createdAt = 1_000,
                updatedAt = 1_000,
                status = "ACTIVE"
            ),
            summary = empty.summary.copy(hasActiveWorkout = true)
        )
        val documents = FakeDocumentAdapter(BackupPackageCodec().encode(pkg).successValue())
        val holder = ProfileStateHolder(
            backupSync = BackupSyncCoordinator(
                backupRepository = FakeBackupRepository(pkg, restoredActiveWorkoutReplaced = true),
                syncRepository = FakeSyncRepository(),
                documents = documents
            )
        )

        holder.prepareRestoreFromFile().successValue()
        holder.confirmManualRestore().successValue()

        assertEquals(1, documents.createCount)
        assertEquals("Active workout was replaced by the backup.", holder.state.value.restoreWarning)
        assertEquals("Safety backup created before restore.", holder.state.value.safetyBackupMessage)
        assertNotNull(holder.state.value.lastRestoreMessage)
    }
}
