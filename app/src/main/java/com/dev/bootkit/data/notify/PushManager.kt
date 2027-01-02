package com.dev.bootkit.data.notify

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.dev.bootkit.BuildConfig
import com.dev.bootkit.MainActivity
import com.dev.bootkit.R
import com.dev.bootkit.data.model.NotifyMode
import com.dev.bootkit.data.model.PushServiceType
import com.dev.bootkit.data.model.PushStatusSnapshot
import com.dev.bootkit.data.model.UpdateChannel
import com.dev.bootkit.data.model.WorkflowRunSummary
import com.dev.bootkit.data.parser.ReleaseParser
import com.dev.bootkit.data.storage.BootkitStore
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.coroutines.resume

data class IncomingPushMessage(
    val type: String,
    val title: String,
    val body: String,
    val repo: String = "",
    val url: String = "",
    val runId: Long = 0L,
    val status: String = "",
    val conclusion: String = "",
    val tag: String = "",
)

object PushManager {
    private const val TEST_NOTIFICATION_ID = 4209
    private val syncMutex = Mutex()

    private val _statusChanged = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val statusChanged: SharedFlow<Unit> = _statusChanged.asSharedFlow()

    fun notifyStatusChanged() {
        _statusChanged.tryEmit(Unit)
    }

    fun isGmsAvailable(context: Context): Boolean = runCatching {
        GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS
    }.getOrDefault(false)

    fun isFirebaseConfigured(context: Context): Boolean = runCatching {
        FirebaseApp.getApps(context).isNotEmpty()
    }.getOrDefault(false)

    fun resolveEffectiveService(
        preferred: PushServiceType,
        gmsAvailable: Boolean,
        firebaseConfigured: Boolean,
    ): PushServiceType = when (preferred) {
        PushServiceType.AUTO, PushServiceType.GOOGLE_FCM ->
            if (gmsAvailable && firebaseConfigured) PushServiceType.GOOGLE_FCM else PushServiceType.IN_APP
        PushServiceType.IN_APP -> PushServiceType.IN_APP
    }

    fun inspectStatus(context: Context): PushStatusSnapshot {
        val store = BootkitStore(context)
        val preferred = store.getPushServiceType()
        val gms = isGmsAvailable(context)
        val fb = isFirebaseConfigured(context)
        val resolved = resolveEffectiveService(preferred, gms, fb)
        val subscribedTopics = store.getSubscribedFcmTopics().sorted()
        val active = resolved == PushServiceType.GOOGLE_FCM &&
            store.isFcmTopicsSynced() &&
            subscribedTopics.isNotEmpty()
        return PushStatusSnapshot(
            selectedType = preferred,
            resolvedType = resolved,
            gmsAvailable = gms,
            firebaseConfigured = fb,
            subscribedTopics = subscribedTopics,
            fcmActive = active,
            lastError = store.getLastPushError(),
        )
    }

    fun isPushActive(context: Context): Boolean = inspectStatus(context).fcmActive

    fun fcmRepoTopic(repo: String): String {
        val clean = repo.trim().lowercase()
        if (clean.isEmpty() || !clean.contains('/')) return ""
        return "bootkit_wf_${clean.replace(Regex("[^a-z0-9._-]+"), "_")}"
    }

    fun fcmAppTopics(channel: UpdateChannel): Set<String> = when (channel) {
        UpdateChannel.STABLE -> setOf("bootkit_app_stable")
        UpdateChannel.CI -> setOf("bootkit_app_stable", "bootkit_app_ci")
    }

    private suspend fun updateFcmTopicSubscription(topic: String, subscribe: Boolean): Boolean =
        suspendCancellableCoroutine { cont ->
            runCatching {
                val fm = FirebaseMessaging.getInstance()
                val task = if (subscribe) fm.subscribeToTopic(topic) else fm.unsubscribeFromTopic(topic)
                task.addOnCompleteListener { done ->
                    if (cont.isActive) cont.resume(done.isSuccessful)
                }
            }.onFailure {
                if (cont.isActive) cont.resume(false)
            }
        }

    private suspend fun clearFcmTopics(context: Context, store: BootkitStore) {
        val existing = store.getSubscribedFcmTopics()
        if (existing.isNotEmpty() && isGmsAvailable(context) && isFirebaseConfigured(context)) {
            existing.forEach { topic -> updateFcmTopicSubscription(topic, subscribe = false) }
        }
        store.setSubscribedFcmTopics(emptySet())
        store.setFcmTopicsSynced(false)
    }

    suspend fun syncRegistration(context: Context): Result<String> = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            val store = BootkitStore(context)
            val status = inspectStatus(context)
            if (status.resolvedType != PushServiceType.GOOGLE_FCM) {
                clearFcmTopics(context, store)
                store.setLastPushError("")
                notifyStatusChanged()
                return@withLock Result.success("Using In-App polling (no push server needed).")
            }

            val desired = buildSet {
                fcmRepoTopic(store.getTargetRepo()).takeIf(String::isNotBlank)?.let(::add)
                addAll(fcmAppTopics(store.getUpdateChannel()))
            }
            val failed = mutableListOf<String>()
            desired.forEach { topic ->
                if (!updateFcmTopicSubscription(topic, subscribe = true)) failed += topic
            }
            if (failed.isNotEmpty()) {
                store.setFcmTopicsSynced(false)
                val msg = "Could not subscribe to FCM topic(s): ${failed.joinToString(", ")}."
                store.setLastPushError(msg)
                notifyStatusChanged()
                return@withLock Result.failure(IOException(msg))
            }
            val stale = store.getSubscribedFcmTopics() - desired
            stale.forEach { topic -> updateFcmTopicSubscription(topic, subscribe = false) }
            store.setSubscribedFcmTopics(desired)
            store.setFcmTopicsSynced(true)
            store.setLastPushError("")
            notifyStatusChanged()
            Result.success("Subscribed to ${desired.size} Google FCM topic(s).")
        }
    }

    suspend fun sendTestPush(context: Context): Result<String> = withContext(Dispatchers.IO) {
        val store = BootkitStore(context)
        val status = inspectStatus(context)
        if (!status.fcmActive) {
            return@withContext Result.failure(IOException("Activate Google FCM topics first."))
        }
        dispatchIncomingPush(
            context,
            IncomingPushMessage(
                type = "test",
                title = "Bootkit Google FCM active",
                body = "Subscribed to ${status.subscribedTopics.size} topic(s) for ${store.getTargetRepo()}.",
            ),
        )
        Result.success("Posted test notification (FCM topics active).")
    }

    fun parsePushPayloadMap(data: Map<String, String>): IncomingPushMessage? {
        val type = data["type"].orEmpty().trim().lowercase()
        val title = data["title"].orEmpty().trim()
        val body = data["body"].orEmpty().trim()
        if (type.isEmpty() || (title.isEmpty() && body.isEmpty())) return null
        return IncomingPushMessage(
            type = type,
            title = title.ifBlank { "Bootkit" },
            body = body.ifBlank { title },
            repo = data["repo"].orEmpty().trim(),
            url = data["url"].orEmpty().trim(),
            runId = data["run_id"].orEmpty().toLongOrNull() ?: 0L,
            status = data["status"].orEmpty().trim(),
            conclusion = data["conclusion"].orEmpty().trim(),
            tag = data["tag"].orEmpty().trim(),
        )
    }

    fun handleIncomingPushMap(context: Context, data: Map<String, String>) {
        val msg = parsePushPayloadMap(data) ?: return
        dispatchIncomingPush(context, msg)
    }

    fun shouldDeliverPush(
        type: String,
        workflowNotifyMode: NotifyMode,
        updateNotifyMode: NotifyMode,
        currentVersion: String,
        tag: String,
    ): Boolean = when (type) {
        "workflow_run" -> workflowNotifyMode == NotifyMode.ALWAYS
        "app_update" -> updateNotifyMode == NotifyMode.ALWAYS &&
            (tag.isBlank() || ReleaseParser.compareSemver(currentVersion, tag) < 0)
        "test" -> true
        else -> false
    }

    private fun dispatchIncomingPush(context: Context, msg: IncomingPushMessage) {
        if (!WorkflowNotifier.hasNotificationPermission(context)) return
        val store = BootkitStore(context)
        if (!shouldDeliverPush(
                type = msg.type,
                workflowNotifyMode = store.getWorkflowNotifyMode(),
                updateNotifyMode = store.getUpdateNotifyMode(),
                currentVersion = BuildConfig.VERSION_NAME,
                tag = msg.tag,
            )
        ) {
            return
        }
        when (msg.type) {
            "workflow_run" -> {
                if (msg.runId > 0L && msg.repo.isNotBlank()) {
                    // Seed transition store so WorkManager does not post a duplicate alert later.
                    store.applyWorkflowTransitions(
                        msg.repo,
                        listOf(
                            WorkflowRunSummary(
                                id = msg.runId,
                                name = msg.title,
                                status = msg.status.ifBlank { "completed" },
                                conclusion = msg.conclusion.ifBlank { null },
                            ),
                        ),
                        synchronous = true,
                    )
                }
                WorkflowNotifier.ensureChannel(context)
                val notifId = if (msg.runId > 0L) ((msg.runId xor (msg.runId ushr 32)).toInt() and 0x7FFFFFFF) else 4210
                postPushNotification(
                    context = context,
                    channelId = WorkflowNotifier.CHANNEL_ID,
                    notificationId = notifId,
                    title = msg.title,
                    body = msg.body,
                    openTab = WorkflowNotifier.ACTIONS_TAB_INDEX,
                    actionLabel = "Open logs",
                    actionUrl = msg.url,
                    highPriority = msg.conclusion == "failure" || msg.conclusion == "timed_out",
                )
            }
            "app_update" -> {
                if (msg.tag.isNotBlank()) {
                    store.setLastNotifiedUpdateKey(UpdateNotifier.tagKey(store.getUpdateChannel(), msg.tag))
                }
                UpdateNotifier.ensureChannel(context)
                postPushNotification(
                    context = context,
                    channelId = UpdateNotifier.CHANNEL_ID,
                    notificationId = 4201,
                    title = msg.title,
                    body = msg.body,
                    openTab = UpdateNotifier.SETTINGS_TAB_INDEX,
                    actionLabel = "Open release",
                    actionUrl = msg.url,
                    highPriority = false,
                )
            }
            "test" -> {
                WorkflowNotifier.ensureChannel(context)
                postPushNotification(
                    context = context,
                    channelId = WorkflowNotifier.CHANNEL_ID,
                    notificationId = TEST_NOTIFICATION_ID,
                    title = msg.title,
                    body = msg.body,
                    openTab = UpdateNotifier.SETTINGS_TAB_INDEX,
                    actionLabel = "",
                    actionUrl = "",
                    highPriority = true,
                )
            }
        }
    }

    private fun postPushNotification(
        context: Context,
        channelId: String,
        notificationId: Int,
        title: String,
        body: String,
        openTab: Int,
        actionLabel: String,
        actionUrl: String,
        highPriority: Boolean,
    ) {
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(WorkflowNotifier.EXTRA_OPEN_TAB, openTab)
        }
        val openPending = PendingIntent.getActivity(
            context,
            notificationId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_bootkit_mark)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(openPending)
            .setPriority(if (highPriority) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)

        if (actionLabel.isNotBlank() && actionUrl.startsWith("https://github.com/")) {
            val linkIntent = Intent(Intent.ACTION_VIEW, Uri.parse(actionUrl))
            val linkPending = PendingIntent.getActivity(
                context,
                notificationId xor 0x3C3C3C3C,
                linkIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(0, actionLabel, linkPending)
        }

        try {
            NotificationManagerCompat.from(context).notify(notificationId, builder.build())
        } catch (_: SecurityException) {
            // Ignored if POST_NOTIFICATIONS was revoked between check and notify.
        }
    }
}
