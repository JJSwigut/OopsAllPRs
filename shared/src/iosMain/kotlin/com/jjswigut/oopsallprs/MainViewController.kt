package com.jjswigut.oopsallprs

import androidx.compose.ui.window.ComposeUIViewController
import com.jjswigut.oopsallprs.platform.FileExportHandoff
import com.jjswigut.oopsallprs.platform.BackupDocumentHandoff
import com.jjswigut.oopsallprs.platform.FullAccessBillingAdapter
import com.jjswigut.oopsallprs.platform.FullAccessBillingHandoff
import com.jjswigut.oopsallprs.platform.IosAiWorkoutFiles
import com.jjswigut.oopsallprs.platform.IosWorkoutVoiceInput
import com.jjswigut.oopsallprs.platform.IosWorkoutVoicePlatform
import com.jjswigut.oopsallprs.platform.PlatformDatabaseDriverFactory
import com.jjswigut.oopsallprs.platform.RestAlertScheduler
import com.jjswigut.oopsallprs.platform.RestNotificationScheduler
import com.jjswigut.oopsallprs.ui.navigation.ActiveWorkoutOpenRequest
import platform.UIKit.UIViewController

class IosAppViewControllerFactory {
    fun create(
        context: Any? = null,
        developerToolsEnabled: Boolean = false,
        fullAccessBilling: FullAccessBillingAdapter? = null,
        restAlertScheduler: RestAlertScheduler? = null,
        activeWorkoutOpenRequest: ActiveWorkoutOpenRequest? = null,
        workoutVoicePlatform: IosWorkoutVoicePlatform? = null
    ): UIViewController = ComposeUIViewController {
        App(
            databaseDriverFactory = PlatformDatabaseDriverFactory(),
            fileExportHandoff = FileExportHandoff(context),
            backupDocumentHandoff = BackupDocumentHandoff(context),
            fullAccessBilling = fullAccessBilling ?: FullAccessBillingHandoff(context),
            restAlertScheduler = restAlertScheduler ?: RestNotificationScheduler(),
            activeWorkoutOpenRequest = activeWorkoutOpenRequest,
            developerToolsEnabled = developerToolsEnabled,
            workoutVoiceInput = workoutVoicePlatform?.let(::IosWorkoutVoiceInput),
            aiWorkoutFiles = IosAiWorkoutFiles(context as? UIViewController),
        )
    }
}
