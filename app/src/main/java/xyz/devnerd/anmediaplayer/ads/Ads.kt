package xyz.devnerd.anmediaplayer.ads

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.RequestConfiguration
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import xyz.devnerd.anmediaplayer.BuildConfig
import xyz.devnerd.anmediaplayer.security.AppLock
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "AnMediaPlayer.Ads"

/**
 * Entry point for ads. Flow: [start] (once App lock is open) → UMP consent → MobileAds init →
 * [ready]. Every ad slot checks [canShow] first, so nothing loads before consent, on TV, or
 * while the App lock cover is up (a covered ad would still count an impression).
 */
object Ads {
    /** True once the SDK is initialised and consent allows requesting ads. */
    var ready by mutableStateOf(false)
        private set

    /** Settings shows "Ad privacy choices" only when the consent form says it must be reachable. */
    var privacyOptionsRequired by mutableStateOf(false)
        private set

    private val started = AtomicBoolean(false)
    private val sdkInit = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Ads are visible right now: SDK ready and the app isn't hidden behind the lock screen. */
    val canShow: Boolean get() = ready && AppLock.state == AppLock.State.UNLOCKED

    fun start(activity: Activity, isTv: Boolean) {
        if (isTv) return // AdMob doesn't serve Android TV
        if (!started.compareAndSet(false, true)) return
        val consent = UserMessagingPlatform.getConsentInformation(activity)
        consent.requestConsentInfoUpdate(
            activity,
            ConsentRequestParameters.Builder().build(),
            {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { err ->
                    if (err != null) Log.w(TAG, "Consent form: ${err.message}")
                    afterConsent(activity, consent)
                }
            },
            { err ->
                Log.w(TAG, "Consent update: ${err.message}")
                afterConsent(activity, consent)
            },
        )
        // Consent from a previous session is already valid — don't wait for the network round trip.
        if (consent.canRequestAds()) initSdk(activity.applicationContext)
    }

    private fun afterConsent(activity: Activity, consent: ConsentInformation) {
        privacyOptionsRequired =
            consent.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
        if (consent.canRequestAds()) initSdk(activity.applicationContext)
    }

    private fun initSdk(ctx: Context) {
        if (!sdkInit.compareAndSet(false, true)) return
        MobileAds.setRequestConfiguration(
            RequestConfiguration.Builder()
                .setMaxAdContentRating(RequestConfiguration.MAX_AD_CONTENT_RATING_T)
                .build(),
        )
        scope.launch {
            MobileAds.initialize(ctx) {
                Log.i(TAG, "MobileAds ready (debug=${BuildConfig.DEBUG})")
                ready = true
            }
        }
    }

    fun showPrivacyOptions(activity: Activity) {
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { err ->
            if (err != null) Log.w(TAG, "Privacy options: ${err.message}")
        }
    }
}
