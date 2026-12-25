package com.clipsaver.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentActivity
import com.clipsaver.app.model.AppThemeMode
import com.clipsaver.app.ui.MainScreen
import com.clipsaver.app.ui.MainViewModel
import com.clipsaver.app.ui.theme.ClipSaverTheme

class MainActivity : FragmentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(0xFF121214.toInt()),
            navigationBarStyle = SystemBarStyle.dark(0xFF141416.toInt())
        )
        handleIncomingIntent(intent)

        setContent {
            val state by viewModel.uiState.collectAsState()
            val isDark = when (state.themeMode) {
                AppThemeMode.SYSTEM -> isSystemInDarkTheme()
                AppThemeMode.DARK -> true
                AppThemeMode.LIGHT -> false
            }

            SideEffect {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.isAppearanceLightStatusBars = !isDark
                controller.isAppearanceLightNavigationBars = !isDark
                @Suppress("DEPRECATION")
                window.navigationBarColor = if (isDark) 0xFF141416.toInt() else 0xFFFFFFFF.toInt()
                @Suppress("DEPRECATION")
                window.statusBarColor = if (isDark) 0xFF121214.toInt() else 0xFFF8F8FA.toInt()
            }

            LaunchedEffect(state.appLockEnabled, state.isAppUnlocked) {
                if (state.appLockEnabled && !state.isAppUnlocked) {
                    promptBiometricUnlock()
                }
            }

            ClipSaverTheme(themeMode = state.themeMode, useDynamicColor = state.useDynamicColor) {
                MainScreen(
                    viewModel = viewModel,
                    onRequestBiometricUnlock = ::promptBiometricUnlock
                )
            }
        }
    }

    private fun promptBiometricUnlock() {
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        val manager = BiometricManager.from(this)
        if (manager.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            viewModel.unlockApp()
            return
        }

        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    viewModel.unlockApp()
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Desbloquear Clip Saver")
            .setSubtitle("Confirma tu identidad para ver tu historial")
            .setAllowedAuthenticators(authenticators)
            .build()
        prompt.authenticate(info)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val forwardedUrl = intent.getStringExtra(EXTRA_SHARED_URL)
        if (!forwardedUrl.isNullOrBlank()) {
            viewModel.onSharedTextReceived(forwardedUrl)
            return
        }
        when (intent.action) {
            Intent.ACTION_SEND -> {
                if (intent.type == "text/plain") {
                    val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
                    if (!sharedText.isNullOrBlank()) {
                        viewModel.onSharedTextReceived(sharedText)
                    }
                }
            }

            Intent.ACTION_VIEW -> {
                val data = intent.data
                if (data?.scheme == "clipsaver" && data.host == "connect") {
                    viewModel.onConnectDeepLink(data.toString())
                }
            }
        }
    }

    companion object {
        const val EXTRA_SHARED_URL = "extra_shared_url"
    }
}
