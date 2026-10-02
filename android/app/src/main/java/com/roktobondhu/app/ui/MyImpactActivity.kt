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
import com.roktobondhu.app.ui.reports.MyImpactScreen
import com.roktobondhu.app.ui.reports.MyImpactUiState
import com.roktobondhu.app.ui.theme.PaleMint
import com.roktobondhu.app.ui.theme.RoktoBondhuTheme

/**
 * Hosts the "My Impact" report (category 1 of "Impact & Insights", 5
 * personal reports). Mirrors HomeActivity.kt's Compose-hosting pattern:
 * plain AppCompatActivity + setContent { RoktoBondhuTheme { ... } }, with
 * all data loaded through the existing hand-rolled ApiClient/AuthManager --
 * no new networking stack, no new auth flow.
 */
class MyImpactActivity : AppCompatActivity() {

    private val authManager = AuthManager()
    private val apiClient by lazy { ApiClient(BuildConfig.API_BASE_URL) }

    private var uiState by mutableStateOf<MyImpactUiState>(MyImpactUiState.Loading)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyLightStatusAndNavBars()

        setContent {
            RoktoBondhuTheme {
                MyImpactScreen(
                    state = uiState,
                    onBack = { finish() },
                    onRefresh = { loadReport() }
                )
            }
        }

        loadReport()
    }

    private fun loadReport() {
        uiState = MyImpactUiState.Loading
        authManager.getIdToken { token ->
            if (token == null) {
                uiState = MyImpactUiState.Error("Session expired — please sign in again")
                return@getIdToken
            }
            apiClient.getMyImpactReport(token) { result ->
                result.onSuccess { report -> uiState = MyImpactUiState.Loaded(report) }
                    .onFailure { error -> uiState = MyImpactUiState.Error(error.message ?: "Could not load your impact report") }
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
