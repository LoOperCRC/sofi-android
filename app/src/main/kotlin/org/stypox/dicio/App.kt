package org.stypox.dicio

import android.Manifest
import android.app.Application
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationManagerCompat
import dagger.hilt.android.HiltAndroidApp
import org.stypox.dicio.util.checkPermissions

// IMPORTANT NOTE: beware of this nasty bug related to allowBackup=true
// https://medium.com/p/924c91bafcac
@HiltAndroidApp
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        installSofiCrashGuard()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            checkPermissions(this, Manifest.permission.POST_NOTIFICATIONS)
        ) {
            initNotificationChannels()
        }
    }

    /**
     * Sofi: guarda el error en un archivo y evita que un fallo en un hilo de fondo
     * (reconocimiento de voz, voz Piper) cierre toda la app. Los fallos del hilo
     * principal siguen el camino normal.
     */
    private fun installSofiCrashGuard() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val f = java.io.File(getExternalFilesDir(null) ?: filesDir, "sofi-errores.txt")
                if (f.exists() && f.length() > 60_000) f.delete()
                f.appendText(
                    java.util.Date().toString() + " hilo=" + thread.name + "\n" +
                        android.util.Log.getStackTraceString(throwable) + "\n\n"
                )
            } catch (_: Throwable) {
            }
            val isMain = thread.name == "main" ||
                thread == android.os.Looper.getMainLooper().thread
            if (isMain) previous?.uncaughtException(thread, throwable)
            else android.util.Log.e("SofiCrashGuard", "Fallo en hilo ${thread.name}", throwable)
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
}
