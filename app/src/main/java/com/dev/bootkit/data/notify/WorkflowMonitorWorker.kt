package com.dev.bootkit.data.notify

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.dev.bootkit.data.model.NotifyMode
import com.dev.bootkit.data.network.GitHubClient
import com.dev.bootkit.data.storage.BootkitStore
import java.util.concurrent.TimeUnit

class WorkflowMonitorWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val store = BootkitStore(applicationContext)
        if (store.getWorkflowNotifyMode() != NotifyMode.ALWAYS) {
            return Result.success()
        }
        val repo = store.getTargetRepo()
        val token = store.getGitHubPat()
        val runs = runCatching { GitHubClient().fetchRecentWorkflowRuns(repo, token) }
            .getOrElse { err ->
                return if (WorkflowNotifier.isTransientWorkerError(err)) Result.retry() else Result.success()
            }
        val transitioned = store.applyWorkflowTransitions(repo, runs, synchronous = true)
        if (transitioned.isNotEmpty()) {
            WorkflowNotifier.notifyFinishedRuns(applicationContext, repo, transitioned)
        }
        // Keep chaining 2-minute follow-ups while runs are active when push relay is not active.
        val hasActive = runs.any {
            it.status == "queued" || it.status == "in_progress" || it.status == "waiting"
        }
        if (hasActive && !PushManager.isPushActive(applicationContext)) {
            scheduleFollowUp(applicationContext)
        }
        return Result.success()
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "bootkit_workflow_monitor_periodic"
        private const val FOLLOWUP_WORK_NAME = "bootkit_workflow_monitor_followup"

        fun syncSchedule(context: Context, mode: NotifyMode) {
            val wm = WorkManager.getInstance(context.applicationContext)
            if (mode == NotifyMode.ALWAYS) {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
                val req = PeriodicWorkRequestBuilder<WorkflowMonitorWorker>(15L, TimeUnit.MINUTES)
                    .setConstraints(constraints)
                    .build()
                wm.enqueueUniquePeriodicWork(
                    PERIODIC_WORK_NAME,
                    ExistingPeriodicWorkPolicy.UPDATE,
                    req,
                )
            } else {
                wm.cancelUniqueWork(PERIODIC_WORK_NAME)
                wm.cancelUniqueWork(FOLLOWUP_WORK_NAME)
            }
        }

        fun scheduleFollowUp(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = OneTimeWorkRequestBuilder<WorkflowMonitorWorker>()
                .setInitialDelay(2L, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                FOLLOWUP_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                req,
            )
        }
    }
}
