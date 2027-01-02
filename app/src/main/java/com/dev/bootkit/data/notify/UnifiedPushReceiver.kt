package com.dev.bootkit.data.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.dev.bootkit.data.network.BootkitHttp
import com.dev.bootkit.data.storage.BootkitStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class UnifiedPushReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action.orEmpty()
        val store = BootkitStore(context.applicationContext)
        val expectedToken = store.getOrCreatePushDeviceId()
        val providedToken = intent.getStringExtra("token").orEmpty()
        if (providedToken != expectedToken) return

        when (action) {
            PushManager.ACTION_UP_NEW_ENDPOINT -> {
                val endpoint = intent.getStringExtra("endpoint").orEmpty().trim()
                if (runCatching { BootkitHttp.parseHttpsUri(endpoint) }.isFailure) return
                store.setUnifiedPushEndpoint(endpoint)
                store.setLastPushError("")
                PushManager.notifyStatusChanged()
                if (store.getPushRelayUrl().isNotBlank() && store.getPushRelaySecret().isNotBlank()) {
                    val pendingResult = goAsync()
                    CoroutineScope(Dispatchers.IO).launch {
                        try {
                            PushManager.syncRegistration(context.applicationContext)
                        } finally {
                            pendingResult.finish()
                        }
                    }
                }
            }
            PushManager.ACTION_UP_UNREGISTERED -> {
                store.setUnifiedPushEndpoint("")
                store.setPushRelayRegistered(false)
                PushManager.notifyStatusChanged()
            }
            PushManager.ACTION_UP_REGISTRATION_FAILED -> {
                val reason = intent.getStringExtra("message").orEmpty().ifBlank { "UnifiedPush registration failed." }
                store.setLastPushError(reason)
                store.setPushRelayRegistered(false)
                PushManager.notifyStatusChanged()
            }
            PushManager.ACTION_UP_MESSAGE -> {
                val bytes = intent.getByteArrayExtra("message") ?: return
                val text = runCatching { bytes.toString(Charsets.UTF_8) }.getOrDefault("")
                if (text.isNotBlank()) {
                    PushManager.handleIncomingPushJson(context.applicationContext, text)
                }
            }
        }
    }
}
