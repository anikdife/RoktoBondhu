package com.roktobondhu.app.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.firebase.messaging.FirebaseMessaging
import java.io.File
import java.io.FileOutputStream
import com.roktobondhu.app.BuildConfig
import com.roktobondhu.app.R
import com.roktobondhu.app.auth.AuthManager
import com.roktobondhu.app.model.ApiException
import com.roktobondhu.app.model.BloodRequest
import com.roktobondhu.app.network.ApiClient
import com.roktobondhu.app.push.MatchSyncBus
import com.roktobondhu.app.push.MatchSyncEvent
import com.roktobondhu.app.ui.home.HomeUiState
import com.roktobondhu.app.ui.home.RoktoBondhuHome
import com.roktobondhu.app.ui.theme.PaleMint
import com.roktobondhu.app.ui.theme.RoktoBondhuTheme
import com.roktobondhu.app.util.LocationHelper
import com.roktobondhu.app.util.Prefs
import com.roktobondhu.app.util.LocaleManager

/** The "Impact Dashboard" Home screen -- Screen 1 from the design doc,
 *  rebuilt in Jetpack Compose for the premium glassmorphism/3D redesign.
 *  Every other screen in the app stays plain XML/View; this is the one
 *  deliberate exception, per explicit request. All business logic here
 *  (auth, location, the 30s refresh loop, availability toggling, accepting
 *  a request, sign-out) is unchanged from the previous XML version -- only
 *  how it's rendered changed. */
class HomeActivity : AppCompatActivity() {

    private val authManager = AuthManager()
    private val apiClient by lazy { ApiClient(BuildConfig.API_BASE_URL) }
    private lateinit var locationHelper: LocationHelper
    private lateinit var prefs: Prefs

    private var currentLat: Double? = null
    private var currentLng: Double? = null
    private var updateLocationAfterLogin = false

    private var donorName by mutableStateOf("")
    private var isAvailable by mutableStateOf(false)
    private var donationCount by mutableStateOf(0)
    private var nearbyRequests by mutableStateOf<List<BloodRequest>>(emptyList())
    private var myRequests by mutableStateOf<List<BloodRequest>>(emptyList())
    private var isLoadingNearby by mutableStateOf(true)
    private var lastReceivedAt by mutableStateOf<String?>(null)
    private var lastDonatedAt by mutableStateOf<String?>(null)
    private var activeMatchRecoveryInFlight = false
    private var activeMatchRecoveryComplete = false
    private var activeMatchOpened = false
    private val matchSyncListener: (MatchSyncEvent) -> Boolean = {
        runOnUiThread { refreshNearby(); refreshMyRequests(); recoverActiveDonorMatch() }
        false // Home refreshes, but action-worthy events still show a notification.
    }

    private val refreshHandler = Handler(Looper.getMainLooper())
    private val refreshRunnable = object : Runnable {
        override fun run() {
            refreshNearby()
            refreshMyRequests()
            recoverActiveDonorMatch()
            refreshHandler.postDelayed(this, REFRESH_INTERVAL_MS)
        }
    }

    private val requestLocationPermission = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val granted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) fetchLocationThenLoad() else refreshProfile()
        requestNotificationPermissionIfNeeded()
    }

    private val requestNotificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* no-op either way -- push is a nice-to-have, not a blocker */ }

    private val requestLocationUpdatePermission = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val granted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) persistCurrentLocation() else Toast.makeText(
            this,
            getString(R.string.location_permission_required),
            Toast.LENGTH_LONG
        ).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (!authManager.isSignedIn) {
            startActivity(Intent(this, PhoneAuthActivity::class.java))
            finish()
            return
        }

        applyLightStatusAndNavBars()
        locationHelper = LocationHelper(this)
        prefs = Prefs(this)
        updateLocationAfterLogin = intent.getBooleanExtra(EXTRA_UPDATE_LOCATION_AFTER_LOGIN, false)

        setContent {
            RoktoBondhuTheme {
                RoktoBondhuHome(
                    state = HomeUiState(
                        donorName = donorName,
                        isAvailable = isAvailable,
                        donationCount = donationCount,
                        nearbyRequests = nearbyRequests,
                        myRequests = myRequests,
                        isLoadingNearby = isLoadingNearby,
                        lastReceivedAt = lastReceivedAt,
                        lastDonatedAt = lastDonatedAt
                    ),
                    onToggleAvailability = { toggleAvailability() },
                    onOpenProfile = { startActivity(Intent(this, DonorCardActivity::class.java)) },
                    onUpdateLocation = { updateMyLocation() },
                    onSignOut = { onSignOutClicked() },
                    onPrivacyPolicy = { openPrivacyPolicy() },
                    onDeleteAccount = { confirmDeleteAccount() },
                    onRespond = { request -> onDonateClicked(request) },
                    onViewProof = { request -> openRequestDocument(request) },
                    onOpenPendingRequest = { request -> openPendingRequest(request) },
                    onQuickRequest = { startActivity(Intent(this, CreateRequestActivity::class.java)) },
                    openActiveRequestsInitially = intent.getBooleanExtra(EXTRA_OPEN_ACTIVE_REQUESTS, false),
                    onComingSoon = { showComingSoonToast() },
                    onOpenMyImpact = { startActivity(Intent(this, MyImpactActivity::class.java)) },
                    onOpenCommunityImpact = { startActivity(Intent(this, CommunityImpactActivity::class.java)) },
                    onToggleLanguage = { LocaleManager.toggle(this) }
                )
            }
        }
        recoverActiveDonorMatch()
    }

    override fun onResume() {
        super.onResume()
        MatchSyncBus.subscribe(matchSyncListener)
        syncNotificationToken()
        ensureLocationThenLoad()
        refreshHandler.postDelayed(refreshRunnable, REFRESH_INTERVAL_MS)
    }

    private fun syncNotificationToken() {
        FirebaseMessaging.getInstance().token.addOnSuccessListener { fcmToken ->
            if (fcmToken.isBlank()) return@addOnSuccessListener
            authManager.getIdToken { idToken ->
                if (idToken == null) return@getIdToken
                apiClient.updateFcmToken(idToken, fcmToken) { result ->
                    result.onSuccess { updated -> if (updated) prefs.cachedFcmToken = fcmToken }
                }
            }
        }
    }

    override fun onPause() {
        MatchSyncBus.unsubscribe(matchSyncListener)
        super.onPause()
        refreshHandler.removeCallbacks(refreshRunnable)
    }

    private fun ensureLocationThenLoad() {
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            fetchLocationThenLoad()
            requestNotificationPermissionIfNeeded()
        } else {
            requestLocationPermission.launch(arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ))
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun fetchLocationThenLoad() {
        locationHelper.getCurrentLocation(
            onResult = { lat, lng ->
                currentLat = lat
                currentLng = lng
                prefs.lastKnownLat = lat
                prefs.lastKnownLng = lng
                if (updateLocationAfterLogin) {
                    updateLocationAfterLogin = false
                    persistLocationSilently(lat, lng)
                }
                refreshProfile()
            },
            onError = { refreshProfile() }
        )
    }

    /** Refresh the server-side donor coordinate once after successful login,
     * without showing the manual profile-action progress/toast sequence. */
    private fun persistLocationSilently(lat: Double, lng: Double) {
        FirebaseMessaging.getInstance().token.addOnCompleteListener { fcmTask ->
            val fcmToken = if (fcmTask.isSuccessful) {
                fcmTask.result.orEmpty()
            } else {
                prefs.cachedFcmToken.orEmpty()
            }
            authManager.getIdToken { token ->
                if (token == null) return@getIdToken
                apiClient.updateLocation(token, lat, lng, fcmToken) { result ->
                    result.onSuccess {
                        prefs.cachedFcmToken = fcmToken
                        refreshNearby()
                    }
                }
            }
        }
    }

    private fun refreshProfile() {
        authManager.getIdToken { token ->
            if (token == null) {
                goToSignIn()
                return@getIdToken
            }
            apiClient.getMe(token) { result ->
                result.onSuccess { donor ->
                    donorName = donor.fullName
                    isAvailable = donor.isAvailable
                    donationCount = donor.donationCount
                    refreshNearby()
                    refreshMyRequests()
                    refreshImpactDates()
                }.onFailure { error ->
                    if (error is ApiException && error.httpStatus == 404) {
                        startActivity(Intent(this, RegisterActivity::class.java))
                        finish()
                    }
                }
            }
        }
    }

    /** Restores unfinished donor communication from server state after a cold
     *  app start, process death, or device reboot. Network failures leave the
     *  recovery incomplete so the normal refresh loop retries automatically. */
    private fun recoverActiveDonorMatch() {
        if (activeMatchRecoveryComplete || activeMatchRecoveryInFlight || activeMatchOpened) return
        activeMatchRecoveryInFlight = true
        authManager.getIdToken { token ->
            if (token == null) {
                activeMatchRecoveryInFlight = false
                return@getIdToken
            }
            apiClient.listActiveDonorMatches(token) { result ->
                activeMatchRecoveryInFlight = false
                result.onSuccess { matches ->
                    activeMatchRecoveryComplete = true
                    val match = matches.firstOrNull() ?: return@onSuccess
                    if (activeMatchOpened || isFinishing || isDestroyed) return@onSuccess
                    activeMatchOpened = true
                    startActivity(Intent(this, MatchActivity::class.java).apply {
                        putExtra(MatchActivity.EXTRA_REQUEST_ID, match.id)
                        putExtra(MatchActivity.EXTRA_ROLE, MatchActivity.ROLE_DONOR)
                        putExtra(MatchActivity.EXTRA_HOSPITAL, match.hospitalName)
                    })
                }
                // Failure deliberately keeps recovery incomplete; the 30-second
                // refresh loop retries when connectivity returns.
            }
        }
    }
    private fun refreshNearby() {
        val lat = currentLat ?: prefs.lastKnownLat
        val lng = currentLng ?: prefs.lastKnownLng
        authManager.getIdToken { token ->
            if (token == null) return@getIdToken
            apiClient.listNearby(token, lat, lng, 50.0) { result ->
                result.onSuccess { list ->
                    nearbyRequests = list
                    isLoadingNearby = false
                }.onFailure {
                    isLoadingNearby = false
                }
            }
        }
    }

    private fun refreshMyRequests() {
        authManager.getIdToken { token ->
            if (token == null) return@getIdToken
            apiClient.listMine(token) { result ->
                result.onSuccess { myRequests = it }
            }
        }
    }

    /** Powers the small "Last received / Last donated" ticker on the My
     *  Blood Requests card header -- reuses the report endpoint already
     *  built for the My Impact screen instead of adding new backend work. */
    private fun refreshImpactDates() {
        authManager.getIdToken { token ->
            if (token == null) return@getIdToken
            apiClient.getMyImpactReport(token) { result ->
                result.onSuccess { report ->
                    lastDonatedAt = report.donor.lastDonatedAt
                    lastReceivedAt = report.activity.mostRecentMatchedRequestAt
                }
            }
        }
    }

    private fun openPendingRequest(request: BloodRequest) {
        startActivity(Intent(this, BroadcastStatusActivity::class.java).apply {
            putExtra(BroadcastStatusActivity.EXTRA_REQUEST_ID, request.id)
            putExtra(BroadcastStatusActivity.EXTRA_BLOOD_GROUP, request.bloodGroup)
        })
    }
    private fun toggleAvailability() {
        val newState = !isAvailable
        val lat = currentLat ?: prefs.lastKnownLat
        val lng = currentLng ?: prefs.lastKnownLng
        val fcmToken = prefs.cachedFcmToken.orEmpty()

        authManager.getIdToken { token ->
            if (token == null) return@getIdToken
            apiClient.setAvailability(token, newState, lat, lng, fcmToken) { result ->
                result.onSuccess { donor ->
                    donorName = donor.fullName
                    isAvailable = donor.isAvailable
                }.onFailure { error ->
                    Toast.makeText(this, error.message ?: getString(R.string.availability_update_failed), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun updateMyLocation() {
        val fineGranted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (fineGranted || coarseGranted) {
            persistCurrentLocation()
        } else {
            requestLocationUpdatePermission.launch(arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ))
        }
    }

    private fun persistCurrentLocation() {
        Toast.makeText(this, getString(R.string.updating_location), Toast.LENGTH_SHORT).show()
        locationHelper.getCurrentLocation(
            onResult = { lat, lng ->
                FirebaseMessaging.getInstance().token.addOnCompleteListener { fcmTask ->
                    val fcmToken = if (fcmTask.isSuccessful) {
                        fcmTask.result.orEmpty()
                    } else {
                        prefs.cachedFcmToken.orEmpty()
                    }
                    authManager.getIdToken { token ->
                        if (token == null) {
                            Toast.makeText(this, getString(R.string.session_expired), Toast.LENGTH_LONG).show()
                            return@getIdToken
                        }
                        apiClient.updateLocation(token, lat, lng, fcmToken) { result ->
                            result.onSuccess { donor ->
                                currentLat = lat
                                currentLng = lng
                                prefs.lastKnownLat = lat
                                prefs.lastKnownLng = lng
                                prefs.cachedFcmToken = fcmToken
                                donorName = donor.fullName
                                isAvailable = donor.isAvailable
                                Toast.makeText(this, getString(R.string.location_updated), Toast.LENGTH_LONG).show()
                                refreshNearby()
                            }.onFailure { error ->
                                Toast.makeText(
                                    this,
                                    error.message ?: getString(R.string.location_update_failed),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    }
                }
            },
            onError = {
                Toast.makeText(this, getString(R.string.location_unavailable), Toast.LENGTH_LONG).show()
            }
        )
    }

    private fun openRequestDocument(request: BloodRequest) {
        if (!request.hasRequisitionProof) {
            Toast.makeText(this, getString(R.string.no_request_form), Toast.LENGTH_SHORT).show()
            return
        }
        authManager.getIdToken { token ->
            if (token == null) {
                Toast.makeText(this, getString(R.string.session_expired), Toast.LENGTH_SHORT).show()
                return@getIdToken
            }
            val document = File(cacheDir, "request-proof-${request.id}.bin")
            apiClient.downloadRequestDocument(
                idToken = token,
                requestId = request.id,
                lat = currentLat ?: prefs.lastKnownLat,
                lng = currentLng ?: prefs.lastKnownLng,
                outputProvider = { FileOutputStream(document, false) }
            ) { result ->
                result.onSuccess { mimeType ->
                    startActivity(Intent(this, RequestDocumentViewerActivity::class.java).apply {
                        putExtra(RequestDocumentViewerActivity.EXTRA_PATH, document.absolutePath)
                        putExtra(RequestDocumentViewerActivity.EXTRA_MIME, mimeType)
                    })
                }.onFailure { error ->
                    document.delete()
                    Toast.makeText(this, error.message ?: getString(R.string.open_form_failed), Toast.LENGTH_LONG).show()
                }
            }
        }
    }
    private fun onDonateClicked(request: BloodRequest) {
        val checks = arrayOf(
            getString(R.string.safety_90_days),
            getString(R.string.safety_feeling_well),
            getString(R.string.safety_disclose_health),
            if (request.hasRequisitionProof) getString(R.string.safety_checked_form) else getString(R.string.safety_no_form),
            getString(R.string.safety_hospital_decides)
        )
        val selected = BooleanArray(checks.size)
        lateinit var dialog: androidx.appcompat.app.AlertDialog
        dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.safety_check_title)
            .setMultiChoiceItems(checks, selected) { _, which, checked ->
                selected[which] = checked
                dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE)?.isEnabled = selected.all { it }
            }
            .setNegativeButton(R.string.not_now, null)
            .setPositiveButton(R.string.confirm_respond, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).apply {
                isEnabled = false
                setOnClickListener {
                    if (selected.all { it }) {
                        dialog.dismiss()
                        acceptEligibleRequest(request)
                    }
                }
            }
        }
        dialog.show()
    }

    private fun acceptEligibleRequest(request: BloodRequest) {
        authManager.getIdToken { token ->
            if (token == null) return@getIdToken
            apiClient.acceptRequest(token, request.id, eligibilityConfirmed = true) { result ->
                result.onSuccess { acceptResult ->
                    val intent = Intent(this, MatchActivity::class.java).apply {
                        putExtra(MatchActivity.EXTRA_REQUEST_ID, acceptResult.request.id)
                        putExtra(MatchActivity.EXTRA_ROLE, MatchActivity.ROLE_DONOR)
                        putExtra(MatchActivity.EXTRA_MASKED_NUMBER, acceptResult.contact?.maskedProxyNumber)
                        putExtra(MatchActivity.EXTRA_HOSPITAL, acceptResult.request.hospitalName)
                    }
                    startActivity(intent)
                }.onFailure { error ->
                    Toast.makeText(this, error.message ?: getString(R.string.accept_failed), Toast.LENGTH_LONG).show()
                    refreshNearby()
                    refreshMyRequests()
                }
            }
        }
    }

    private fun goToSignIn() {
        startActivity(Intent(this, PhoneAuthActivity::class.java))
        finish()
    }

    /** Signs out of Firebase entirely so the next launch goes back through
     *  the OTP flow -- lets you switch between test accounts without
     *  clearing app data each time. */
    private fun onSignOutClicked() {
        authManager.signOut()
        prefs.isRegistered = false
        val intent = Intent(this, PhoneAuthActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        startActivity(intent)
        finish()
    }

    private fun openPrivacyPolicy() {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://rokto.scholarpath.au/privacy")))
    }

    private fun confirmDeleteAccount() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.delete_account_title)
            .setMessage(R.string.delete_account_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete_permanently) { _, _ -> deleteAccount() }
            .show()
    }

    private fun deleteAccount() {
        authManager.getIdToken { token ->
            if (token == null) {
                Toast.makeText(this, getString(R.string.session_expired), Toast.LENGTH_LONG).show()
                return@getIdToken
            }
            apiClient.deleteAccount(token) { result ->
                result.onSuccess {
                    authManager.deleteCurrentAccount(
                        onSuccess = { finishDeletedAccountSignOut(null) },
                        onError = { firebaseError -> finishDeletedAccountSignOut(firebaseError) }
                    )
                }.onFailure { error ->
                    Toast.makeText(this, error.message ?: getString(R.string.delete_account_failed), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun finishDeletedAccountSignOut(firebaseError: String?) {
        authManager.signOut()
        prefs.isRegistered = false
        prefs.cachedFcmToken = null
        val message = if (firebaseError == null) {
            getString(R.string.account_deleted)
        } else {
            getString(R.string.account_data_deleted_cleanup, firebaseError)
        }
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        startActivity(Intent(this, PhoneAuthActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        })
        finish()
    }
    private fun showComingSoonToast() {
        Toast.makeText(this, R.string.coming_soon_toast, Toast.LENGTH_SHORT).show()
    }

    /** Every other screen keeps the Midnight Obsidian dark theme (set
     *  globally in Theme.RoktoBondhu), but this screen's redesign uses a
     *  light, minty background -- override just the system bars here so
     *  they don't show up as a jarring dark strip above/below the new UI. */
    private fun applyLightStatusAndNavBars() {
        val lightColor = PaleMint.toArgb()
        window.statusBarColor = lightColor
        window.navigationBarColor = lightColor
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.isAppearanceLightStatusBars = true
        controller.isAppearanceLightNavigationBars = true
    }

    companion object {
        const val EXTRA_OPEN_ACTIVE_REQUESTS = "extra_open_active_requests"
        const val EXTRA_UPDATE_LOCATION_AFTER_LOGIN = "extra_update_location_after_login"
        private const val REFRESH_INTERVAL_MS = 30_000L
    }
}
