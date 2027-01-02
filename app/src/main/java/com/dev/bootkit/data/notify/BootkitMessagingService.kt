package com.dev.bootkit.data.notify

import com.dev.bootkit.data.storage.BootkitStore
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class BootkitMessagingService : FirebaseMessagingService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val store = BootkitStore(applicationContext)
        store.setFcmToken(token)
        PushManager.notifyStatusChanged()
        if (store.getPushRelayUrl().isNotBlank() && store.getPushRelaySecret().isNotBlank()) {
            serviceScope.launch {
                PushManager.syncRegistration(applicationContext)
            }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        if (message.data.isNotEmpty()) {
            PushManager.handleIncomingPushMap(applicationContext, message.data)
        }
    }
}
