package com.dev.bootkit.data.notify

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
import com.dev.bootkit.MainActivity
import com.dev.bootkit.R
import com.dev.bootkit.data.model.WorkflowRunSummary

object WorkflowNotifier {
    const val CHANNEL_ID = "bootkit_workflow_status"
    const val EXTRA_OPEN_TAB = "open_tab"
    const val ACTIONS_TAB_INDEX = 2

    fun stateKey(run: WorkflowRunSummary): String =
        "${run.status}:${run.conclusion.orEmpty()}"

    /**
     * Pure transition detector so notification deduplication can be unit-tested cleanly.
     * Empty previous map seeds baseline state without notifying old historical runs.
     */
    fun findTransitionedRuns(
        previous: Map<Long, String>,
        current: List<WorkflowRunSummary>,
    ): List<WorkflowRunSummary> {
        if (previous.isEmpty()) return emptyList()
        val maxPrevId = previous.keys.maxOrNull() ?: return emptyList()
        return current.filter { run ->
            if (run.status != "completed") return@filter false
            val prev = previous[run.id]
            when {
                prev != null -> !prev.startsWith("completed:")
                run.id > maxPrevId -> true
                else -> false
            }
        }
    }

    fun isTransientWorkerError(err: Throwable): Boolean {
        val msg = err.message.orEmpty()
        return !msg.contains("HTTP 401") && !msg.contains("HTTP 404")
    }

    fun mergeStates(
        previous: Map<Long, String>,
        current: List<WorkflowRunSummary>,
    ): Map<Long, String> {
        val next = LinkedHashMap<Long, String>(previous.size + current.size)
        next.putAll(previous)
        for (run in current) {
            next[run.id] = stateKey(run)
        }
        return next.entries.sortedByDescending { it.key }.take(40).associate { it.key to it.value }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Workflow updates",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Alerts when GitHub Actions workflow runs finish or fail."
        }
        nm.createNotificationChannel(channel)
    }

    fun notifyFinishedRuns(context: Context, repo: String, finished: List<WorkflowRunSummary>) {
        if (finished.isEmpty() || !hasNotificationPermission(context)) return
        ensureChannel(context)
        val manager = NotificationManagerCompat.from(context)
        for (run in finished) {
            val conclusion = run.conclusion?.ifBlank { "completed" } ?: "completed"
            val title = "${run.displayTitle.ifBlank { run.name }}: $conclusion"
            val body = "$repo #${run.runNumber} (${run.headBranch}, ${run.headSha.take(7)})"

            val reqCode = (run.id xor (run.id ushr 32)).toInt()
            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_TAB, ACTIONS_TAB_INDEX)
            }
            val openAppPending = PendingIntent.getActivity(
                context,
                reqCode,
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
                .setPriority(
                    if (conclusion == "failure" || conclusion == "timed_out") {
                        NotificationCompat.PRIORITY_HIGH
                    } else {
                        NotificationCompat.PRIORITY_DEFAULT
                    },
                )

            if (run.htmlUrl.startsWith("https://github.com/")) {
                val logsIntent = Intent(Intent.ACTION_VIEW, Uri.parse(run.htmlUrl))
                val logsPending = PendingIntent.getActivity(
                    context,
                    reqCode xor 0x5A5A5A5A,
                    logsIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                builder.addAction(0, "Open logs", logsPending)
            }

            try {
                manager.notify(reqCode and 0x7FFFFFFF, builder.build())
            } catch (_: SecurityException) {
                // Ignored if POST_NOTIFICATIONS is revoked between check and notify.
            }
        }
    }
}
