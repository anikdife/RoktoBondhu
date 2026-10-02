package com.roktobondhu.app.ui

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.tabs.TabLayout
import com.roktobondhu.app.BuildConfig
import com.roktobondhu.app.R
import com.roktobondhu.app.auth.AuthManager
import com.roktobondhu.app.databinding.ActivityCreateRequestBinding
import com.roktobondhu.app.model.ApiException
import com.roktobondhu.app.model.FacilityAreaSuggestion
import com.roktobondhu.app.model.FacilitySuggestion
import com.roktobondhu.app.network.ApiClient
import com.roktobondhu.app.util.LocationHelper
import com.roktobondhu.app.util.Prefs
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint

/** Premium three-step emergency request flow:
 *  1) person + blood details, 2) one explicit location strategy, 3) review.
 *  Every location strategy resolves to a visible OSM pin before submission. */
class CreateRequestActivity : AppCompatActivity() {

    private enum class LocationMode { GPS_NEAR_HOSPITAL, HOSPITAL_DIRECTORY, ADMIN_AREA }

    private lateinit var binding: ActivityCreateRequestBinding
    private val authManager = AuthManager()
    private val apiClient by lazy { ApiClient(BuildConfig.API_BASE_URL) }
    private lateinit var locationHelper: LocationHelper
    private lateinit var prefs: Prefs

    private var forSelf = true
    private var selfBloodGroup: String? = null
    private var patientBloodGroup: String? = null
    private var locationMode = LocationMode.HOSPITAL_DIRECTORY
    private var currentLat: Double? = null
    private var currentLng: Double? = null
    private var uploadedDocumentRef: String? = null
    private var selectedFacilityId: String? = null
    private var selectedArea: FacilityAreaSuggestion? = null
    private var locationSource = "facility_database"
    private var locationPrecision = "exact"
    private var locationLabel = ""
    private var unlistedAddress = ""
    private var unlistedDivision = ""
    private var unlistedDistrict = ""
    private var unlistedUpazila = ""
    private var unlistedThana = ""
    private var locationProvider = ""
    private var providerReference = ""
    private var locationFinalized = false
    private var isProgrammaticMapMove = false

    private val searchHandler = Handler(Looper.getMainLooper())
    private var hospitalSearchGeneration = 0
    private var areaSearchGeneration = 0
    private var suppressHospitalWatcher = false
    private var suppressAreaWatcher = false
    private var pendingAreaLocationFallback = false
    private var areaLocationFallbackAccepted = false
    private val hospitalSuggestions = mutableListOf<FacilitySuggestion>()
    private val areaSuggestions = mutableListOf<FacilityAreaSuggestion>()
    private lateinit var hospitalAdapter: HospitalSuggestionAdapter
    private lateinit var areaAdapter: AreaSuggestionAdapter
    private val pulseAnimators = mutableListOf<ObjectAnimator>()

    private val bloodGroupButtons by lazy {
        mapOf(
            "A+" to binding.btnReqAPos, "A-" to binding.btnReqANeg,
            "B+" to binding.btnReqBPos, "B-" to binding.btnReqBNeg,
            "AB+" to binding.btnReqABPos, "AB-" to binding.btnReqABNeg,
            "O+" to binding.btnReqOPos, "O-" to binding.btnReqONeg
        )
    }

    private val documentPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) uploadSelectedDocument(uri)
    }

    private val locationPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val granted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            if (pendingAreaLocationFallback) captureRequesterLocationFallback() else captureGpsLocation()
        } else {
            pendingAreaLocationFallback = false
            binding.tvLocationStatusReq.text = getString(R.string.location_permission_option)
            showError(getString(R.string.allow_location_or_choose))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCreateRequestBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applySystemBarInsets()
        locationHelper = LocationHelper(this)
        prefs = Prefs(this)

        setupMap()
        setupTabs()
        setupPersonChoice()
        setupBloodGroups()
        setupLocationModes()
        setupHospitalSearch()
        setupAreaSearch()
        loadMyProfile()

        binding.btnPickRequestForm.setOnClickListener {
            documentPicker.launch(arrayOf("application/pdf", "image/jpeg", "image/png"))
        }
        binding.btnStep1Next.setOnClickListener { continueFromDetails() }
        binding.btnStep2Next.setOnClickListener { continueFromLocation() }
        binding.btnOpenSelectedLocation.setOnClickListener { openSelectedLocationInGoogleMaps() }
        binding.btnBroadcastNow.setOnClickListener { broadcastRequest() }
        binding.btnGoHome.setOnClickListener {
            startActivity(Intent(this, HomeActivity::class.java))
            finish()
        }
        updatePersonUi()
        updateLocationModeUi()
        updateMapReviewButton()
    }

    /** Android 15+ enforces edge-to-edge drawing. Keep the request header
     * below the status bar and the final controls above gesture navigation. */
    private fun applySystemBarInsets() {
        val initialLeft = binding.root.paddingLeft
        val initialTop = binding.root.paddingTop
        val initialRight = binding.root.paddingRight
        val initialBottom = binding.root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(
                initialLeft + bars.left,
                initialTop + bars.top,
                initialRight + bars.right,
                initialBottom + bars.bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(binding.root)
    }

    override fun onResume() {
        super.onResume()
        binding.mapRequest.onResume()
    }

    override fun onPause() {
        binding.mapRequest.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        searchHandler.removeCallbacksAndMessages(null)
        pulseAnimators.forEach { it.cancel() }
        super.onDestroy()
    }

    private fun setupTabs() {
        listOf(R.string.step_details, R.string.step_location, R.string.step_review).forEach { titleRes ->
            binding.tabRequestSteps.addTab(binding.tabRequestSteps.newTab().setText(titleRes))
        }
        binding.tabRequestSteps.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) = showStep(tab.position)
            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })
        showStep(0)
    }

    private fun showStep(step: Int) {
        binding.groupStep1.visibility = if (step == 0) View.VISIBLE else View.GONE
        binding.groupStep2.visibility = if (step == 1) View.VISIBLE else View.GONE
        binding.groupStep3.visibility = if (step == 2) View.VISIBLE else View.GONE
        binding.tvStepIndicator.text = getString(R.string.step_of_three_fmt, step + 1)
        if (step == 2) populateSummary()
        clearError()
    }

    private fun setupPersonChoice() {
        binding.radioWho.setOnCheckedChangeListener { _, checkedId ->
            forSelf = checkedId == R.id.rbForMyself
            updatePersonUi()
        }
    }

    private fun updatePersonUi() {
        binding.cardSelfBloodGroup.visibility = if (forSelf) View.VISIBLE else View.GONE
        binding.layoutSomeoneElse.visibility = if (forSelf) View.GONE else View.VISIBLE
        if (forSelf) {
            binding.tvSelfBloodGroup.text = selfBloodGroup ?: "--"
        } else {
            patientBloodGroup?.let(::paintBloodGroupSelection) ?: paintBloodGroupSelection(null)
        }
    }

    private fun loadMyProfile() {
        authManager.getIdToken { token ->
            if (token == null) return@getIdToken
            apiClient.getMe(token) { result ->
                result.onSuccess { donor ->
                    selfBloodGroup = donor.bloodGroup
                    binding.tvSelfBloodGroup.text = donor.bloodGroup
                }
            }
        }
    }

    private fun setupBloodGroups() {
        bloodGroupButtons.forEach { (group, button) ->
            button.setOnClickListener {
                patientBloodGroup = group
                paintBloodGroupSelection(group)
            }
        }
    }

    private fun paintBloodGroupSelection(selectedGroup: String?) {
        bloodGroupButtons.forEach { (group, button) ->
            val selected = group == selectedGroup
            button.backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(this, if (selected) R.color.crimson_vitality else android.R.color.transparent)
            )
            button.setTextColor(ContextCompat.getColor(this, if (selected) R.color.white else R.color.text_primary_on_dark))
            button.strokeColor = ColorStateList.valueOf(
                ContextCompat.getColor(this, if (selected) R.color.crimson_vitality else R.color.divider)
            )
        }
    }

    private fun effectiveBloodGroup(): String? = if (forSelf) selfBloodGroup else patientBloodGroup

    private fun continueFromDetails() {
        val bags = binding.etBagsNeeded.text?.toString()?.toIntOrNull()
        when {
            forSelf && selfBloodGroup == null -> showError(getString(R.string.saved_group_missing))
            !forSelf && binding.etPatientName.text?.toString()?.trim().isNullOrEmpty() -> showError(getString(R.string.enter_patient_name))
            !forSelf && binding.etAttendantPhone.text?.toString()?.trim().isNullOrEmpty() -> showError(getString(R.string.enter_hospital_contact))
            !forSelf && patientBloodGroup == null -> showError(getString(R.string.select_patient_group))
            bags == null || bags !in 1..20 -> showError(getString(R.string.bag_count_error))
            else -> binding.tabRequestSteps.getTabAt(1)?.select()
        }
    }

    private fun setupLocationModes() {
        binding.radioLocationMode.setOnCheckedChangeListener { _, checkedId ->
            locationMode = when (checkedId) {
                R.id.rbUseMyLocation -> LocationMode.GPS_NEAR_HOSPITAL
                R.id.rbNoLocation -> LocationMode.ADMIN_AREA
                else -> LocationMode.HOSPITAL_DIRECTORY
            }
            // A location strategy change starts with clean inputs so stale
            // hospital/area text can never be submitted accidentally.
            resetLocationSelection(clearHospital = true)
            updateLocationModeUi()
            if (locationMode == LocationMode.GPS_NEAR_HOSPITAL) ensureLocationPermission()
        }
    }

    private fun updateLocationModeUi() {
        val directory = locationMode == LocationMode.HOSPITAL_DIRECTORY
        val area = locationMode == LocationMode.ADMIN_AREA
        binding.tilAreaName.visibility = if (area) View.VISIBLE else View.GONE
        binding.tilHospitalName.isEndIconVisible = directory
        binding.tvHospitalSearchStatus.visibility = View.GONE
        binding.tvLocationModeHelp.text = when (locationMode) {
            LocationMode.GPS_NEAR_HOSPITAL -> getString(R.string.gps_method_help)
            LocationMode.HOSPITAL_DIRECTORY -> getString(R.string.hospital_method_help)
            LocationMode.ADMIN_AREA -> getString(R.string.area_method_help)
        }
        if (area) binding.etAreaName.requestFocus()
    }

    private fun setupHospitalSearch() {
        hospitalAdapter = HospitalSuggestionAdapter(this)
        binding.etHospitalName.setAdapter(hospitalAdapter)
        binding.etHospitalName.setOnItemClickListener { _, _, position, _ ->
            if (locationMode != LocationMode.HOSPITAL_DIRECTORY) return@setOnItemClickListener
            hospitalSuggestions.getOrNull(position)?.let(::selectHospital)
        }
        binding.etHospitalName.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (suppressHospitalWatcher || locationMode != LocationMode.HOSPITAL_DIRECTORY) return
                selectedFacilityId = null
                locationFinalized = false
                updateMapReviewButton()
                val query = s?.toString()?.trim().orEmpty()
                val generation = ++hospitalSearchGeneration
                searchHandler.removeCallbacksAndMessages(HOSPITAL_SEARCH_TOKEN)
                if (query.length < 3) {
                    hospitalSuggestions.clear()
                    hospitalAdapter.clearItems()
                    binding.tvHospitalSearchStatus.visibility = View.GONE
                    return
                }
                binding.tvHospitalSearchStatus.visibility = View.VISIBLE
                binding.tvHospitalSearchStatus.text = getString(R.string.searching_verified_hospitals)
                searchHandler.postAtTime({ searchHospitals(query, generation) }, HOSPITAL_SEARCH_TOKEN, android.os.SystemClock.uptimeMillis() + 500L)
            }
        })
    }

    private fun searchHospitals(query: String, generation: Int) {
        authManager.getIdToken { token ->
            if (token == null || generation != hospitalSearchGeneration) return@getIdToken
            apiClient.searchFacilities(token, query) { result ->
                if (generation != hospitalSearchGeneration) return@searchFacilities
                result.onSuccess { items ->
                    hospitalSuggestions.clear()
                    hospitalSuggestions.addAll(items)
                    hospitalAdapter.replaceAll(items)
                    binding.tvHospitalSearchStatus.text = if (items.isEmpty()) {
                        getString(R.string.no_verified_hospital)
                    } else {
                        getString(R.string.verified_results_fmt, items.size)
                    }
                    if (items.isNotEmpty() && binding.etHospitalName.hasFocus()) binding.etHospitalName.showDropDown()
                }.onFailure { binding.tvHospitalSearchStatus.text = getString(R.string.hospital_search_unavailable) }
            }
        }
    }

    private fun selectHospital(item: FacilitySuggestion) {
        if (item.latitude == null || item.longitude == null) {
            showError(getString(R.string.hospital_no_verified_pin))
            return
        }
        suppressHospitalWatcher = true
        binding.etHospitalName.setText(item.displayName, false)
        suppressHospitalWatcher = false
        selectedFacilityId = item.id
        selectedArea = null
        locationSource = "facility_database"
        locationPrecision = "exact"
        locationLabel = item.locationLabel
        locationProvider = "facility_database"
        providerReference = item.id
        finalizeLocation(item.latitude, item.longitude, getString(R.string.exact_hospital_pin_fmt, item.displayName), item.displayName, exact = true)
        binding.tvHospitalSearchStatus.text = getString(R.string.verified_hospital_selected)
    }

    private fun setupAreaSearch() {
        areaAdapter = AreaSuggestionAdapter(this)
        binding.etAreaName.setAdapter(areaAdapter)
        binding.etAreaName.setOnItemClickListener { parent, _, position, _ ->
            (parent.getItemAtPosition(position) as? FacilityAreaSuggestion)?.let(::selectArea)
        }
        binding.etAreaName.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (suppressAreaWatcher || locationMode != LocationMode.ADMIN_AREA) return
                selectedArea = null
                areaLocationFallbackAccepted = false
                locationFinalized = false
                updateMapReviewButton()
                val query = s?.toString()?.trim().orEmpty()
                val generation = ++areaSearchGeneration
                searchHandler.removeCallbacksAndMessages(AREA_SEARCH_TOKEN)
                if (query.length < 2) {
                    areaSuggestions.clear()
                    areaAdapter.clearItems()
                    binding.tilAreaName.helperText = getString(R.string.type_two_characters)
                    return
                }
                binding.tilAreaName.helperText = getString(R.string.searching_areas)
                searchHandler.postAtTime({ searchAreas(query, generation) }, AREA_SEARCH_TOKEN, android.os.SystemClock.uptimeMillis() + 400L)
            }
        })
    }

    private fun searchAreas(query: String, generation: Int) {
        authManager.getIdToken { token ->
            if (token == null || generation != areaSearchGeneration) return@getIdToken
            apiClient.searchFacilityAreas(token, query) { result ->
                if (generation != areaSearchGeneration) return@searchFacilityAreas
                result.onSuccess { items ->
                    areaSuggestions.clear()
                    areaSuggestions.addAll(items)
                    areaAdapter.replaceAll(items)
                    binding.tilAreaName.helperText = if (items.isEmpty()) {
                        getString(R.string.no_matching_area)
                    } else {
                        getString(R.string.area_suggestions_fmt, items.size)
                    }
                    if (items.isNotEmpty()) {
                        binding.etAreaName.postDelayed({
                            if (generation == areaSearchGeneration && binding.etAreaName.hasFocus()) {
                                binding.etAreaName.showDropDown()
                            }
                        }, 100L)
                    }
                }.onFailure {
                    binding.tilAreaName.helperText = getString(R.string.area_suggestions_unavailable)
                    showError(getString(R.string.area_suggestions_try_again))
                }
            }
        }
    }

    private fun selectArea(item: FacilityAreaSuggestion) {
        suppressAreaWatcher = true
        binding.etAreaName.setText(item.label, false)
        suppressAreaWatcher = false
        selectedArea = item
        areaLocationFallbackAccepted = false
        selectedFacilityId = null
        locationSource = "administrative_area_approximation"
        locationPrecision = "approximate"
        locationLabel = "${item.label} · approximate pin using ${item.representativeHospital}"
        unlistedDistrict = item.district
        unlistedUpazila = item.upazila
        unlistedThana = item.thana
        locationProvider = "facility_database_area"
        providerReference = item.representativeFacilityId
        finalizeLocation(item.latitude, item.longitude, getString(R.string.approximate_area_pin_fmt, item.label), item.label, exact = false)
    }

    private fun ensureLocationPermission() {
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (fine || coarse) captureGpsLocation() else locationPermission.launch(
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        )
    }

    private fun captureGpsLocation() {
        binding.tvLocationStatusReq.text = getString(R.string.getting_precise_gps)
        locationHelper.getCurrentLocation(
            onResult = { lat, lng ->
                selectedFacilityId = null
                selectedArea = null
                locationSource = "device_gps_confirmed"
                locationPrecision = "nearby"
                locationLabel = getString(R.string.requester_near_hospital)
                locationProvider = "device_gps"
                providerReference = ""
                finalizeLocation(lat, lng, getString(R.string.current_gps_near_hospital), getString(R.string.your_current_location), exact = true)
            },
            onError = {
                binding.tvLocationStatusReq.text = getString(R.string.gps_unavailable)
                showError(getString(R.string.gps_try_alternative))
            }
        )
    }

    private fun confirmRequesterLocationFallback() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.no_area_selected)
            .setMessage(R.string.no_area_selected_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok) { _, _ -> useRequesterLocationFallback() }
            .show()
    }

    private fun useRequesterLocationFallback() {
        pendingAreaLocationFallback = true
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (fine || coarse) {
            captureRequesterLocationFallback()
        } else {
            locationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }

    private fun captureRequesterLocationFallback() {
        pendingAreaLocationFallback = false
        binding.tvLocationStatusReq.text = getString(R.string.getting_requester_location)
        locationHelper.getCurrentLocation(
            onResult = { lat, lng ->
                areaLocationFallbackAccepted = true
                selectedFacilityId = null
                selectedArea = null
                locationSource = "device_gps_confirmed"
                locationPrecision = "nearby"
                locationLabel = getString(R.string.requester_location_for_patient)
                locationProvider = "device_gps"
                providerReference = ""
                finalizeLocation(lat, lng, getString(R.string.requester_location_used), getString(R.string.requester_current_location), exact = true)
                finishLocationStepIfValid()
            },
            onError = {
                binding.tvLocationStatusReq.text = getString(R.string.gps_unavailable)
                showError(getString(R.string.could_not_get_location))
            }
        )
    }

    private fun setupMap() {
        binding.mapRequest.setTileSource(TileSourceFactory.MAPNIK)
        binding.mapRequest.setMultiTouchControls(true)
        binding.mapRequest.minZoomLevel = 4.0
        binding.mapRequest.maxZoomLevel = 19.0
        val start = GeoPoint(prefs.lastKnownLat, prefs.lastKnownLng)
        binding.mapRequest.controller.setZoom(12.0)
        binding.mapRequest.controller.setCenter(start)
        binding.mapRequest.addMapListener(object : MapListener {
            override fun onScroll(event: ScrollEvent?): Boolean {
                if (isProgrammaticMapMove) return true
                val center = binding.mapRequest.mapCenter
                currentLat = center.latitude
                currentLng = center.longitude
                locationFinalized = true
                selectedFacilityId = null
                selectedArea = null
                locationSource = "manual_map_pin"
                locationPrecision = "approximate"
        locationLabel = getString(R.string.map_pin_adjusted)
                locationProvider = "manual"
                providerReference = ""
        binding.tvLocationStatusReq.text = getString(R.string.map_pin_adjusted)
                binding.cardExactFacilityLocation.visibility = View.VISIBLE
        binding.tvExactFacilityName.text = getString(R.string.custom_map_pin)
                stopPulse()
                updateMapReviewButton()
                return true
            }
            override fun onZoom(event: ZoomEvent?): Boolean = false
        })
    }

    private fun finalizeLocation(lat: Double, lng: Double, status: String, label: String, exact: Boolean) {
        currentLat = lat
        currentLng = lng
        locationFinalized = true
        binding.tvLocationStatusReq.text = status
        binding.cardExactFacilityLocation.visibility = View.VISIBLE
        binding.tvExactFacilityName.text = label
        if (exact) startPulse() else stopPulse()
        isProgrammaticMapMove = true
        binding.mapRequest.controller.animateTo(GeoPoint(lat, lng), if (exact) 17.0 else 13.0, 850L)
        searchHandler.postDelayed({ isProgrammaticMapMove = false }, 1000L)
        updateMapReviewButton()
        clearError()
    }

    private fun startPulse() {
        stopPulse()
        binding.viewExactPulseOuter.visibility = View.VISIBLE
        binding.viewExactPulseInner.visibility = View.VISIBLE
        listOf(binding.viewExactPulseInner to 0L, binding.viewExactPulseOuter to 260L).forEach { (view, delay) ->
            ObjectAnimator.ofPropertyValuesHolder(
                view,
                PropertyValuesHolder.ofFloat(View.SCALE_X, .72f, 1.34f),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, .72f, 1.34f),
                PropertyValuesHolder.ofFloat(View.ALPHA, .85f, .08f)
            ).apply {
                duration = 1450L
                startDelay = delay
                repeatCount = ValueAnimator.INFINITE
                interpolator = AccelerateDecelerateInterpolator()
                start()
                pulseAnimators += this
            }
        }
    }

    private fun stopPulse() {
        pulseAnimators.forEach { it.cancel() }
        pulseAnimators.clear()
        binding.viewExactPulseOuter.visibility = View.GONE
        binding.viewExactPulseInner.visibility = View.GONE
    }

    private fun resetLocationSelection(clearHospital: Boolean) {
        currentLat = null
        currentLng = null
        locationFinalized = false
        selectedFacilityId = null
        selectedArea = null
        areaLocationFallbackAccepted = false
        if (clearHospital) {
            suppressHospitalWatcher = true
            binding.etHospitalName.setText("", false)
            suppressHospitalWatcher = false
        }
        suppressAreaWatcher = true
        binding.etAreaName.setText("", false)
        suppressAreaWatcher = false
        hospitalSuggestions.clear()
        hospitalAdapter.clearItems()
        areaSuggestions.clear()
        areaAdapter.clearItems()
        binding.cardExactFacilityLocation.visibility = View.GONE
        binding.tvLocationStatusReq.text = getString(R.string.choose_location_method)
        stopPulse()
        updateMapReviewButton()
    }

    private fun updateMapReviewButton() {
        binding.btnOpenSelectedLocation.isEnabled = locationFinalized && currentLat != null && currentLng != null
        binding.btnOpenSelectedLocation.alpha = if (binding.btnOpenSelectedLocation.isEnabled) 1f else .42f
        binding.btnOpenSelectedLocation.text = if (locationPrecision == "approximate") {
            getString(R.string.review_approximate_pin)
        } else {
            getString(R.string.open_pin_maps)
        }
    }

    private fun openSelectedLocationInGoogleMaps() {
        val lat = currentLat ?: return
        val lng = currentLng ?: return
        val hospital = binding.etHospitalName.text?.toString()?.trim().orEmpty()
        val query = Uri.encode("$lat,$lng ($hospital)")
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:$lat,$lng?q=$query")).apply {
                setPackage("com.google.android.apps.maps")
            })
        } catch (_: ActivityNotFoundException) {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/search/?api=1&query=$lat,$lng")))
        }
    }

    private fun continueFromLocation() {
        if (locationMode == LocationMode.ADMIN_AREA && selectedArea == null && !areaLocationFallbackAccepted) {
            confirmRequesterLocationFallback()
            return
        }
        finishLocationStepIfValid()
    }

    private fun finishLocationStepIfValid() {
        val hospital = binding.etHospitalName.text?.toString()?.trim().orEmpty()
        when {
            hospital.length < 3 -> showError(getString(R.string.enter_hospital_name))
            locationMode == LocationMode.HOSPITAL_DIRECTORY && selectedFacilityId == null -> showError(getString(R.string.select_verified_hospital))
            !locationFinalized || currentLat == null || currentLng == null -> showError(getString(R.string.set_review_location))
            else -> binding.tabRequestSteps.getTabAt(2)?.select()
        }
    }

    private fun populateSummary() {
        val group = effectiveBloodGroup() ?: "--"
        val bags = binding.etBagsNeeded.text?.toString()?.toIntOrNull() ?: 1
        binding.tvSummaryBloodGroup.text = group
        binding.tvSummaryBags.text = getString(R.string.bags_needed_fmt, bags)
        if (forSelf) {
            binding.tvSummaryWho.text = getString(R.string.myself_saved_group)
            binding.tvSummaryAttendantLabel.visibility = View.GONE
            binding.tvSummaryAttendant.visibility = View.GONE
        } else {
            binding.tvSummaryWho.text = binding.etPatientName.text?.toString()?.trim().orEmpty()
            binding.tvSummaryAttendantLabel.visibility = View.VISIBLE
            binding.tvSummaryAttendant.visibility = View.VISIBLE
            binding.tvSummaryAttendant.text = binding.etAttendantPhone.text?.toString()?.trim().orEmpty()
        }
        binding.tvSummaryHospital.text = binding.etHospitalName.text?.toString()?.trim().orEmpty()
        binding.tvSummaryLocation.text = "$locationLabel\n${"%.5f".format(currentLat)}, ${"%.5f".format(currentLng)}"
    }

    private fun uploadSelectedDocument(uri: Uri) {
        val metadata = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (!cursor.moveToFirst()) null else {
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                    val name = if (nameIndex >= 0) cursor.getString(nameIndex) else "request-document"
                    val size = if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) cursor.getLong(sizeIndex) else -1L
                    name to size
                }
            } ?: ("request-document" to -1L)
        if (metadata.second > 10L * 1024L * 1024L) {
            binding.tvRequestFormStatus.text = getString(R.string.file_too_large)
            binding.tvRequestFormStatus.setTextColor(ContextCompat.getColor(this, R.color.emergency_amber))
            return
        }
        uploadedDocumentRef = null
        binding.btnPickRequestForm.isEnabled = false
        binding.tvRequestFormStatus.text = getString(R.string.uploading_file_fmt, metadata.first)
        authManager.getIdToken { token ->
            if (token == null) {
                binding.btnPickRequestForm.isEnabled = true
                binding.tvRequestFormStatus.text = getString(R.string.session_expired)
                return@getIdToken
            }
            apiClient.uploadRequestDocument(
                idToken = token,
                fileName = metadata.first,
                mimeType = contentResolver.getType(uri) ?: "application/octet-stream",
                streamProvider = { contentResolver.openInputStream(uri) }
            ) { result ->
                binding.btnPickRequestForm.isEnabled = true
                result.onSuccess { documentRef ->
                    uploadedDocumentRef = documentRef
                    binding.tvRequestFormStatus.text = getString(R.string.file_uploaded_fmt, metadata.first)
                    binding.tvRequestFormStatus.setTextColor(ContextCompat.getColor(this, R.color.bio_green))
                    binding.btnPickRequestForm.text = getString(R.string.replace_request_form)
                }.onFailure { error ->
                    binding.tvRequestFormStatus.text = error.message ?: getString(R.string.upload_failed)
                    binding.tvRequestFormStatus.setTextColor(ContextCompat.getColor(this, R.color.emergency_amber))
                }
            }
        }
    }

    private fun broadcastRequest() {
        val bloodGroup = effectiveBloodGroup() ?: return showError(getString(R.string.blood_group_missing))
        val hospitalName = binding.etHospitalName.text?.toString()?.trim().orEmpty()
        val lat = currentLat ?: return showError(getString(R.string.location_missing))
        val lng = currentLng ?: return showError(getString(R.string.location_missing))
        val bags = binding.etBagsNeeded.text?.toString()?.toIntOrNull() ?: 1
        val patientName = if (forSelf) null else binding.etPatientName.text?.toString()?.trim()
        val attendantPhone = if (forSelf) null else binding.etAttendantPhone.text?.toString()?.trim()
        setLoading(true)
        authManager.getIdToken { token ->
            if (token == null) {
                setLoading(false)
                showError(getString(R.string.session_expired_sign_in))
                return@getIdToken
            }
            apiClient.createRequest(
                token, forSelf, patientName, attendantPhone, hospitalName, bloodGroup, bags,
                uploadedDocumentRef, lat, lng, selectedFacilityId, locationSource, locationPrecision,
                locationLabel, unlistedAddress, unlistedDivision, unlistedDistrict, unlistedUpazila,
                unlistedThana, locationProvider, providerReference
            ) { result ->
                setLoading(false)
                result.onSuccess { request ->
                    startActivity(Intent(this, BroadcastStatusActivity::class.java).apply {
                        putExtra(BroadcastStatusActivity.EXTRA_REQUEST_ID, request.id)
                        putExtra(BroadcastStatusActivity.EXTRA_BLOOD_GROUP, request.bloodGroup)
                    })
                    finish()
                }.onFailure { error ->
                    if (error is ApiException && error.httpStatus == 409) showActiveRequestLimitDialog()
                    else showError(error.message ?: getString(R.string.broadcast_failed))
                }
            }
        }
    }

    private fun showActiveRequestLimitDialog() {
        MaterialAlertDialogBuilder(this)
            .setTitle("2 active requests already")
            .setMessage(R.string.active_request_exists)
            .setPositiveButton(R.string.manage_requests) { _, _ ->
                startActivity(Intent(this, HomeActivity::class.java).apply {
                    putExtra(HomeActivity.EXTRA_OPEN_ACTIVE_REQUESTS, true)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                })
                finish()
            }
            .setNegativeButton(R.string.go_back, null)
            .show()
    }

    private fun setLoading(loading: Boolean) {
        binding.progressBar.visibility = if (loading) View.VISIBLE else View.GONE
        binding.btnBroadcastNow.isEnabled = !loading
        binding.btnStep1Next.isEnabled = !loading
        binding.btnStep2Next.isEnabled = !loading
    }

    private fun showError(message: String) {
        binding.tvError.text = message
        binding.tvError.visibility = View.VISIBLE
    }

    private fun clearError() {
        binding.tvError.visibility = View.GONE
    }

    companion object {
        private val HOSPITAL_SEARCH_TOKEN = Any()
        private val AREA_SEARCH_TOKEN = Any()
    }
}
