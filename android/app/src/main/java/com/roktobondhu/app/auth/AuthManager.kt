package com.roktobondhu.app.auth

import android.app.Activity
import com.google.firebase.FirebaseException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import java.util.concurrent.TimeUnit

/** Wraps Firebase Phone Auth. This is the ONLY auth mechanism -- the
 *  backend verifies the resulting ID token itself (see
 *  backend/internal/auth/firebase.go), no separate app-side session. */
class AuthManager {
    private val auth = FirebaseAuth.getInstance()
    private var storedVerificationId: String? = null
    private var resendToken: PhoneAuthProvider.ForceResendingToken? = null

    val isSignedIn: Boolean
        get() = auth.currentUser != null

    fun sendOtp(
        activity: Activity,
        phoneNumber: String,
        onCodeSent: () -> Unit,
        onVerifiedAutomatically: () -> Unit,
        onError: (String) -> Unit
    ) {
        val callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
            override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                // Some devices/carriers auto-detect the SMS and skip
                // manual code entry entirely.
                signInWithCredential(credential, onVerifiedAutomatically, onError)
            }

            override fun onVerificationFailed(e: FirebaseException) {
                onError(e.message ?: "Verification failed -- check the number and try again")
            }

            override fun onCodeSent(verificationId: String, token: PhoneAuthProvider.ForceResendingToken) {
                storedVerificationId = verificationId
                resendToken = token
                onCodeSent()
            }
        }

        val optionsBuilder = PhoneAuthOptions.newBuilder(auth)
            .setPhoneNumber(phoneNumber)
            .setTimeout(60L, TimeUnit.SECONDS)
            .setActivity(activity)
            .setCallbacks(callbacks)

        resendToken?.let { optionsBuilder.setForceResendingToken(it) }

        PhoneAuthProvider.verifyPhoneNumber(optionsBuilder.build())
    }

    fun verifyOtp(code: String, onSuccess: () -> Unit, onError: (String) -> Unit) {
        val verificationId = storedVerificationId
        if (verificationId == null) {
            onError("No verification in progress -- request a new code first")
            return
        }
        val credential = PhoneAuthProvider.getCredential(verificationId, code)
        signInWithCredential(credential, onSuccess, onError)
    }

    private fun signInWithCredential(credential: PhoneAuthCredential, onSuccess: () -> Unit, onError: (String) -> Unit) {
        auth.signInWithCredential(credential)
            .addOnSuccessListener { onSuccess() }
            .addOnFailureListener { e -> onError(e.message ?: "Sign-in failed") }
    }

    /** Firebase ID tokens expire hourly; this refreshes if needed. Every
     *  authenticated API call should fetch a fresh token through here
     *  rather than caching one long-lived. */
    fun getIdToken(onResult: (String?) -> Unit) {
        val user = auth.currentUser
        if (user == null) {
            onResult(null)
            return
        }
        user.getIdToken(false)
            .addOnSuccessListener { result -> onResult(result.token) }
            .addOnFailureListener { onResult(null) }
    }

    fun deleteCurrentAccount(onSuccess: () -> Unit, onError: (String) -> Unit) {
        val user = auth.currentUser
        if (user == null) {
            onSuccess()
            return
        }
        user.delete()
            .addOnSuccessListener { onSuccess() }
            .addOnFailureListener { error -> onError(error.message ?: "Could not remove Firebase sign-in") }
    }
    fun signOut() {
        auth.signOut()
    }
}
