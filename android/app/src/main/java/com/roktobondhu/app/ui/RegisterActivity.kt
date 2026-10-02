package com.roktobondhu.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.firebase.messaging.FirebaseMessaging
import com.roktobondhu.app.BuildConfig
import com.roktobondhu.app.R
import com.roktobondhu.app.auth.AuthManager
import com.roktobondhu.app.databinding.ActivityRegisterBinding
import com.roktobondhu.app.network.ApiClient
import com.roktobondhu.app.util.LocationHelper
import com.roktobondhu.app.util.Prefs
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint

class RegisterActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRegisterBinding
    private val authManager = AuthManager()
    private val apiClient by lazy { ApiClient(BuildConfig.API_BASE_URL) }
    private lateinit var locationHelper: LocationHelper
    private lateinit var prefs: Prefs

    private var selectedBloodGroup: String? = null
    private var currentLat: Double? = null
    private var currentLng: Double? = null

    private val bloodGroupButtons by lazy {
        mapOf(
            "A+" to binding.btnAPos, "A-" to binding.btnANeg,
            "B+" to binding.btnBPos, "B-" to binding.btnBNeg,
            "AB+" to binding.btnABPos, "AB-" to binding.btnABNeg,
            "O+" to binding.btnOPos, "O-" to binding.btnONeg
        )
    }

    private val requestLocationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            fetchLocation()
        } else {
            binding.tvLocationStatus.text = getString(R.string.default_location_adjust)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRegisterBinding.inflate(layoutInflater)
        setContentView(binding.root)

        locationHelper = LocationHelper(this)
        prefs = Prefs(this)
        setupMap()

        bloodGroupButtons.forEach { (group, button) ->
            button.setOnClickListener { selectBloodGroup(group) }
        }
        binding.btnSaveProfile.setOnClickListener { onSaveClicked() }

        ensureLocationPermission()
    }

    override fun onResume() {
        super.onResume()
        binding.mapRegister.onResume()
    }

    override fun onPause() {
        binding.mapRegister.onPause()
        super.onPause()
    }

    /** Free, no-API-key location picker: an osmdroid MapView (OpenStreetMap
     *  tiles) with a fixed center pin drawn in the layout on top of it. The
     *  map pans underneath the pin; whatever coordinate ends up under the
     *  pin -- read from the map's center on every scroll -- becomes
     *  currentLat/currentLng. This starts centered on the GPS fix (or the
     *  last-known/Dhaka fallback) but lets the donor drag to correct it,
     *  instead of silently trusting raw GPS with no visual confirmation. */
    private fun setupMap() {
        val map = binding.mapRegister
        map.setTileSource(TileSourceFactory.MAPNIK)
        map.setMultiTouchControls(true)
        map.minZoomLevel = 4.0
        map.maxZoomLevel = 19.0

        val start = GeoPoint(prefs.lastKnownLat, prefs.lastKnownLng)
        map.controller.setZoom(15.0)
        map.controller.setCenter(start)
        currentLat = start.latitude
        currentLng = start.longitude

        map.addMapListener(object : MapListener {
            override fun onScroll(event: ScrollEvent?): Boolean {
                val center = map.mapCenter
                currentLat = center.latitude
                currentLng = center.longitude
                binding.tvLocationStatus.text = getString(R.string.location_set_adjust)
                return true
            }

            override fun onZoom(event: ZoomEvent?): Boolean = false
        })
    }

    private fun selectBloodGroup(group: String) {
        selectedBloodGroup = group
        bloodGroupButtons.forEach { (g, button) ->
            val selected = g == group
            button.backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(this, if (selected) R.color.crimson_vitality else android.R.color.transparent)
            )
            button.setTextColor(
                ContextCompat.getColor(this, if (selected) R.color.white else R.color.text_primary_on_dark)
            )
        }
    }

    private fun ensureLocationPermission() {
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            fetchLocation()
        } else {
            requestLocationPermission.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    private fun fetchLocation() {
        binding.tvLocationStatus.text = getString(R.string.locating)
        locationHelper.getCurrentLocation(
            onResult = { lat, lng ->
                currentLat = lat
                currentLng = lng
                binding.tvLocationStatus.text = getString(R.string.location_captured_adjust)
                binding.mapRegister.controller.animateTo(GeoPoint(lat, lng))
            },
            onError = {
                binding.tvLocationStatus.text = getString(R.string.location_failed_adjust)
            }
        )
    }

    private fun onSaveClicked() {
        val fullName = binding.etFullName.text?.toString()?.trim().orEmpty()
        val bloodGroup = selectedBloodGroup

        if (fullName.isEmpty()) {
            showError(getString(R.string.enter_full_name))
            return
        }
        if (bloodGroup == null) {
            showError(getString(R.string.select_blood_group_error))
            return
        }

        val lat = currentLat ?: prefs.lastKnownLat
        val lng = currentLng ?: prefs.lastKnownLng

        setLoading(true)
        authManager.getIdToken { token ->
            if (token == null) {
                setLoading(false)
                showError(getString(R.string.session_expired))
                return@getIdToken
            }
            FirebaseMessaging.getInstance().token.addOnCompleteListener { fcmTask ->
                val fcmToken = if (fcmTask.isSuccessful) fcmTask.result.orEmpty() else prefs.cachedFcmToken.orEmpty()
                apiClient.register(token, fullName, bloodGroup, lat, lng, fcmToken) { result ->
                    setLoading(false)
                    result.onSuccess {
                        prefs.isRegistered = true
                        prefs.lastKnownLat = lat
                        prefs.lastKnownLng = lng
                        prefs.cachedFcmToken = fcmToken
                        startActivity(Intent(this, HomeActivity::class.java))
                        finish()
                    }.onFailure { error ->
                        showError(error.message ?: getString(R.string.profile_save_failed))
                    }
                }
            }
        }
    }

    private fun setLoading(loading: Boolean) {
        binding.progressBar.visibility = if (loading) View.VISIBLE else View.GONE
        binding.btnSaveProfile.isEnabled = !loading
    }

    private fun showError(message: String) {
        binding.tvError.text = message
        binding.tvError.visibility = View.VISIBLE
    }
}
