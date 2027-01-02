package com.dev.bootkit.data.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.dev.bootkit.BuildConfig
import com.dev.bootkit.MainActivity
import com.dev.bootkit.R
import com.dev.bootkit.data.model.AppUpdateInfo
import com.dev.bootkit.data.model.NotifyMode
import com.dev.bootkit.data.model.UpdateChannel
import com.dev.bootkit.data.network.GitHubClient
import com.dev.bootkit.data.parser.ReleaseParser
import com.dev.bootkit.data.storage.BootkitStore
import java.util.concurrent.TimeUnit

object UpdateNotifier {
    const val CHANNEL_ID = "bootkit_app_updates"
    const val SETTINGS_TAB_INDEX = 3
    private const val NOTIFICATION_ID = 4201

    fun notificationKey(channel: UpdateChannel, info: AppUpdateInfo): String =
        "${channel.name}:${info.tagName.ifBlank { info.latestVersion }}:${info.apkName}"

    fun tagKey(channel: UpdateChannel, tag: String): String =
        "${channel.name}:${tag.trim()}"

    fun shouldNotifyUpdate(
        channel: UpdateChannel,
        info: AppUpdateInfo,
        lastNotifiedKey: String,
    ): Boolean {
        if (!info.isUpdateAvailable) return false
        if (notificationKey(channel, info) == lastNotifiedKey) return false
        val tag = info.tagName.ifBlank { info.latestVersion }
        return tag.isBlank() || tagKey(channel, tag) != lastNotifiedKey
    }

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "App updates",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Alerts when a newer Stable or CI build of Bootkit is available."
        }
        nm.createNotificationChannel(channel)
    }

    fun notifyUpdateAvailable(context: Context, channel: UpdateChannel, info: AppUpdateInfo) {
        if (!info.isUpdateAvailable || !WorkflowNotifier.hasNotificationPermission(context)) return
        ensureChannel(context)
        val kind = if (info.isPrerelease) "CI pre-release" else "Stable"
        val title = "Bootkit update: v${info.latestVersion} ($kind)"
        val sizeText = ReleaseParser.formatSizeCompact(info.apkSizeBytes)
        val body = "${info.apkName} ($sizeText) is ready to install (${channel.label} channel)."

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(WorkflowNotifier.EXTRA_OPEN_TAB, SETTINGS_TAB_INDEX)
        }
        val openAppPending = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_bootkit_mark)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(openAppPending)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)

        if (info.releaseUrl.startsWith("https://github.com/")) {
            val relIntent = Intent(Intent.ACTION_VIEW, Uri.parse(info.releaseUrl))
            val relPending = PendingIntent.getActivity(
                context,
                NOTIFICATION_ID + 1,
                relIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(0, "Open release", relPending)
        }

        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, builder.build())
        } catch (_: SecurityException) {
            // Ignored if POST_NOTIFICATIONS is revoked between check and notify.
        }
    }
}

class UpdateMonitorWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val store = BootkitStore(applicationContext)
        if (store.getUpdateNotifyMode() != NotifyMode.ALWAYS) {
            return Result.success()
        }
        val channel = store.getUpdateChannel()
        val info = runCatching {
            GitHubClient().checkAppUpdate(
                currentVersion = BuildConfig.VERSION_NAME,
                currentVersionCode = BuildConfig.VERSION_CODE,
                appRepo = BootkitStore.APP_UPDATE_REPO,
                channel = channel,
                token = store.getGitHubPat(),
            )
        }.getOrElse { err ->
            return if (WorkflowNotifier.isTransientWorkerError(err)) Result.retry() else Result.success()
        }

        val lastKey = store.getLastNotifiedUpdateKey()
        if (UpdateNotifier.shouldNotifyUpdate(channel, info, lastKey)) {
            UpdateNotifier.notifyUpdateAvailable(applicationContext, channel, info)
            store.setLastNotifiedUpdateKey(UpdateNotifier.notificationKey(channel, info))
        }
        return Result.success()
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "bootkit_app_update_monitor"

        fun syncSchedule(context: Context, mode: NotifyMode) {
            val wm = WorkManager.getInstance(context.applicationContext)
            if (mode == NotifyMode.ALWAYS) {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
                val req = PeriodicWorkRequestBuilder<UpdateMonitorWorker>(6L, TimeUnit.HOURS)
                    .setConstraints(constraints)
                    .build()
                wm.enqueueUniquePeriodicWork(
                    PERIODIC_WORK_NAME,
                    ExistingPeriodicWorkPolicy.UPDATE,
                    req,
                )
            } else {
                wm.cancelUniqueWork(PERIODIC_WORK_NAME)
            }
        }
    }
}
