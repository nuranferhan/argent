package com.argent.android

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.fragment.app.FragmentActivity

@Composable
internal fun BiometricLockGate(language: String, onSignOut: () -> Unit, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val activity = context as? FragmentActivity
    var locked by remember { mutableStateOf(true) }
    var attempt by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) locked = true
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(attempt, locked) {
        if (!locked || activity == null) return@LaunchedEffect
        // BIOMETRIC_STRONG works across the app's API 26+ range. Combining
        // device credentials with biometrics is not supported on older Android versions.
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG
        val availability = BiometricManager.from(context).canAuthenticate(authenticators)
        if (availability != BiometricManager.BIOMETRIC_SUCCESS) {
            message = if (language == "en") "Device authentication is unavailable. Sign in again to continue." else "Cihaz doğrulaması kullanılamıyor. Devam etmek için yeniden giriş yapın."
            return@LaunchedEffect
        }
        val prompt = BiometricPrompt(activity, activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                locked = false
                message = null
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                message = errString.toString()
            }
        })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(if (language == "en") "Unlock ARGENT" else "ARGENT kilidini aç")
            .setSubtitle(if (language == "en") "Verify your identity to access your account" else "Hesabınıza erişmek için kimliğinizi doğrulayın")
            .setNegativeButtonText(if (language == "en") "Cancel" else "İptal")
            .build()
        prompt.authenticate(info)
    }

    if (locked) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (language == "en") "ARGENT is locked" else "ARGENT kilitli", style = MaterialTheme.typography.headlineSmall)
            message?.let { Text(it) }
            Button(onClick = { attempt++ }) { Text(if (language == "en") "Try again" else "Tekrar dene") }
            Button(onClick = onSignOut) { Text(if (language == "en") "Sign out" else "Çıkış yap") }
        }
    } else {
        content()
    }
}
