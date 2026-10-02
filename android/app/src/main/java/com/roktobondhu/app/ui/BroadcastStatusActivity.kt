package com.roktobondhu.app.ui

import android.animation.ObjectAnimator
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.animation.LinearInterpolator
import android.widget.Toast
import android.view.View
import java.text.SimpleDateFormat
import java.util.Locale
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.roktobondhu.app.BuildConfig
import com.roktobondhu.app.R
import com.roktobondhu.app.auth.AuthManager
import com.roktobondhu.app.databinding.ActivityBroadcastStatusBinding
import com.roktobondhu.app.model.BloodRequest
import com.roktobondhu.app.network.ApiClient
import com.roktobondhu.app.push.MatchSyncBus
import com.roktobondhu.app.push.MatchSyncEvent

/** The "Live Broadcast Radar" -- Screen 3. Backend has no WebSocket/SSE
 *  push channel for status changes yet, so this polls GET /requests/mine
 *  every 5s and filters client-side for this request's id -- simple and
 *  robust, at the cost of a small delay vs. true real-time. */
class BroadcastStatusActivity : AppCompatActivity() {

    private lateinit var binding: ActivityBroadcastStatusBinding
    private val authManager = AuthManager()
    private val apiClient by lazy { ApiClient(BuildConfig.API_BASE_URL) }

    private var requestId: String = ""
    private val matchSyncListener: (MatchSyncEvent) -> Boolean = { event ->
        if (event.requestId == requestId) { runOnUiThread { pollStatus() }; true } else false
    }

    private val pollHandler = Handler(Looper.getMainLooper())
    private val pollRunnable = object : Runnable {
        override fun run() {
            pollStatus()
            pollHandler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityBroadcastStatusBinding.inflate(layoutInflater)
        setContentView(binding.root)

        requestId = intent.getStringExtra(EXTRA_REQUEST_ID).orEmpty()

        binding.tvRadarRadius.text = getString(R.string.radar_searching_fmt, 50)
        binding.btnRevokeRequest.setOnClickListener { showRevokeConfirmation() }
        binding.btnBackToHome.setOnClickListener {
            startActivity(Intent(this, HomeActivity::class.java))
            finish()
        }

        startPulseAnimation()
    }

    override fun onResume() {
        super.onResume()
        MatchSyncBus.subscribe(matchSyncListener)
        pollHandler.post(pollRunnable)
    }

    override fun onPause() {
        MatchSyncBus.unsubscribe(matchSyncListener)
        super.onPause()
        pollHandler.removeCallbacks(pollRunnable)
    }

    private fun showRevokeConfirmation() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.revoke_dialog_title)
            .setMessage(R.string.revoke_dialog_message)
            .setNegativeButton("Keep broadcasting", null)
            .setPositiveButton("Revoke request") { _, _ -> revokeRequest() }
            .show()
    }

    private fun revokeRequest() {
        binding.btnRevokeRequest.isEnabled = false
        pollHandler.removeCallbacks(pollRunnable)
        authManager.getIdToken { token ->
            if (token == null) {
                binding.btnRevokeRequest.isEnabled = true
                pollHandler.post(pollRunnable)
                Toast.makeText(this, getString(R.string.session_expired), Toast.LENGTH_LONG).show()
                return@getIdToken
            }
            apiClient.revokeRequest(token, requestId) { result ->
                result.onSuccess {
                    Toast.makeText(this, getString(R.string.request_revoked), Toast.LENGTH_LONG).show()
                    startActivity(Intent(this, HomeActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                    })
                    finish()
                }.onFailure { error ->
                    binding.btnRevokeRequest.isEnabled = true
                    pollHandler.post(pollRunnable)
                    Toast.makeText(this, error.message ?: getString(R.string.revoke_failed), Toast.LENGTH_LONG).show()
                }
            }
        }
    }
    private fun startPulseAnimation() {
        val scaleX = ObjectAnimator.ofFloat(binding.ivRadarIcon, "scaleX", 1.0f, 1.15f, 1.0f)
        val scaleY = ObjectAnimator.ofFloat(binding.ivRadarIcon, "scaleY", 1.0f, 1.15f, 1.0f)
        listOf(scaleX, scaleY).forEach {
            it.duration = 1400
            it.repeatCount = ObjectAnimator.INFINITE
            it.interpolator = LinearInterpolator()
            it.start()
        }
    }

    private fun pollStatus() {
        if (requestId.isEmpty()) return
        authManager.getIdToken { token ->
            if (token == null) return@getIdToken
            apiClient.listMine(token) { result ->
                result.onSuccess { list -> handleStatus(list.firstOrNull { it.id == requestId }) }
            }
        }
    }

    private fun handleStatus(request: BloodRequest?) {
        request ?: return
        when (request.status) {
            "MATCHED", "COMPLETED" -> {
                pollHandler.removeCallbacks(pollRunnable)
                val intent = Intent(this, MatchActivity::class.java).apply {
                    putExtra(MatchActivity.EXTRA_REQUEST_ID, request.id)
                    putExtra(MatchActivity.EXTRA_ROLE, MatchActivity.ROLE_REQUESTER)
                    putExtra(MatchActivity.EXTRA_HOSPITAL, request.hospitalName)
                }
                startActivity(intent)
                finish()
            }
            "EXPIRED" -> {
                pollHandler.removeCallbacks(pollRunnable)
                binding.tvBroadcastingTitle.text = getString(R.string.request_expired)
                binding.tvNotifying.text = getString(R.string.broadcast_ended)
                binding.tvWaitingStatus.text = getString(R.string.expired_request_help)
                binding.btnRevokeRequest.visibility = View.GONE
            }
            else -> {
                val expiry = runCatching {
                    val api23SafeTimestamp = request.expiresAt
                        .replace(Regex("Z$"), "+0000")
                        .replace(Regex("([+-]\\d{2}):(\\d{2})$"), "$1$2")
                    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US)
                        .parse(api23SafeTimestamp)?.time
                }.getOrNull()
                val remaining = ((expiry ?: 0L) - System.currentTimeMillis()).coerceAtLeast(0L)
                val minutes = remaining / 60_000L
                binding.tvWaitingStatus.text = if (remaining > 0L) {
                    "Waiting for a donor • expires in ${minutes / 60}h ${minutes % 60}m"
                } else {
                    "This request is expiring now…"
                }
            }
        }
    }

    companion object {
        const val EXTRA_REQUEST_ID = "extra_request_id"
        const val EXTRA_BLOOD_GROUP = "extra_blood_group"
        private const val POLL_INTERVAL_MS = 30_000L
    }
}
