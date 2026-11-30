package xyz.devnerd.anmediaplayer.ads

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdLoader
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.nativead.NativeAd
import com.google.android.gms.ads.nativead.NativeAdOptions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import xyz.devnerd.anmediaplayer.BuildConfig

/**
 * Where a native ad sits. Each slot holds its own ad so the same [NativeAd] is never bound
 * into two views at once (Browser list row and its sticky bar are both on screen).
 */
enum class AdSlot(val unitId: () -> String) {
    HOME({ BuildConfig.ADMOB_NATIVE_HOME }),
    BROWSER_ITEM({ BuildConfig.ADMOB_NATIVE_BROWSER }),
    BROWSER_BAR({ BuildConfig.ADMOB_NATIVE_BROWSER }),
    DOWNLOADS_ITEM({ BuildConfig.ADMOB_NATIVE_DOWNLOADS }),
    DOWNLOADS_BAR({ BuildConfig.ADMOB_NATIVE_DOWNLOADS }),
    PLAYER_PAUSE({ BuildConfig.ADMOB_NATIVE_PLAYER }),
}

/** One cached [NativeAd] per [AdSlot]; refreshed when a slot comes back on screen after [REFRESH_MS]. */
object NativeAds {
    private const val REFRESH_MS = 60_000L
    /** AdMob drops impressions on native ads older than an hour — never show one past that. */
    private const val EXPIRE_MS = 55 * 60_000L
    /** After a no-fill, wait before asking again so scrolling a list doesn't spam requests. */
    private const val RETRY_MS = 30_000L

    private class Holder {
        val ad = MutableStateFlow<NativeAd?>(null)
        var loadedAt = 0L
        var failedAt = 0L
        var loading = false
    }

    private val holders = AdSlot.entries.associateWith { Holder() }

    fun state(slot: AdSlot): StateFlow<NativeAd?> = holders.getValue(slot).ad

    /** Called when a slot is shown: loads the first ad, or swaps in a fresh one if this one is old. */
    fun ensure(ctx: Context, slot: AdSlot) {
        if (!Ads.ready) return
        val h = holders.getValue(slot)
        val now = SystemClock.elapsedRealtime()
        if (h.loading) return
        if (h.ad.value != null && now - h.loadedAt < REFRESH_MS) return
        if (h.ad.value == null && now - h.failedAt < RETRY_MS) return
        if (h.ad.value != null && now - h.loadedAt > EXPIRE_MS) { h.ad.value?.destroy(); h.ad.value = null }
        h.loading = true
        AdLoader.Builder(ctx.applicationContext, slot.unitId())
            .forNativeAd { fresh ->
                val old = h.ad.value
                h.ad.value = fresh
                h.loadedAt = SystemClock.elapsedRealtime()
                h.loading = false
                old?.destroy()
            }
            .withAdListener(object : AdListener() {
                override fun onAdFailedToLoad(error: LoadAdError) {
                    Log.w("AnMediaPlayer.Ads", "Native $slot failed: ${error.code} ${error.message}")
                    h.loading = false
                    h.failedAt = SystemClock.elapsedRealtime()
                }
            })
            .withNativeAdOptions(
                NativeAdOptions.Builder()
                    .setAdChoicesPlacement(NativeAdOptions.ADCHOICES_TOP_RIGHT)
                    .setRequestMultipleImages(false)
                    .build(),
            )
            .build()
            .loadAd(AdRequest.Builder().build())
    }
}
