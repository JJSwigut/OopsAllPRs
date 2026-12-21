package com.jjswigut.oopsallprs

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.jjswigut.oopsallprs.android.BuildConfig
import com.jjswigut.oopsallprs.voice.AndroidWorkoutVoiceInput
import com.jjswigut.oopsallprs.platform.FileExportHandoff
import com.jjswigut.oopsallprs.platform.BackupDocumentHandoff
import com.jjswigut.oopsallprs.platform.FullAccessBillingHandoff
import com.jjswigut.oopsallprs.platform.PlatformDatabaseDriverFactory
import com.jjswigut.oopsallprs.platform.RestNotificationScheduler
import com.jjswigut.oopsallprs.platform.ACTION_OPEN_ACTIVE_WORKOUT
import com.jjswigut.oopsallprs.ui.navigation.ActiveWorkoutOpenRequest

class MainActivity : ComponentActivity() {
    private val activeWorkoutOpenRequest = ActiveWorkoutOpenRequest()
    private lateinit var fullAccessBillingHandoff: FullAccessBillingHandoff
    private lateinit var workoutVoiceInput: AndroidWorkoutVoiceInput

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleActiveWorkoutIntent(intent)
        val databaseDriverFactory = PlatformDatabaseDriverFactory(this)
        val fileExportHandoff = FileExportHandoff(this)
        val backupDocumentHandoff = BackupDocumentHandoff(this)
        fullAccessBillingHandoff = FullAccessBillingHandoff(this)
        workoutVoiceInput = AndroidWorkoutVoiceInput(this)
        val restNotificationScheduler = RestNotificationScheduler(this)
        val aiWorkoutFiles = AndroidAiWorkoutFiles(this)

        setContent {
            App(
                databaseDriverFactory = databaseDriverFactory,
                fileExportHandoff = fileExportHandoff,
                backupDocumentHandoff = backupDocumentHandoff,
                fullAccessBilling = fullAccessBillingHandoff,
                restAlertScheduler = restNotificationScheduler,
                activeWorkoutOpenRequest = activeWorkoutOpenRequest,
                developerToolsEnabled = BuildConfig.DEBUG,
                workoutVoiceInput = workoutVoiceInput,
                aiWorkoutFiles = aiWorkoutFiles
            )
        }
    }

    override fun onResume() {
        super.onResume()
        fullAccessBillingHandoff.onResume()
    }

    override fun onDestroy() {
        try {
            workoutVoiceInput.close()
        } finally {
            try {
                fullAccessBillingHandoff.dispose()
            } finally {
                super.onDestroy()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleActiveWorkoutIntent(intent)
    }

    private fun handleActiveWorkoutIntent(intent: Intent?) {
        if (intent?.action == ACTION_OPEN_ACTIVE_WORKOUT) {
            activeWorkoutOpenRequest.request()
        }
    }
}
