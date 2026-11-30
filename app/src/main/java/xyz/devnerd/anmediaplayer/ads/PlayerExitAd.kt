package xyz.devnerd.anmediaplayer.ads

import android.app.Activity
import android.content.Context
import android.util.Log
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import xyz.devnerd.anmediaplayer.BuildConfig


/**
 * P4: one interstitial when the user closes the player — never mid-playback and never between
 * autoplayed episodes. Only after real watching ([MIN_WATCH_MS] of playback since the last one),
 * at most once per [GAP_MS] and [PER_DAY] a day.
 *
 * Debug builds use short limits so the flow can be tested without watching ten minutes.
 */
object PlayerExitAd {
    private val MIN_WATCH_MS = if (BuildConfig.DEBUG) 30_000L else 10 * 60_000L
    private val GAP_MS = if (BuildConfig.DEBUG) 60_000L else 30 * 60_000L
    private const val PER_DAY = 3
    private const val PREFS = "ads"

    private var ad: InterstitialAd? = null
    private var loading = false
    private var loadedAt = 0L
    /** Playback time since the last interstitial, across episodes. */
    private var watchedMs = 0L

    /** Called from the player's position poll while video is actually playing. */
    fun addWatched(ms: Long) { watchedMs += ms }

    /** Load ahead of time (when the player opens) so closing never waits on the network. */
    fun preload(ctx: Context) {
        if (!Ads.ready || loading) return
        if (ad != null && System.currentTimeMillis() - loadedAt < 55 * 60_000L) return
        loading = true
        InterstitialAd.load(ctx.applicationContext, BuildConfig.ADMOB_INTERSTITIAL, AdRequest.Builder().build(),
            object : InterstitialAdLoadCallback() {
                override fun onAdLoaded(loaded: InterstitialAd) { ad = loaded; loadedAt = System.currentTimeMillis(); loading = false }
                override fun onAdFailedToLoad(error: LoadAdError) {
                    Log.w("AnMediaPlayer.Ads", "Interstitial failed: ${error.code} ${error.message}")
                    ad = null; loading = false
                }
            })
    }

    /** Show if every limit allows it. Returns true when an ad is being shown. */
    fun maybeShow(activity: Activity?): Boolean {
        activity ?: return false
        val a = ad ?: return false
        if (!Ads.canShow || watchedMs < MIN_WATCH_MS) return false
        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("exit_last", 0) < GAP_MS) return false
        val today = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date(now)) // local day; minSdk 24 has no java.time
        val countToday = if (prefs.getString("exit_day", null) == today) prefs.getInt("exit_count", 0) else 0
        if (countToday >= PER_DAY) return false

        a.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() { preload(activity) }
            override fun onAdFailedToShowFullScreenContent(e: AdError) { Log.w("AnMediaPlayer.Ads", "Interstitial show: ${e.message}") }
        }
        ad = null
        watchedMs = 0
        prefs.edit().putLong("exit_last", now).putString("exit_day", today).putInt("exit_count", countToday + 1).apply()
        a.show(activity)
        return true
    }
}
