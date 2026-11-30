package xyz.devnerd.anmediaplayer.security

import android.content.Context
import android.os.SystemClock
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import xyz.devnerd.anmediaplayer.settings.SettingsRepository

/**
 * App lock: fingerprint / face / device PIN, via BiometricPrompt.
 *
 * Fails closed: until settings have loaded the state is [State.UNKNOWN] and the UI shows an
 * opaque cover, so a locked app never flashes its content on cold start.
 *
 * Re-locks when the app comes back after being in the background for at least the chosen
 * delay. Leaving for a screen the app itself opened (file / folder picker, share sheet)
 * gets a short grace period so "Now" doesn't re-prompt after every picker.
 */
object AppLock {
    enum class State { UNKNOWN, LOCKED, UNLOCKED }

    var state by mutableStateOf(State.UNKNOWN)
        private set

    @Volatile var enabled = false
        private set
    @Volatile private var delayMs = 0L

    private var stoppedAt = 0L
    private var stopWasInternal = false
    private var internalLaunch = false
    private var authInProgress = false

    /** Grace after leaving for a screen we launched ourselves (pickers, share sheet). */
    private const val INTERNAL_GRACE_MS = 2 * 60_000L

    private const val AUTHENTICATORS = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

    fun init(context: Context) {
        val app = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            SettingsRepository(app).settings.collect { s ->
                enabled = s.appLock
                delayMs = s.appLockDelay.ms
                when {
                    state == State.UNKNOWN -> state = if (s.appLock) State.LOCKED else State.UNLOCKED
                    !s.appLock -> state = State.UNLOCKED
                }
            }
        }
    }

    // ── lifecycle (called by MainActivity) ──

    fun onActivityStop(changingConfigurations: Boolean) {
        if (changingConfigurations || authInProgress) return
        stoppedAt = SystemClock.elapsedRealtime()
        stopWasInternal = internalLaunch
        internalLaunch = false
    }

    fun onActivityStart() {
        val away = stoppedAt
        stoppedAt = 0L
        if (!enabled || state != State.UNLOCKED || away == 0L) return
        val grace = if (stopWasInternal) maxOf(delayMs, INTERNAL_GRACE_MS) else delayMs
        if (SystemClock.elapsedRealtime() - away >= grace) state = State.LOCKED
    }

    /** The app is about to open another activity (picker, share sheet, …). */
    fun noteInternalLaunch() { internalLaunch = true }

    // ── auth ──

    /** True if the device has a fingerprint/face or a screen lock (PIN/pattern/password) set up. */
    fun canAuthenticate(context: Context): Boolean =
        BiometricManager.from(context).canAuthenticate(AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS

    fun authenticate(activity: FragmentActivity, title: String, subtitle: String? = null, onResult: (Boolean) -> Unit) {
        authInProgress = true
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    authInProgress = false
                    onResult(true)
                }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    authInProgress = false
                    onResult(false)
                }
                // onAuthenticationFailed = one bad try; the prompt stays up, nothing to do.
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .apply { if (subtitle != null) setSubtitle(subtitle) }
            .setAllowedAuthenticators(AUTHENTICATORS)
            .build()
        runCatching { prompt.authenticate(info) }.onFailure { authInProgress = false; onResult(false) }
    }

    fun unlock() { state = State.UNLOCKED }
}
