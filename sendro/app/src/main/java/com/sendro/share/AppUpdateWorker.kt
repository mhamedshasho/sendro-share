package com.sendro.share

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

class AppUpdateWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return try {
            val update = AppUpdateChecker.fetchLatestRelease() ?: return Result.retry()
            if (!AppUpdateChecker.isNewerVersion(update.version, BuildConfig.VERSION_NAME)) {
                return Result.success()
            }

            val prefs = applicationContext.getSharedPreferences("sendro_updates", Context.MODE_PRIVATE)
            if (prefs.getString("last_notified_tag", null) == update.tag) return Result.success()

            createUpdateChannel()
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                return Result.success()
            }
            val manager = NotificationManagerCompat.from(applicationContext)
            if (!manager.areNotificationsEnabled()) return Result.success()

            val detailsIntent = PendingIntent.getActivity(
                applicationContext,
                NOTIFICATION_ID,
                Intent(Intent.ACTION_VIEW, Uri.parse(update.releaseUrl)),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_sendro)
                .setContentTitle("يتوفر تحديث جديد من SENDRO")
                .setContentText("الإصدار ${update.version} متاح الآن.")
                .setStyle(
                    NotificationCompat.BigTextStyle().bigText(
                        "الإصدار ${update.version} متاح الآن. افتح تفاصيل الإصدار. إذا ثبّت SENDRO من Aptoide، حدّثه من صفحة SENDRO في Aptoide للحفاظ على توافق توقيع المتجر."
                    )
                )
                .setContentIntent(detailsIntent)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()

            manager.notify(NOTIFICATION_ID, notification)
            prefs.edit().putString("last_notified_tag", update.tag).apply()
            Result.success()
        } catch (_: SecurityException) {
            Result.retry()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private fun createUpdateChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "تحديثات SENDRO",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "تنبيهات عند توفر إصدار جديد من SENDRO"
            }
            applicationContext.getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }

    companion object {
        const val WORK_NAME = "sendro_periodic_update_check"
        private const val CHANNEL_ID = "sendro_updates"
        private const val NOTIFICATION_ID = 4102
    }
}
