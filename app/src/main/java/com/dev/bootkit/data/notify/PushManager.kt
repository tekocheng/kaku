package com.dev.bootkit.data.notify

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.dev.bootkit.BuildConfig
import com.dev.bootkit.MainActivity
import com.dev.bootkit.R
import com.dev.bootkit.data.model.NotifyMode
import com.dev.bootkit.data.model.PushServiceType
import com.dev.bootkit.data.model.PushStatusSnapshot
import com.dev.bootkit.data.model.WorkflowRunSummary
import com.dev.bootkit.data.network.BootkitHttp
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
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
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
    const val ACTION_UP_REGISTER = "org.unifiedpush.android.distributor.REGISTER"
    const val ACTION_UP_UNREGISTER = "org.unifiedpush.android.distributor.UNREGISTER"
    const val ACTION_UP_NEW_ENDPOINT = "org.unifiedpush.android.connector.NEW_ENDPOINT"
    const val ACTION_UP_UNREGISTERED = "org.unifiedpush.android.connector.UNREGISTERED"
    const val ACTION_UP_REGISTRATION_FAILED = "org.unifiedpush.android.connector.REGISTRATION_FAILED"
    const val ACTION_UP_MESSAGE = "org.unifiedpush.android.connector.MESSAGE"

    private const val HEADER_PUSH_SECRET = "X-Bootkit-Push-Secret"
    private const val MAX_RELAY_RESPONSE_BYTES = 64L * 1024L
    private const val TEST_NOTIFICATION_ID = 4209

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

    @Suppress("DEPRECATION")
    fun discoverUnifiedPushDistributors(context: Context): List<String> = runCatching {
        val intent = Intent(ACTION_UP_REGISTER)
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.queryBroadcastReceivers(
                intent,
                PackageManager.ResolveInfoFlags.of(0L),
            )
        } else {
            context.packageManager.queryBroadcastReceivers(intent, 0)
        }
        resolved.mapNotNull { it.activityInfo?.packageName?.takeIf(String::isNotBlank) }
            .distinct()
            .sorted()
    }.getOrDefault(emptyList())

    fun resolveEffectiveService(
        preferred: PushServiceType,
        gmsAvailable: Boolean,
        firebaseConfigured: Boolean,
        distributors: List<String>,
    ): PushServiceType = when (preferred) {
        PushServiceType.AUTO -> when {
            gmsAvailable && firebaseConfigured -> PushServiceType.GOOGLE_FCM
            distributors.isNotEmpty() -> PushServiceType.UNIFIED_PUSH
            else -> PushServiceType.IN_APP
        }
        PushServiceType.GOOGLE_FCM ->
            if (gmsAvailable && firebaseConfigured) PushServiceType.GOOGLE_FCM else PushServiceType.IN_APP
        PushServiceType.UNIFIED_PUSH ->
            if (distributors.isNotEmpty()) PushServiceType.UNIFIED_PUSH else PushServiceType.IN_APP
        PushServiceType.IN_APP -> PushServiceType.IN_APP
    }

    fun inspectStatus(context: Context): PushStatusSnapshot {
        val store = BootkitStore(context)
        val preferred = store.getPushServiceType()
        val gms = isGmsAvailable(context)
        val fb = isFirebaseConfigured(context)
        val distributors = discoverUnifiedPushDistributors(context)
        val resolved = resolveEffectiveService(preferred, gms, fb, distributors)
        val savedDist = store.getUnifiedPushDistributor().takeIf { it in distributors }
            ?: distributors.firstOrNull().orEmpty()
        val tokenOrEndpoint = when (resolved) {
            PushServiceType.GOOGLE_FCM -> store.getFcmToken()
            PushServiceType.UNIFIED_PUSH -> store.getUnifiedPushEndpoint()
            else -> ""
        }
        return PushStatusSnapshot(
            selectedType = preferred,
            resolvedType = resolved,
            gmsAvailable = gms,
            firebaseConfigured = fb,
            unifiedPushDistributors = distributors,
            selectedUnifiedPushDistributor = savedDist,
            relayUrl = store.getPushRelayUrl(),
            hasRelaySecret = store.getPushRelaySecret().isNotBlank(),
            registeredTokenPreview = maskEndpointOrToken(tokenOrEndpoint),
            relayRegistered = store.isPushRelayRegistered() && resolved != PushServiceType.IN_APP && tokenOrEndpoint.isNotBlank(),
            lastError = store.getLastPushError(),
        )
    }

    fun isPushActive(context: Context): Boolean = inspectStatus(context).relayRegistered

    fun maskEndpointOrToken(raw: String): String {
        val clean = raw.trim()
        if (clean.isEmpty()) return ""
        if (clean.startsWith("https://")) {
            val host = runCatching { java.net.URI(clean).host.orEmpty() }.getOrDefault("")
            return if (host.isNotBlank()) "https://$host/...${clean.takeLast(6)}" else "...${clean.takeLast(8)}"
        }
        return if (clean.length <= 14) clean else "${clean.take(6)}...${clean.takeLast(6)}"
    }

    fun requestUnifiedPushRegister(context: Context, distributorPackage: String) {
        val store = BootkitStore(context)
        val deviceId = store.getOrCreatePushDeviceId()
        store.setUnifiedPushDistributor(distributorPackage)
        val pi = PendingIntent.getBroadcast(
            context.applicationContext,
            0,
            Intent(context.applicationContext, UnifiedPushReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val intent = Intent(ACTION_UP_REGISTER).apply {
            setPackage(distributorPackage)
            putExtra("token", deviceId)
            putExtra("application", context.packageName)
            putExtra("pi", pi)
        }
        context.sendBroadcast(intent)
    }

    fun requestUnifiedPushUnregister(context: Context, distributorPackage: String) {
        if (distributorPackage.isBlank()) return
        val store = BootkitStore(context)
        val deviceId = store.getOrCreatePushDeviceId()
        val intent = Intent(ACTION_UP_UNREGISTER).apply {
            setPackage(distributorPackage)
            putExtra("token", deviceId)
        }
        context.sendBroadcast(intent)
    }

    suspend fun fetchFcmToken(context: Context): String? {
        if (!isGmsAvailable(context) || !isFirebaseConfigured(context)) return null
        return suspendCancellableCoroutine { cont ->
            runCatching {
                FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
                    if (!cont.isActive) return@addOnCompleteListener
                    if (task.isSuccessful) cont.resume(task.result) else cont.resume(null)
                }
            }.onFailure {
                if (cont.isActive) cont.resume(null)
            }
        }
    }

    suspend fun syncRegistration(context: Context): Result<String> = withContext(Dispatchers.IO) {
        val store = BootkitStore(context)
        val status = inspectStatus(context)
        if (status.resolvedType == PushServiceType.IN_APP) {
            unregisterFromRelay(store)
            store.setPushRelayRegistered(false)
            store.setLastPushError("")
            return@withContext Result.success("Using In-App polling (no push relay needed).")
        }

        val relayUrl = store.getPushRelayUrl()
        val relaySecret = store.getPushRelaySecret()
        if (relayUrl.isBlank() || relaySecret.isBlank()) {
            store.setPushRelayRegistered(false)
            val msg = "Set Push Relay URL and Secret to activate ${status.resolvedType.label}."
            store.setLastPushError(msg)
            return@withContext Result.failure(IOException(msg))
        }

        val (provider, tokenOrEndpoint) = when (status.resolvedType) {
            PushServiceType.GOOGLE_FCM -> {
                val tok = fetchFcmToken(context)?.takeIf(String::isNotBlank) ?: store.getFcmToken()
                if (tok.isBlank()) {
                    val msg = "Could not obtain FCM token from Play Services."
                    store.setLastPushError(msg)
                    return@withContext Result.failure(IOException(msg))
                }
                store.setFcmToken(tok)
                "fcm" to tok
            }
            PushServiceType.UNIFIED_PUSH -> {
                val ep = store.getUnifiedPushEndpoint()
                if (ep.isBlank()) {
                    val dist = status.selectedUnifiedPushDistributor
                    if (dist.isNotBlank()) requestUnifiedPushRegister(context, dist)
                    store.setLastPushError("")
                    notifyStatusChanged()
                    return@withContext Result.success(
                        "Requested UnifiedPush endpoint from ${dist.ifBlank { "distributor" }}.",
                    )
                }
                "unifiedpush" to ep
            }
            else -> return@withContext Result.success("Using In-App polling.")
        }

        runCatching {
            val payload = buildJsonObject {
                put("device_id", store.getOrCreatePushDeviceId())
                put("provider", provider)
                put("token", tokenOrEndpoint)
                put("repo", store.getTargetRepo())
                put("app_channel", store.getUpdateChannel().name)
            }.toString()
            BootkitHttp.execute(
                url = "$relayUrl/api/push/register",
                method = "POST",
                headers = mapOf(HEADER_PUSH_SECRET to relaySecret),
                jsonBody = payload,
                connectTimeoutMs = 15_000,
                readTimeoutMs = 30_000,
            ).use { resp ->
                val text = BootkitHttp.readBoundedString(resp, MAX_RELAY_RESPONSE_BYTES, "Push relay response")
                if (!resp.isSuccessful) {
                    throw IOException(extractRelayError(resp.code, text))
                }
            }
            store.setPushRelayRegistered(true)
            store.setLastPushError("")
            notifyStatusChanged()
            "Registered ${status.resolvedType.label} with push relay."
        }.onFailure { err ->
            store.setPushRelayRegistered(false)
            store.setLastPushError(err.message ?: "Push relay registration failed.")
            notifyStatusChanged()
        }
    }

    suspend fun unregisterAndClearRelaySecret(context: Context) = withContext(Dispatchers.IO) {
        val store = BootkitStore(context)
        unregisterFromRelay(store)
        store.setPushRelaySecret("")
        store.setPushRelayRegistered(false)
        store.setLastPushError("")
        notifyStatusChanged()
    }

    suspend fun sendTestPush(context: Context): Result<String> = withContext(Dispatchers.IO) {
        val store = BootkitStore(context)
        val relayUrl = store.getPushRelayUrl()
        val relaySecret = store.getPushRelaySecret()
        if (relayUrl.isBlank() || relaySecret.isBlank()) {
            return@withContext Result.failure(IOException("Configure Push Relay URL and Secret first."))
        }
        runCatching {
            val payload = buildJsonObject {
                put("device_id", store.getOrCreatePushDeviceId())
            }.toString()
            BootkitHttp.execute(
                url = "$relayUrl/api/push/test",
                method = "POST",
                headers = mapOf(HEADER_PUSH_SECRET to relaySecret),
                jsonBody = payload,
                connectTimeoutMs = 15_000,
                readTimeoutMs = 30_000,
            ).use { resp ->
                val text = BootkitHttp.readBoundedString(resp, MAX_RELAY_RESPONSE_BYTES, "Push relay test response")
                if (!resp.isSuccessful) {
                    throw IOException(extractRelayError(resp.code, text))
                }
            }
            "Test push requested from relay."
        }
    }

    private fun unregisterFromRelay(store: BootkitStore) {
        val relayUrl = store.getPushRelayUrl()
        val relaySecret = store.getPushRelaySecret()
        if (relayUrl.isBlank() || relaySecret.isBlank()) return
        runCatching {
            val payload = buildJsonObject {
                put("device_id", store.getOrCreatePushDeviceId())
            }.toString()
            BootkitHttp.execute(
                url = "$relayUrl/api/push/unregister",
                method = "POST",
                headers = mapOf(HEADER_PUSH_SECRET to relaySecret),
                jsonBody = payload,
                connectTimeoutMs = 10_000,
                readTimeoutMs = 15_000,
            ).use { }
        }
    }

    fun parsePushPayloadJson(rawJson: String): IncomingPushMessage? {
        val obj = runCatching { ReleaseParser.json.parseToJsonElement(rawJson) as? JsonObject }.getOrNull()
            ?: return null
        val map = obj.entries.associate { (k, v) -> k to (v.jsonPrimitive.contentOrNull.orEmpty()) }
        return parsePushPayloadMap(map)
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

    fun handleIncomingPushJson(context: Context, rawJson: String) {
        val msg = parsePushPayloadJson(rawJson) ?: return
        dispatchIncomingPush(context, msg)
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
        "workflow_run" -> workflowNotifyMode != NotifyMode.OFF
        "app_update" -> updateNotifyMode != NotifyMode.OFF &&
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

    private fun extractRelayError(code: Int, rawBody: String): String {
        val msg = runCatching {
            (ReleaseParser.json.parseToJsonElement(rawBody) as? JsonObject)?.get("error")?.jsonPrimitive?.contentOrNull
        }.getOrNull().orEmpty().trim()
        return if (msg.isNotBlank()) "Relay HTTP $code: $msg" else "Relay HTTP $code"
    }
}
