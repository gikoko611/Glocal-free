package com.gikoko.glocal

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.gikoko.glocal.core.database.GlocalDatabase
import com.gikoko.glocal.core.download.ModelDownloadWorker

class GlocalApplication : Application() {
    val database by lazy { GlocalDatabase.create(this) }

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                ModelDownloadWorker.CHANNEL_ID,
                "GGUF model downloads",
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = "Progress for model files you explicitly download" }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }
}
