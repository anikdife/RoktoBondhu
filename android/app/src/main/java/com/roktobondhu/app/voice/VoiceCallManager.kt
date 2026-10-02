package com.roktobondhu.app.voice

import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import com.twilio.voice.AcceptOptions
import com.twilio.voice.Call
import com.twilio.voice.CallException
import com.twilio.voice.CallInvite
import com.twilio.voice.CancelledCallInvite
import com.twilio.voice.ConnectOptions
import com.twilio.voice.MessageListener
import com.twilio.voice.Voice

object VoiceCallManager {
    var pendingInvite: CallInvite? = null
        private set
    var activeCall: Call? = null
        private set
    var observer: Observer? = null
    var connectedAtElapsed: Long? = null
        private set
    private var incomingInviteCallback: ((CallInvite) -> Unit)? = null

    interface Observer {
        fun onState(text: String)
        fun onEnded(error: String?)
    }

    val messageListener = object : MessageListener {
override fun onCallInvite(callInvite: CallInvite) {
            pendingInvite = callInvite
            incomingInviteCallback?.invoke(callInvite)
            incomingInviteCallback = null
        }
        override fun onCancelledCallInvite(cancelledCallInvite: CancelledCallInvite, callException: CallException?) {
            pendingInvite = null
            observer?.onEnded(callException?.message)
        }
    }

    private val callListener = object : Call.Listener {
        override fun onRinging(call: Call) { observer?.onState("Ringing...") }
        override fun onConnected(call: Call) { activeCall = call; connectedAtElapsed = SystemClock.elapsedRealtime(); observer?.onState("Connected") }
        override fun onConnectFailure(call: Call, error: CallException) { activeCall = null; connectedAtElapsed = null; observer?.onEnded(error.message) }
        override fun onDisconnected(call: Call, error: CallException?) { activeCall = null; connectedAtElapsed = null; observer?.onEnded(error?.message) }
        override fun onReconnecting(call: Call, error: CallException) { observer?.onState("Reconnecting...") }
        override fun onReconnected(call: Call) { observer?.onState("Connected") }
        override fun onCallQualityWarningsChanged(call: Call, currentWarnings: MutableSet<Call.CallQualityWarning>, previousWarnings: MutableSet<Call.CallQualityWarning>) = Unit
    }

    fun connect(context: Context, accessToken: String, requestId: String) {
        val options = ConnectOptions.Builder(accessToken).params(mapOf("request_id" to requestId)).build()
        activeCall = Voice.connect(context, options, callListener)
        observer?.onState("Connecting...")
    }

    fun accept(context: Context) {
        val invite = pendingInvite ?: return
        pendingInvite = null
        activeCall = invite.accept(context, AcceptOptions.Builder().build(), callListener)
        observer?.onState("Connecting...")
    }

    fun reject(context: Context) { pendingInvite?.reject(context); pendingInvite = null }
    fun disconnect() { activeCall?.disconnect(); activeCall = null; connectedAtElapsed = null }
    fun mute(muted: Boolean) { activeCall?.mute(muted) }

fun handlePush(
        context: Context,
        data: Map<String, String>,
        onInviteReady: (CallInvite) -> Unit
    ): Boolean {
        incomingInviteCallback = onInviteReady
        val bundle = Bundle().apply { data.forEach { (key, value) -> putString(key, value) } }
        val handled = Voice.handleMessage(context, bundle, messageListener)
        if (!handled) incomingInviteCallback = null
        return handled
    }
}