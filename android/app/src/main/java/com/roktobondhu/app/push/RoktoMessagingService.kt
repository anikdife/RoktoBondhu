package com.roktobondhu.app.push

import android.Manifest
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.google.firebase.auth.FirebaseAuth
import com.roktobondhu.app.BuildConfig
import com.roktobondhu.app.R
import com.roktobondhu.app.RoktoApplication
import com.roktobondhu.app.ui.HomeActivity
import com.roktobondhu.app.ui.MatchActivity
import com.roktobondhu.app.voice.VoiceCallManager
import com.roktobondhu.app.util.Prefs
import com.roktobondhu.app.network.ApiClient

class RoktoMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        Prefs(applicationContext).cachedFcmToken = token
        FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.addOnSuccessListener { result ->
            val idToken = result.token ?: return@addOnSuccessListener
            ApiClient(BuildConfig.API_BASE_URL).updateFcmToken(idToken, token) { }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)

        val voicePushHandled = VoiceCallManager.handlePush(this, message.data) { invite ->
            val requestId = invite.customParameters["request_id"].orEmpty()
            if (requestId.isBlank()) return@handlePush
            startActivity(Intent(this, MatchActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MatchActivity.EXTRA_REQUEST_ID, requestId)
                putExtra(MatchActivity.EXTRA_ROLE, invite.customParameters["recipient_role"] ?: MatchActivity.ROLE_REQUESTER)
                putExtra(MatchActivity.EXTRA_INCOMING_CALL, true)
            })
        }
        if (voicePushHandled) return

        val type = message.data["type"].orEmpty()
        if (type == "match_state_changed" || type == "match_state_updated") {
            val requestId = message.data["request_id"].orEmpty()
            if (requestId.isBlank()) return
            val role = message.data["recipient_role"] ?: MatchActivity.ROLE_REQUESTER
            val event = MatchSyncEvent(
                requestId = requestId,
                event = message.data["event"].orEmpty(),
                recipientRole = role,
                revision = message.data["revision"]?.toLongOrNull() ?: 0L
            )
            if (MatchSyncBus.publish(event)) return
            showNotification(
                requestId = requestId,
                title = message.notification?.title ?: message.data["title"] ?: getString(R.string.app_name),
                body = message.notification?.body ?: message.data["body"] ?: "Donation status changed. Tap to refresh.",
                target = Intent(this, MatchActivity::class.java).apply {
                    putExtra(MatchActivity.EXTRA_REQUEST_ID, requestId)
                    putExtra(MatchActivity.EXTRA_ROLE, role)
                }
            )
            return
        }

        val requestId = message.data["request_id"].orEmpty()
        showNotification(
            requestId = requestId,
            title = message.notification?.title ?: message.data["title"] ?: getString(R.string.app_name),
            body = message.notification?.body ?: message.data["body"] ?: "",
            target = Intent(this, HomeActivity::class.java).apply { putExtra("request_id", requestId) }
        )
    }

    private fun showNotification(requestId: String, title: String, body: String, target: Intent) {
        target.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        val requestCode = requestId.hashCode()
        val pendingIntent = PendingIntent.getActivity(
            this, requestCode, target,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, RoktoApplication.CHANNEL_EMERGENCY)
            .setSmallIcon(R.drawable.ic_blood_drop)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        val canNotify = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (canNotify) NotificationManagerCompat.from(this).notify(requestId.ifBlank { "general" }, NOTIFICATION_ID, notification)
    }

    companion object { private const val NOTIFICATION_ID = 1001 }
}
