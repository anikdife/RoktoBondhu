package com.roktobondhu.app.ui

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.WindowInsetsControllerCompat
import com.roktobondhu.app.BuildConfig
import com.roktobondhu.app.auth.AuthManager
import com.roktobondhu.app.network.ApiClient
import com.roktobondhu.app.ui.reports.CommunityFilterState
import com.roktobondhu.app.ui.reports.CommunityImpactScreen
import com.roktobondhu.app.ui.reports.CommunityImpactUiState
import com.roktobondhu.app.ui.theme.PaleMint
import com.roktobondhu.app.ui.theme.RoktoBondhuTheme

/**
 * Hosts the "Community Impact" report (category 2 of "Impact & Insights",
 * 13 platform-wide reports). Same Compose-hosting pattern as HomeActivity/
 * MyImpactActivity -- plain AppCompatActivity + setContent, existing
 * ApiClient/AuthManager only.
 */
class CommunityImpactActivity : AppCompatActivity() {

    private val authManager = AuthManager()
    private val apiClient by lazy { ApiClient(BuildConfig.API_BASE_URL) }

    private var uiState by mutableStateOf<CommunityImpactUiState>(CommunityImpactUiState.Loading)
    private var filters by mutableStateOf(CommunityFilterState())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyLightStatusAndNavBars()

        setContent {
            RoktoBondhuTheme {
                CommunityImpactScreen(
                    state = uiState,
                    filters = filters,
                    onBack = { finish() },
                    onRefresh = { loadReport() },
                    onFiltersChanged = { updated -> filters = updated; loadReport() }
                )
            }
        }

        loadReport()
    }

    private fun loadReport() {
        uiState = CommunityImpactUiState.Loading
        authManager.getIdToken { token ->
            if (token == null) {
                uiState = CommunityImpactUiState.Error("Session expired — please sign in again")
                return@getIdToken
            }
            apiClient.getCommunityImpactReport(
                idToken = token,
                bloodGroup = filters.bloodGroup,
                available = filters.available,
                status = filters.status
            ) { result ->
                result.onSuccess { report -> uiState = CommunityImpactUiState.Loaded(report) }
                    .onFailure { error -> uiState = CommunityImpactUiState.Error(error.message ?: "Could not load the community impact report") }
            }
        }
    }

    private fun applyLightStatusAndNavBars() {
        val lightColor = PaleMint.toArgb()
        window.statusBarColor = lightColor
        window.navigationBarColor = lightColor
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.isAppearanceLightStatusBars = true
        controller.isAppearanceLightNavigationBars = true
    }
}
