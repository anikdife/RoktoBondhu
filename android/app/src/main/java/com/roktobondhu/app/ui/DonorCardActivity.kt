package com.roktobondhu.app.ui

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowInsetsControllerCompat
import com.roktobondhu.app.BuildConfig
import com.roktobondhu.app.R
import com.roktobondhu.app.auth.AuthManager
import com.roktobondhu.app.databinding.ActivityDonorCardBinding
import com.roktobondhu.app.model.Donor
import com.roktobondhu.app.network.ApiClient

/** Screen 5 -- "Digital Donor Identity Card". No QR-code library is
 *  wired in for the MVP (that's a real dependency for a decorative
 *  feature) -- add one later if you want scannable verification at
 *  donation camps. */
class DonorCardActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDonorCardBinding
    private val authManager = AuthManager()
    private val apiClient by lazy { ApiClient(BuildConfig.API_BASE_URL) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDonorCardBinding.inflate(layoutInflater)
        setContentView(binding.root)

        applyLightStatusAndNavBars()

        loadDonorCard()
    }

    /** The app-wide theme sets a dark status/nav bar (Theme.RoktoBondhu),
     *  but this screen's light green-to-white gradient redesign needs
     *  light system bars -- otherwise a dark strip sits on top of the
     *  background at the very top/bottom edges instead of it reading as
     *  edge-to-edge. Same technique HomeActivity already uses for its
     *  own light redesign. The status bar is tinted to match the pale
     *  green top of the page gradient rather than pure white, so the
     *  seam is invisible. */
    private fun applyLightStatusAndNavBars() {
        val pageBackground = android.graphics.Color.parseColor("#C63F78")
        window.statusBarColor = pageBackground
        window.navigationBarColor = pageBackground
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
    }

    private fun loadDonorCard() {
        authManager.getIdToken { token ->
            if (token == null) return@getIdToken
            apiClient.getMe(token) { result ->
                result.onSuccess { donor -> bindDonor(donor) }
            }
        }
    }

    private fun bindDonor(donor: Donor) {
        binding.tvDonorName.text = donor.fullName
        binding.tvDonorBloodGroup.text = donor.bloodGroup
        binding.tvDonorLevel.text = getString(R.string.donor_level_fmt, levelFor(donor.donationCount))
        binding.tvDonatedCount.text = getString(R.string.donated_times_fmt, donor.donationCount)
        binding.tvSavedLives.text = getString(R.string.saved_lives_fmt, donor.donationCount)
        binding.tvCooldownStatus.text = if (donor.cooldownDaysRemaining > 0) {
            getString(R.string.next_eligible_fmt, donor.cooldownDaysRemaining)
        } else {
            getString(R.string.eligible_now)
        }
    }

    private fun levelFor(donationCount: Int): String = when {
        donationCount >= 15 -> getString(R.string.level_gold)
        donationCount >= 5 -> getString(R.string.level_silver)
        else -> getString(R.string.level_bronze)
    }

}
