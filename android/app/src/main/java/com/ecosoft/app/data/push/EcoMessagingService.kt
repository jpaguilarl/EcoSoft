package com.ecosoft.app.data.push

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first

/**
 * FCM entry point (D8). Without google-services.json Firebase never
 * instantiates this service, so the app keeps working push-less.
 */
@AndroidEntryPoint
class EcoMessagingService : FirebaseMessagingService() {

    @Inject
    lateinit var pushRegistrar: PushRegistrar

    @Inject
    lateinit var tokenStore: PushTokenStore

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        scope.launch { pushRegistrar.onNewToken(token) }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        // Foreground: we render the local notification ourselves. Background
        // deliveries are shown by the system tray using channel/click_action.
        if (data.isEmpty()) return
        val title = data["title"] ?: message.notification?.title ?: return
        val body = data["body"] ?: message.notification?.body ?: return
        scope.launch {
            if (tokenStore.enabled.first()) {
                ReportNotifications.show(this@EcoMessagingService, data["reportId"], data["status"], title, body)
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
