package com.jjswigut.oopsallprs

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.jjswigut.oopsallprs.android.BuildConfig
import com.jjswigut.oopsallprs.platform.FileExportHandoff
import com.jjswigut.oopsallprs.platform.RoutineExchangeHandoff
import com.jjswigut.oopsallprs.platform.BackupDocumentHandoff
import com.jjswigut.oopsallprs.platform.FullAccessBillingHandoff
import com.jjswigut.oopsallprs.platform.PlatformDatabaseDriverFactory
import com.jjswigut.oopsallprs.platform.RestNotificationScheduler
import com.jjswigut.oopsallprs.platform.ACTION_OPEN_ACTIVE_WORKOUT
import com.jjswigut.oopsallprs.ui.navigation.ActiveWorkoutOpenRequest

class MainActivity : ComponentActivity() {
    private val activeWorkoutOpenRequest = ActiveWorkoutOpenRequest()
    private lateinit var fullAccessBillingHandoff: FullAccessBillingHandoff

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleActiveWorkoutIntent(intent)
        val databaseDriverFactory = PlatformDatabaseDriverFactory(this)
        val fileExportHandoff = FileExportHandoff(this)
        val routineExchangeHandoff = RoutineExchangeHandoff(this)
        val backupDocumentHandoff = BackupDocumentHandoff(this)
        fullAccessBillingHandoff = FullAccessBillingHandoff(this)
        val restNotificationScheduler = RestNotificationScheduler(this)
        val localRoutineRelayToken = if (BuildConfig.DEBUG) {
            intent.getStringExtra("local_routine_relay_token")?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{32,128}")) }
                ?: "1".takeIf { intent.getBooleanExtra("local_routine_relay", false) }
        } else null

        setContent {
            App(
                databaseDriverFactory = databaseDriverFactory,
                fileExportHandoff = fileExportHandoff,
                backupDocumentHandoff = backupDocumentHandoff,
                fullAccessBilling = fullAccessBillingHandoff,
                restAlertScheduler = restNotificationScheduler,
                activeWorkoutOpenRequest = activeWorkoutOpenRequest,
                developerToolsEnabled = BuildConfig.DEBUG,
                routineExchangeHandoff = routineExchangeHandoff,
                localRoutineRelayToken = localRoutineRelayToken
            )
        }
    }

    override fun onResume() {
        super.onResume()
        fullAccessBillingHandoff.onResume()
    }

    override fun onDestroy() {
        try {
            fullAccessBillingHandoff.dispose()
        } finally {
            super.onDestroy()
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
