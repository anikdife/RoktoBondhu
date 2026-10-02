package com.roktobondhu.app.ui

import android.Manifest
import android.animation.ObjectAnimator
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Bundle
import android.os.CountDownTimer
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import com.google.firebase.messaging.FirebaseMessaging
import com.roktobondhu.app.BuildConfig
import com.roktobondhu.app.R
import com.roktobondhu.app.auth.AuthManager
import com.roktobondhu.app.databinding.ActivityMatchBinding
import com.roktobondhu.app.model.ApiException
import com.roktobondhu.app.model.MatchState
import com.roktobondhu.app.network.ApiClient
import com.roktobondhu.app.push.MatchSyncBus
import com.roktobondhu.app.push.MatchSyncEvent
import com.roktobondhu.app.voice.VoiceCallManager
import com.twilio.voice.RegistrationException
import com.twilio.voice.RegistrationListener
import com.twilio.voice.Voice
import java.util.Locale

/** Private app-to-app calling and two-party donation confirmation. */
class MatchActivity : AppCompatActivity(), VoiceCallManager.Observer {
    private lateinit var binding: ActivityMatchBinding
    private val authManager = AuthManager()
    private val apiClient by lazy { ApiClient(BuildConfig.API_BASE_URL) }
    private var requestId = ""
    private var isDonorRole = true
    private var accessToken: String? = null
    private var muted = false
    private var speaker = false
    private var incoming = false
    private var connectedBlink: ObjectAnimator? = null
    private var finalToastShown = false
    private var matchStateRequestInFlight = false
    private var observedDonorAgreed = false
    private var observedDonorCompleted = false
    private var observedReceiverCompleted = false
    private var observedFinalized = false
    private var observedFeedbackSubmitted = false
    private var autoReturnCountdown: CountDownTimer? = null
    private var incomingRingtone: Ringtone? = null
    private var incomingVibrator: Vibrator? = null
    // Donor status update -- entirely the donor's discretion, never sent automatically.
    private var selectedDonorStatus: String? = null
    private var selectedEtaMinutes: Int = 0
    private var donorStatusRequestInFlight = false
    private var donorStatusUpdatePending = false
    private val matchSyncListener: (MatchSyncEvent) -> Boolean = { event ->
        if (event.requestId == requestId) { runOnUiThread { refreshMatchState() }; true } else false
    }

    private val uiHandler = Handler(Looper.getMainLooper())
    private val matchPoll = object : Runnable {
        override fun run() {
            refreshMatchState()
            uiHandler.postDelayed(this, MATCH_POLL_MS)
        }
    }
    private val timerTick = object : Runnable {
        override fun run() {
            updateCallTimer()
            uiHandler.postDelayed(this, 1_000L)
        }
    }

    private val microphonePermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) beginOrAnswerCall()
        else Toast.makeText(this, "Microphone permission is required for calls", Toast.LENGTH_LONG).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMatchBinding.inflate(layoutInflater)
        setContentView(binding.root)
        val inviteParameters = VoiceCallManager.pendingInvite?.customParameters.orEmpty()
        requestId = intent.getStringExtra(EXTRA_REQUEST_ID).orEmpty()
            .ifBlank { inviteParameters["request_id"].orEmpty() }
        val suppliedRole = intent.getStringExtra(EXTRA_ROLE)
            ?: inviteParameters["recipient_role"]
            ?: ROLE_REQUESTER
        isDonorRole = suppliedRole == ROLE_DONOR
        incoming = intent.getBooleanExtra(EXTRA_INCOMING_CALL, false)

        setupForRole(intent.getStringExtra(EXTRA_HOSPITAL).orEmpty())
        if (incoming) startIncomingAlert()
        binding.btnCall.setOnClickListener { ensureMicrophoneThenCall() }
        binding.btnMute.setOnClickListener {
            muted = !muted
            VoiceCallManager.mute(muted)
            binding.btnMute.text = if (muted) "Unmute" else "Mute"
        }
        binding.btnSpeaker.setOnClickListener { toggleSpeaker() }
        binding.btnHangup.setOnClickListener {
            VoiceCallManager.disconnect()
            showIdle("Call ended")
        }
        binding.btnAgreed.setOnClickListener { agreeToProceed() }
        binding.btnDonorComplete.setOnClickListener { if (isDonorRole) confirmCompletion() }
        binding.btnReceiverComplete.setOnClickListener { if (!isDonorRole) confirmCompletion() }
        binding.btnSubmitFeedback.setOnClickListener { submitInteractionFeedback() }
        binding.btnReopenRequest.setOnClickListener { reopenRequest() }
        binding.toggleDonorStatus.addOnButtonCheckedListener { group, checkedId, isChecked ->
            if (isChecked) {
                selectedDonorStatus = when (checkedId) {
                    R.id.btnStatusNearby -> "NEARBY"
                    R.id.btnStatusOnTheWay -> "ON_THE_WAY"
                    R.id.btnStatusStillFar -> "STILL_FAR"
                    else -> null
                }
                queueDonorStatusUpdate()
            } else if (group.checkedButtonId == View.NO_ID) {
                selectedDonorStatus = null
            }
        }
        binding.toggleDonorEta.addOnButtonCheckedListener { group, checkedId, isChecked ->
            if (isChecked) {
                selectedEtaMinutes = when (checkedId) {
                    R.id.btnEta5 -> 5
                    R.id.btnEta15 -> 15
                    R.id.btnEta30 -> 30
                    R.id.btnEta60 -> 60
                    else -> 0
                }
                if (selectedDonorStatus != null) queueDonorStatusUpdate()
            } else if (group.checkedButtonId == View.NO_ID) {
                selectedEtaMinutes = 0
                if (selectedDonorStatus != null) queueDonorStatusUpdate()
            }
        }
        binding.btnDone.setOnClickListener {
            if (incoming) {
                VoiceCallManager.reject(this)
                finish()
            } else {
                goHome()
            }
        }
        fetchAndRegisterVoice()
    }

    override fun onNewIntent(newIntent: Intent) {
        super.onNewIntent(newIntent)
        setIntent(newIntent)
        val newRequestId = newIntent.getStringExtra(EXTRA_REQUEST_ID).orEmpty()
        if (newRequestId.isBlank()) return
        if (newRequestId != requestId) {
            observedDonorAgreed = false
            observedDonorCompleted = false
            observedReceiverCompleted = false
            observedFinalized = false
            observedFeedbackSubmitted = false
            selectedDonorStatus = null
            selectedEtaMinutes = 0
            binding.toggleDonorStatus.clearChecked()
            binding.toggleDonorEta.clearChecked()
        }
        requestId = newRequestId
        isDonorRole = newIntent.getStringExtra(EXTRA_ROLE) == ROLE_DONOR
        incoming = newIntent.getBooleanExtra(EXTRA_INCOMING_CALL, false)
        matchStateRequestInFlight = false
        setupForRole(newIntent.getStringExtra(EXTRA_HOSPITAL).orEmpty())
        if (incoming) startIncomingAlert()
        refreshMatchState()
    }
    override fun onStart() {
        super.onStart()
        VoiceCallManager.observer = this
        MatchSyncBus.subscribe(matchSyncListener)
        uiHandler.post(matchPoll)
        if (VoiceCallManager.connectedAtElapsed != null) startCallTimer()
    }

    override fun onStop() {
        MatchSyncBus.unsubscribe(matchSyncListener)
        if (VoiceCallManager.observer === this) VoiceCallManager.observer = null
        uiHandler.removeCallbacks(matchPoll)
        uiHandler.removeCallbacks(timerTick)
        super.onStop()
    }

    override fun onDestroy() {
        connectedBlink?.cancel()
        autoReturnCountdown?.cancel()
        stopIncomingAlert()
        super.onDestroy()
    }

    private fun setupForRole(hospital: String) {
        binding.tvAnonymousLabel.text = if (isDonorRole) "Anonymous Requester" else "Anonymous Donor"
        binding.tvMatchSubtitle.text = if (incoming) {
            "Private incoming donation call"
        } else {
            "Private in-app calling is available for this matched donation" +
                if (hospital.isBlank()) "." else " at $hospital."
        }
        binding.btnAgreed.visibility = if (isDonorRole) View.VISIBLE else View.GONE
        binding.btnDone.visibility = if (incoming) View.VISIBLE else if (isDonorRole) View.GONE else View.VISIBLE
        binding.btnDone.text = if (incoming) "Reject call" else "Back to Home"
        binding.btnCall.text = if (incoming) "Answer call" else "Call"
        binding.btnDonorComplete.isClickable = isDonorRole
        binding.btnReceiverComplete.isClickable = !isDonorRole
        binding.cardInteractionFeedback.visibility = View.GONE
        binding.tvAutoReturnCountdown.visibility = View.GONE
        if (!isDonorRole) {
            binding.tvConnectedDonation.visibility = View.VISIBLE
            binding.tvConnectedDonation.alpha = 1f
            binding.tvConnectedDonation.text = "WAITING FOR THIS DONOR TO AGREE"
        }
    }

    private fun fetchAndRegisterVoice() {
        if (requestId.isBlank()) return
        authManager.getIdToken { idToken ->
            if (idToken == null) return@getIdToken
            apiClient.getVoiceToken(idToken, requestId) { result ->
                result.onSuccess { voiceToken ->
                    accessToken = voiceToken.accessToken
                    FirebaseMessaging.getInstance().token.addOnSuccessListener { fcmToken ->
                        Voice.register(voiceToken.accessToken, Voice.RegistrationChannel.FCM, fcmToken, object : RegistrationListener {
                            override fun onRegistered(accessToken: String, fcmToken: String) = Unit
                            override fun onError(error: RegistrationException, accessToken: String, fcmToken: String) {
                                Toast.makeText(this@MatchActivity, "Incoming-call registration failed", Toast.LENGTH_SHORT).show()
                            }
                        })
                    }
                }.onFailure {
                    binding.cardContact.visibility = View.GONE
                    binding.tvMatchSubtitle.text = it.message ?: "Calling is unavailable"
                }
            }
        }
    }

    private fun ensureMicrophoneThenCall() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            beginOrAnswerCall()
        } else {
            microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun beginOrAnswerCall() {
        stopIncomingAlert()
        if (incoming && VoiceCallManager.pendingInvite != null) {
            VoiceCallManager.accept(this)
        } else {
            accessToken?.let { VoiceCallManager.connect(this, it, requestId) }
                ?: Toast.makeText(this, "Call is still preparing", Toast.LENGTH_SHORT).show()
        }
    }

    private fun toggleSpeaker() {
        speaker = !speaker
        val audio = getSystemService(AUDIO_SERVICE) as AudioManager
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        audio.isSpeakerphoneOn = speaker
        binding.btnSpeaker.text = if (speaker) "Earpiece" else "Speaker"
    }

    override fun onState(text: String) {
        runOnUiThread {
            binding.tvMatchSubtitle.text = text
            binding.callControls.visibility = View.VISIBLE
            binding.btnCall.isEnabled = false
            binding.btnDone.visibility = View.GONE
            if (text == "Connected") startCallTimer()
        }
    }

    override fun onEnded(error: String?) {
        runOnUiThread {
            stopIncomingAlert()
            stopCallTimer()
            showIdle(error ?: "Call ended")
        }
    }

    private fun startCallTimer() {
        binding.tvCallTimer.visibility = View.VISIBLE
        uiHandler.removeCallbacks(timerTick)
        uiHandler.post(timerTick)
    }

    private fun stopCallTimer() {
        uiHandler.removeCallbacks(timerTick)
    }

    private fun updateCallTimer() {
        val started = VoiceCallManager.connectedAtElapsed ?: return
        val seconds = ((SystemClock.elapsedRealtime() - started) / 1_000L).coerceAtLeast(0L)
        binding.tvCallTimer.text = String.format(Locale.US, "%02d:%02d", seconds / 60L, seconds % 60L)
    }

    private fun showIdle(text: String) {
        binding.tvMatchSubtitle.text = text
        binding.callControls.visibility = View.GONE
        if (incoming) {
            binding.btnCall.visibility = View.GONE
            binding.btnDone.text = "Back to Home"
            binding.btnDone.visibility = View.VISIBLE
            incoming = false
        } else {
            binding.btnCall.isEnabled = true
        }
    }

    private fun refreshMatchState() {
        if (requestId.isBlank() || matchStateRequestInFlight) return
        matchStateRequestInFlight = true
        authManager.getIdToken { token ->
            if (token == null) {
                matchStateRequestInFlight = false
                return@getIdToken
            }
            apiClient.getMatchState(token, requestId) { result ->
                matchStateRequestInFlight = false
                result.onSuccess(::renderMatchState).onFailure { error ->
                    if (error is ApiException && error.httpStatus == 403) {
                        handleReopenedMatch(isFormerDonor = true)
                    }
                }
            }
        }
    }

    private fun renderMatchState(rawState: MatchState) {
        // Agreement and completion are monotonic for an active match. Do not
        // let an older in-flight response visually roll either device back.
        observedDonorAgreed = observedDonorAgreed || rawState.donorAgreed
        observedDonorCompleted = observedDonorCompleted || rawState.donorCompleted
        observedReceiverCompleted = observedReceiverCompleted || rawState.receiverCompleted
        observedFinalized = observedFinalized || rawState.finalized
        observedFeedbackSubmitted = observedFeedbackSubmitted || rawState.feedbackSubmitted
        val state = rawState.copy(
            donorAgreed = observedDonorAgreed,
            donorCompleted = observedDonorCompleted,
            receiverCompleted = observedReceiverCompleted,
            finalized = observedFinalized,
            feedbackSubmitted = observedFeedbackSubmitted
        )

        if (state.status == "PENDING") {
            handleReopenedMatch(isFormerDonor = false)
            return
        }

        if (state.status == "EXPIRED") {
            connectedBlink?.cancel()
            VoiceCallManager.disconnect()
            binding.tvMatchSubtitle.text = "This connected request expired after 12 hours without activity"
            binding.tvConnectedDonation.apply {
                visibility = View.VISIBLE
                alpha = 1f
                text = "REQUEST EXPIRED"
            }
            binding.cardContact.visibility = View.GONE
            binding.callControls.visibility = View.GONE
            binding.btnAgreed.visibility = View.GONE
            binding.completionButtons.visibility = View.GONE
            binding.donorStatusPanel.visibility = View.GONE
            binding.cardReceiverStatus.visibility = View.GONE
            binding.btnReopenRequest.visibility = View.GONE
            binding.btnDone.visibility = View.VISIBLE
            binding.btnDone.text = "Back to Home"
            return
        }

        // Intent extras can be stale on incoming-call relaunches. The server
        // derives the participant role from the authenticated donor record.
        val serverSaysDonor = state.role == ROLE_DONOR
        if (state.role == ROLE_DONOR || state.role == ROLE_REQUESTER) {
            isDonorRole = serverSaysDonor
            binding.tvAnonymousLabel.text = if (isDonorRole) "Anonymous Requester" else "Anonymous Donor"
        }
        renderPeerTrust(state)
        if (state.donorAgreed) {
            binding.tvConnectedDonation.visibility = View.VISIBLE
            binding.tvConnectedDonation.alpha = 1f
            binding.tvConnectedDonation.text = "CONNECTED FOR DONATION"
            binding.btnAgreed.visibility = View.GONE
            binding.completionButtons.visibility = View.VISIBLE
            startConnectedBlink()

            // Donor decides for themselves whether to send anything at all.
            binding.donorStatusPanel.visibility = if (isDonorRole) View.VISIBLE else View.GONE
            if (!isDonorRole && state.donorStatusMessage.isNotBlank()) {
                binding.cardReceiverStatus.visibility = View.VISIBLE
                renderReceiverStatus(state.donorStatusMessage, state.donorStatusEtaMinutes)
            } else {
                binding.cardReceiverStatus.visibility = View.GONE
            }
        } else {
            binding.tvConnectedDonation.visibility = if (isDonorRole) View.GONE else View.VISIBLE
            if (!isDonorRole) {
                binding.tvConnectedDonation.alpha = 1f
                binding.tvConnectedDonation.text = "WAITING FOR THIS DONOR TO AGREE"
            }
            binding.completionButtons.visibility = View.GONE
            binding.btnAgreed.visibility = if (isDonorRole) View.VISIBLE else View.GONE
            binding.donorStatusPanel.visibility = View.GONE
            binding.cardReceiverStatus.visibility = View.GONE
        }

        renderCompleteButton(binding.btnDonorComplete, state.donorCompleted, isDonorRole)
        renderCompleteButton(binding.btnReceiverComplete, state.receiverCompleted, !isDonorRole)
        if (!state.finalized) binding.cardInteractionFeedback.visibility = View.GONE

        if (state.finalized) {
            connectedBlink?.cancel()
            binding.tvConnectedDonation.alpha = 1f
            binding.tvConnectedDonation.text = "DONATION COMPLETED"
            binding.btnReopenRequest.visibility = View.GONE
            binding.cardContact.visibility = View.GONE
            binding.callControls.visibility = View.GONE
            binding.btnAgreed.visibility = View.GONE
            binding.completionButtons.visibility = View.GONE
            binding.donorStatusPanel.visibility = View.GONE
            binding.cardReceiverStatus.visibility = View.GONE
            binding.cardInteractionFeedback.visibility = if (state.feedbackSubmitted) View.GONE else View.VISIBLE
            binding.btnSubmitFeedback.isEnabled = !state.feedbackSubmitted
            binding.btnDone.visibility = View.VISIBLE
            binding.btnDone.text = if (state.feedbackSubmitted) "Back to Home" else getString(R.string.skip_feedback_home)
            binding.tvAutoReturnCountdown.visibility = View.GONE
            autoReturnCountdown?.cancel()
            autoReturnCountdown = null
            VoiceCallManager.disconnect()
            if (!finalToastShown) {
                finalToastShown = true
                Toast.makeText(this, "Donation completed and recorded", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun renderPeerTrust(state: MatchState) {
        val summary = if (state.peerCompletedInteractions == 0 && state.peerRatingsReceived == 0) {
            getString(R.string.trust_new_participant)
        } else {
            val trustLabel = when (state.peerTrustLabel) {
                "Highly trusted" -> getString(R.string.trust_label_highly_trusted)
                "Trusted" -> getString(R.string.trust_label_trusted)
                "Building trust" -> getString(R.string.trust_label_building)
                else -> getString(R.string.trust_label_limited)
            }
            getString(
                R.string.trust_summary_fmt,
                trustLabel,
                state.peerCompletedInteractions,
                state.peerRatingsReceived
            )
        }
        binding.tvPeerTrustSummary.text = summary
        binding.tvFeedbackPeerTrustSummary.text = summary
    }

    private fun submitInteractionFeedback() {
        binding.btnSubmitFeedback.isEnabled = false
        authManager.getIdToken { token ->
            if (token == null) {
                binding.btnSubmitFeedback.isEnabled = true
                return@getIdToken
            }
            apiClient.submitInteractionFeedback(
                token,
                requestId,
                binding.checkFeedbackRespectful.isChecked,
                binding.checkFeedbackClearCommunication.isChecked,
                binding.checkFeedbackReliable.isChecked,
                binding.checkFeedbackAgain.isChecked,
                binding.checkFeedbackSafetyConcern.isChecked
            ) { result ->
                result.onSuccess {
                    observedFeedbackSubmitted = true
                    renderMatchState(it)
                    Toast.makeText(this, getString(R.string.feedback_submitted), Toast.LENGTH_LONG).show()
                }.onFailure { error ->
                    binding.btnSubmitFeedback.isEnabled = true
                    Toast.makeText(
                        this,
                        error.message ?: getString(R.string.feedback_submit_failed),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }
    private fun startAutoReturnCountdown() {
        if (autoReturnCountdown != null) return
        binding.tvAutoReturnCountdown.visibility = View.VISIBLE
        binding.tvAutoReturnCountdown.text = "Returning to home in 5 seconds"
        autoReturnCountdown = object : CountDownTimer(5_000L, 1_000L) {
            override fun onTick(millisUntilFinished: Long) {
                val seconds = ((millisUntilFinished + 999L) / 1_000L).coerceAtLeast(1L)
                binding.tvAutoReturnCountdown.text = "Returning to home in $seconds seconds"
            }

            override fun onFinish() {
                binding.tvAutoReturnCountdown.text = "Returning to home..."
                goHome()
            }
        }.start()
    }

    /** Renders whatever the donor most recently chose to send -- purely
     *  informational, colored by status severity to read at a glance. */
    private fun renderReceiverStatus(message: String, etaMinutes: Int) {
        val (label, colorRes) = when (message) {
            "NEARBY" -> getString(R.string.status_nearby) to R.color.bio_green
            "ON_THE_WAY" -> getString(R.string.status_on_the_way) to R.color.emergency_amber
            "STILL_FAR" -> getString(R.string.status_still_far) to R.color.crimson_vitality
            else -> return
        }
        val color = ContextCompat.getColor(this, colorRes)
        binding.tvReceiverStatusMessage.text = label
        binding.tvReceiverStatusMessage.setTextColor(color)
        ImageViewCompat.setImageTintList(binding.ivReceiverStatusIcon, ColorStateList.valueOf(color))
        binding.cardReceiverStatus.strokeColor = color
        if (etaMinutes > 0) {
            binding.tvReceiverStatusEta.visibility = View.VISIBLE
            binding.tvReceiverStatusEta.text = getString(R.string.receiver_status_eta_fmt, etaMinutes)
        } else {
            binding.tvReceiverStatusEta.visibility = View.GONE
        }
    }

    /** Each explicit status/ETA tap sends the donor's latest selection. If a
     *  second tap arrives while a request is in flight, only the newest state
     *  is queued so rapid changes cannot arrive at the receiver out of order. */
    private fun queueDonorStatusUpdate() {
        val message = selectedDonorStatus ?: return
        if (donorStatusRequestInFlight) {
            donorStatusUpdatePending = true
            return
        }
        val etaMinutes = selectedEtaMinutes
        donorStatusRequestInFlight = true
        binding.tvDonorStatusInstantHint.text = getString(R.string.donor_status_sending)
        authManager.getIdToken { token ->
            if (token == null) {
                donorStatusRequestInFlight = false
                donorStatusUpdatePending = false
                binding.tvDonorStatusInstantHint.text = getString(R.string.donor_status_instant_hint)
                return@getIdToken
            }
            apiClient.sendDonorStatus(token, requestId, message, etaMinutes) { result ->
                donorStatusRequestInFlight = false
                result.onSuccess {
                    renderMatchState(it)
                    binding.tvDonorStatusInstantHint.text = getString(R.string.donor_status_sent_instantly)
                    Toast.makeText(this, getString(R.string.donor_status_sent_toast), Toast.LENGTH_SHORT).show()
                }.onFailure { error ->
                    binding.tvDonorStatusInstantHint.text = getString(R.string.donor_status_instant_hint)
                    Toast.makeText(this, error.message ?: getString(R.string.donor_status_send_failed), Toast.LENGTH_SHORT).show()
                }
                if (donorStatusUpdatePending) {
                    donorStatusUpdatePending = false
                    queueDonorStatusUpdate()
                }
            }
        }
    }
    private fun renderCompleteButton(
        button: com.google.android.material.button.MaterialButton,
        completed: Boolean,
        activeForThisUser: Boolean
    ) {
        button.backgroundTintList = ColorStateList.valueOf(
            ContextCompat.getColor(this, if (completed) R.color.bio_green else R.color.crimson_vitality)
        )
        button.alpha = if (completed || activeForThisUser) 1f else .72f
        button.isClickable = activeForThisUser && !completed
        button.isEnabled = true
    }

    private fun startConnectedBlink() {
        if (connectedBlink != null) return
        connectedBlink = ObjectAnimator.ofFloat(binding.tvConnectedDonation, View.ALPHA, 1f, .28f, 1f).apply {
            duration = 1_100L
            repeatCount = ObjectAnimator.INFINITE
            interpolator = LinearInterpolator()
            start()
        }
    }

    private fun agreeToProceed() {
        binding.btnAgreed.isEnabled = false
        authManager.getIdToken { token ->
            if (token == null) {
                binding.btnAgreed.isEnabled = true
                return@getIdToken
            }
            apiClient.agreeToDonate(token, requestId) { result ->
                result.onSuccess(::renderMatchState)
                    .onFailure {
                        binding.btnAgreed.isEnabled = true
                        Toast.makeText(this, it.message ?: "Could not record agreement", Toast.LENGTH_LONG).show()
                    }
            }
        }
    }

    private fun confirmCompletion() {
        val ownButton = if (isDonorRole) binding.btnDonorComplete else binding.btnReceiverComplete
        ownButton.isClickable = false
        authManager.getIdToken { token ->
            if (token == null) {
                ownButton.isClickable = true
                return@getIdToken
            }
            apiClient.completeRequest(token, requestId) { result ->
                result.onSuccess(::renderMatchState)
                    .onFailure {
                        ownButton.isClickable = true
                        Toast.makeText(this, it.message ?: "Could not confirm completion", Toast.LENGTH_LONG).show()
                    }
            }
        }
    }

    private fun startIncomingAlert() {
        stopIncomingAlert()
        val audio = getSystemService(AUDIO_SERVICE) as AudioManager
        when (audio.ringerMode) {
            AudioManager.RINGER_MODE_NORMAL -> {
                incomingRingtone = RingtoneManager.getRingtone(
                    applicationContext,
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                )?.also { it.play() }
            }
            AudioManager.RINGER_MODE_VIBRATE -> {
                incomingVibrator = getSystemService(VIBRATOR_SERVICE) as Vibrator
                val pattern = longArrayOf(0L, 800L, 650L)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    incomingVibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0))
                } else {
                    @Suppress("DEPRECATION")
                    incomingVibrator?.vibrate(pattern, 0)
                }
            }
        }
    }

    private fun stopIncomingAlert() {
        incomingRingtone?.stop()
        incomingRingtone = null
        incomingVibrator?.cancel()
        incomingVibrator = null
    }

    private fun handleReopenedMatch(isFormerDonor: Boolean) {
        if (isFinishing || isDestroyed) return
        connectedBlink?.cancel()
        stopIncomingAlert()
        VoiceCallManager.disconnect()
        uiHandler.removeCallbacks(matchPoll)
        if (isFormerDonor || isDonorRole) {
            Toast.makeText(this, "This match ended. The request is available to other donors again.", Toast.LENGTH_LONG).show()
            goHome()
        } else {
            startActivity(Intent(this, BroadcastStatusActivity::class.java).apply {
                putExtra(BroadcastStatusActivity.EXTRA_REQUEST_ID, requestId)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            })
            finish()
        }
    }
    private fun reopenRequest() {
        binding.btnReopenRequest.isEnabled = false
        authManager.getIdToken { token ->
            if (token == null) {
                binding.btnReopenRequest.isEnabled = true
                return@getIdToken
            }
            apiClient.reopenRequest(token, requestId) { result ->
                result.onSuccess {
                    VoiceCallManager.disconnect()
                    Toast.makeText(this, "Request reopened for other donors", Toast.LENGTH_LONG).show()
                    goHome()
                }.onFailure {
                    binding.btnReopenRequest.isEnabled = true
                    Toast.makeText(this, it.message ?: "Could not reopen request", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun goHome() {
        startActivity(Intent(this, HomeActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        })
        finish()
    }

    companion object {
        const val EXTRA_REQUEST_ID = "extra_request_id"
        const val EXTRA_ROLE = "extra_role"
        const val EXTRA_MASKED_NUMBER = "extra_masked_number"
        const val EXTRA_HOSPITAL = "extra_hospital"
        const val EXTRA_INCOMING_CALL = "extra_incoming_call"
        const val ROLE_DONOR = "donor"
        const val ROLE_REQUESTER = "requester"
        private const val MATCH_POLL_MS = 15_000L
    }
}