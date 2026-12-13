package org.stypox.dicio

import android.Manifest
import android.app.Application
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationManagerCompat
import dagger.hilt.android.HiltAndroidApp
import org.stypox.dicio.util.checkPermissions
import java.io.File

// IMPORTANT NOTE: beware of this nasty bug related to allowBackup=true
// https://medium.com/p/924c91bafcac
@HiltAndroidApp
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        installCrashRecorder()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            checkPermissions(this, Manifest.permission.POST_NOTIFICATIONS)
        ) {
            initNotificationChannels()
        }
    }

    /**
     * Keeps the last uncaught exception on disk. The app closed by itself right after answering
     * and there was no way to see why from the phone; now the home card shows this file, so the
     * next report comes with the actual error instead of a description of the symptom.
     */
    private fun installCrashRecorder() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                File(filesDir, CRASH_FILE).writeText(
                    "Hilo: ${thread.name}\n" + Log.getStackTraceString(throwable)
                )
            } catch (_: Throwable) {
                // si ni esto se puede escribir, que siga el camino normal
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    private fun initNotificationChannels() {
        NotificationManagerCompat.from(this).createNotificationChannelsCompat(
            listOf(
                NotificationChannelCompat.Builder(
                    getString(R.string.error_report_channel_id),
                    NotificationManagerCompat.IMPORTANCE_LOW
                )
                    .setName(getString(R.string.error_report_channel_name))
                    .setDescription(getString(R.string.error_report_channel_description))
                    .build()
            )
        )
    }

    companion object {
        const val CRASH_FILE = "ultimo_error.txt"
    }
}
