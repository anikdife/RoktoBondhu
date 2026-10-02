package com.roktobondhu.app.ui

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.roktobondhu.app.BuildConfig
import com.roktobondhu.app.R
import com.roktobondhu.app.auth.AuthManager
import com.roktobondhu.app.databinding.ActivityPhoneAuthBinding
import com.roktobondhu.app.model.ApiException
import com.roktobondhu.app.network.ApiClient

class PhoneAuthActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPhoneAuthBinding
    private val authManager = AuthManager()
    private val apiClient by lazy { ApiClient(BuildConfig.API_BASE_URL) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPhoneAuthBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnSendOtp.setOnClickListener { onSendOtpClicked() }
        binding.btnVerifyOtp.setOnClickListener { onVerifyOtpClicked() }

        if (authManager.isSignedIn) {
            setLoading(true)
            proceedPastAuth()
        }
    }

    private fun onSendOtpClicked() {
        val phone = binding.etPhone.text?.toString()?.trim().orEmpty()
        if (!phone.startsWith("+") || phone.length < 11) {
            showError(getString(R.string.phone_validation_error))
            return
        }
        setLoading(true)
        authManager.sendOtp(
            activity = this,
            phoneNumber = phone,
            onCodeSent = {
                setLoading(false)
                binding.tilOtp.visibility = android.view.View.VISIBLE
                binding.btnVerifyOtp.visibility = android.view.View.VISIBLE
            },
            onVerifiedAutomatically = { proceedPastAuth() },
            onError = { message ->
                setLoading(false)
                showError(friendlyAuthError(message))
            }
        )
    }

    private fun onVerifyOtpClicked() {
        val code = binding.etOtp.text?.toString()?.trim().orEmpty()
        if (code.length < 4) {
            showError(getString(R.string.otp_validation_error))
            return
        }
        setLoading(true)
        authManager.verifyOtp(
            code = code,
            onSuccess = { proceedPastAuth() },
            onError = { message ->
                setLoading(false)
                showError(friendlyAuthError(message))
            }
        )
    }

    /** After a successful sign-in, check whether this phone number has
     *  already completed registration (GET /donor/me): if so go straight
     *  to the dashboard, otherwise send them to finish their profile. */
    private fun proceedPastAuth() {
        authManager.getIdToken { token ->
            if (token == null) {
                setLoading(false)
                showError(getString(R.string.session_verify_failed))
                return@getIdToken
            }
            apiClient.getMe(token) { result ->
                setLoading(false)
                result.onSuccess {
                    startActivity(Intent(this, HomeActivity::class.java).apply {
                        putExtra(HomeActivity.EXTRA_UPDATE_LOCATION_AFTER_LOGIN, true)
                    })
                    finish()
                }.onFailure { error ->
                    if (error is ApiException && error.httpStatus == 404) {
                        startActivity(Intent(this, RegisterActivity::class.java))
                        finish()
                    } else {
                        showError(error.message ?: getString(R.string.generic_try_again))
                    }
                }
            }
        }
    }

    private fun setLoading(loading: Boolean) {
        binding.progressBar.visibility = if (loading) android.view.View.VISIBLE else android.view.View.GONE
        binding.btnSendOtp.isEnabled = !loading
        binding.btnVerifyOtp.isEnabled = !loading
    }

    private fun friendlyAuthError(message: String): String {
        val technicalConfigurationFailure = message.contains("valid app identifier", ignoreCase = true) ||
            message.contains("not authorized to use Firebase Authentication", ignoreCase = true) ||
            message.contains("no matching SHA-256", ignoreCase = true) ||
            message.contains("Play Integrity", ignoreCase = true) ||
            message.contains("reCAPTCHA", ignoreCase = true)
        return if (technicalConfigurationFailure) {
            getString(R.string.phone_auth_configuration_error)
        } else {
            message
        }
    }
    private fun showError(message: String) {
        binding.tvError.text = message
        binding.tvError.visibility = android.view.View.VISIBLE
    }
}
