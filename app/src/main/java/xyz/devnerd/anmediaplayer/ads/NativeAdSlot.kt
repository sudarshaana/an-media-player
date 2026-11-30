package xyz.devnerd.anmediaplayer.ads

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.res.ResourcesCompat
import com.google.android.gms.ads.nativead.MediaView
import com.google.android.gms.ads.nativead.NativeAd
import com.google.android.gms.ads.nativead.NativeAdView
import xyz.devnerd.anmediaplayer.R
import kotlin.math.roundToInt

/** Native ad layouts. Every one shows the required "Ad" badge, headline and the AdChoices icon (top-right). */
enum class AdStyle {
    /** Sticky strip pinned to the bottom of a screen: icon, two lines, button. */
    BAR,
    /** Matches a list row (52dp leading tile like Browser rows). */
    ROW,
    /** Media on top + icon/headline/button row. Home shelf and the paused player. */
    CARD,
    /** Fills one 2:3 grid cell in the Browser grid. */
    TILE,
}

/** Colours handed to the View-based ad layout; built from the Compose theme so ads follow light/dark + accent. */
data class AdColors(
    val container: Int,
    val onContainer: Int,
    val onContainerVariant: Int,
    val button: Int,
    val onButton: Int,
    val badge: Int,
    val onBadge: Int,
    val media: Int,
) {
    companion object {
        fun from(cs: ColorScheme, container: Color = cs.surfaceContainerLow) = AdColors(
            container = container.toArgb(),
            onContainer = cs.onSurface.toArgb(),
            onContainerVariant = cs.onSurfaceVariant.toArgb(),
            button = cs.primary.toArgb(),
            onButton = cs.onPrimary.toArgb(),
            badge = cs.tertiaryContainer.toArgb(),
            onBadge = cs.onTertiaryContainer.toArgb(),
            media = cs.surfaceContainerHighest.toArgb(),
        )
    }
}

/**
 * Shows the native ad for [slot] in [style]. Takes no space until an ad has loaded (and none at
 * all when ads are off: TV, no consent, App lock up), so screens never show an empty frame.
 */
@Composable
fun NativeAdSlot(
    slot: AdSlot,
    style: AdStyle,
    modifier: Modifier = Modifier,
    colors: AdColors = AdColors.from(MaterialTheme.colorScheme),
) {
    if (!Ads.canShow) return
    val ctx = LocalContext.current
    LaunchedEffect(slot) { NativeAds.ensure(ctx, slot) }
    val ad by NativeAds.state(slot).collectAsState()
    val current = ad ?: return
    // Rebuild the view when the theme changes; rebind when a fresh ad arrives.
    key(colors, style) {
        AndroidView(
            factory = { c -> buildAdView(c, style, colors) },
            update = { v -> v.bind(current, style) },
            modifier = modifier,
        )
    }
}

// ── View construction ───────────────────────────────────────────────────────────────

private fun Context.dp(v: Number): Int = (v.toFloat() * resources.displayMetrics.density).roundToInt()

private fun Context.font(weight: Int): Typeface {
    val base = runCatching { ResourcesCompat.getFont(this, R.font.manrope) }.getOrNull() ?: Typeface.DEFAULT
    return if (android.os.Build.VERSION.SDK_INT >= 28) Typeface.create(base, weight, false)
    else Typeface.create(base, if (weight >= 600) Typeface.BOLD else Typeface.NORMAL)
}

private fun rounded(color: Int, radiusPx: Float) = GradientDrawable().apply { setColor(color); cornerRadius = radiusPx }

private fun View.clipRounded(radiusPx: Float) {
    outlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: android.graphics.Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
        }
    }
    clipToOutline = true
}

private fun Context.text(sizeSp: Float, weight: Int, color: Int, lines: Int) = TextView(this).apply {
    setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
    typeface = font(weight)
    // Manrope is a variable font: the weight axis has to be set, Typeface weight alone is ignored.
    if (android.os.Build.VERSION.SDK_INT >= 26) fontVariationSettings = "'wght' $weight"
    setTextColor(color)
    maxLines = lines
    ellipsize = TextUtils.TruncateAt.END
    includeFontPadding = false
}

/** Keeps a fixed aspect ratio (width / height) whatever the parent gives it. */
private class AspectFrame(ctx: Context, private val ratio: Float) : FrameLayout(ctx) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec((w / ratio).roundToInt(), MeasureSpec.EXACTLY))
    }
}

private const val TAG_BADGE_ROW = "badgeRow"
private const val TAG_SECONDARY = "secondary"

private fun buildAdView(ctx: Context, style: AdStyle, c: AdColors): NativeAdView {
    val adView = NativeAdView(ctx)
    val radius = ctx.dp(if (style == AdStyle.CARD) 20 else if (style == AdStyle.BAR) 0 else 14).toFloat()
    val root = LinearLayout(ctx).apply {
        orientation = if (style == AdStyle.CARD || style == AdStyle.TILE) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        background = rounded(c.container, radius)
        if (radius > 0) clipRounded(radius)
        gravity = if (orientation == LinearLayout.HORIZONTAL) Gravity.CENTER_VERTICAL else Gravity.NO_GRAVITY
    }

    val icon = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipRounded(ctx.dp(10).toFloat()) }
    val headline = ctx.text(if (style == AdStyle.BAR) 14f else 15f, 700, c.onContainer, if (style == AdStyle.BAR) 1 else 2)
    val secondary = ctx.text(12f, 500, c.onContainerVariant, 1).apply { tag = TAG_SECONDARY }
    val badge = ctx.text(10f, 800, c.onBadge, 1).apply {
        text = "Ad"
        background = rounded(c.badge, ctx.dp(4).toFloat())
        setPadding(ctx.dp(5), ctx.dp(1), ctx.dp(5), ctx.dp(1))
    }
    val cta = ctx.text(13f, 700, c.onButton, 1).apply {
        background = rounded(c.button, ctx.dp(20).toFloat())
        gravity = Gravity.CENTER
        setPadding(ctx.dp(14), 0, ctx.dp(14), 0)
        minHeight = ctx.dp(36)
        minWidth = ctx.dp(64)
    }
    // "Ad" + advertiser/body on one line.
    val badgeRow = LinearLayout(ctx).apply {
        tag = TAG_BADGE_ROW
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(badge)
        addView(secondary, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = ctx.dp(6) })
    }
    fun textColumn() = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        addView(headline)
        addView(badgeRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ctx.dp(4) })
    }

    when (style) {
        AdStyle.BAR, AdStyle.ROW -> {
            val iconSize = ctx.dp(if (style == AdStyle.BAR) 40 else 52)
            root.setPadding(ctx.dp(12), ctx.dp(if (style == AdStyle.BAR) 8 else 10), ctx.dp(12), ctx.dp(if (style == AdStyle.BAR) 8 else 10))
            root.addView(icon, LinearLayout.LayoutParams(iconSize, iconSize))
            root.addView(textColumn(), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = ctx.dp(12); marginEnd = ctx.dp(10) })
            root.addView(cta, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ctx.dp(36)))
        }
        AdStyle.CARD -> {
            val media = MediaView(ctx).apply { setImageScaleType(ImageView.ScaleType.CENTER_CROP); setBackgroundColor(c.media) }
            adView.mediaView = media
            root.addView(AspectFrame(ctx, 16f / 9f).apply { addView(media, FrameLayout.LayoutParams(-1, -1)) }, LinearLayout.LayoutParams(-1, -2))
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(ctx.dp(12), ctx.dp(10), ctx.dp(12), ctx.dp(12))
                addView(icon, LinearLayout.LayoutParams(ctx.dp(40), ctx.dp(40)))
                addView(textColumn(), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = ctx.dp(12); marginEnd = ctx.dp(10) })
                addView(cta, LinearLayout.LayoutParams(-2, ctx.dp(36)))
            }
            root.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
        AdStyle.TILE -> {
            // Same 2:3 footprint as a grid poster card.
            val media = MediaView(ctx).apply { setImageScaleType(ImageView.ScaleType.FIT_CENTER); setBackgroundColor(c.media) }
            adView.mediaView = media
            root.addView(media, LinearLayout.LayoutParams(-1, 0, 1f))
            val bottom = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(ctx.dp(10), ctx.dp(8), ctx.dp(10), ctx.dp(10))
                addView(textColumn())
                addView(cta, LinearLayout.LayoutParams(-1, ctx.dp(34)).apply { topMargin = ctx.dp(8) })
            }
            root.addView(bottom, LinearLayout.LayoutParams(-1, -2))
            adView.addView(AspectFrame(ctx, 2f / 3f).apply { addView(root, FrameLayout.LayoutParams(-1, -1)) }, FrameLayout.LayoutParams(-1, -2))
        }
    }
    if (style != AdStyle.TILE) adView.addView(root, FrameLayout.LayoutParams(-1, -2))

    adView.headlineView = headline
    adView.iconView = icon
    adView.callToActionView = cta
    adView.advertiserView = secondary
    return adView
}

private fun NativeAdView.bind(ad: NativeAd, style: AdStyle) {
    (headlineView as TextView).text = ad.headline
    (callToActionView as TextView).apply {
        text = ad.callToAction ?: "Open"
        visibility = if (ad.callToAction.isNullOrBlank()) View.GONE else View.VISIBLE
    }
    (iconView as ImageView).apply {
        val d = ad.icon?.drawable
        setImageDrawable(d)
        // A grid tile and a card with media still read fine without an icon; a row needs the slot filled.
        visibility = if (d == null && style != AdStyle.ROW) View.GONE else View.VISIBLE
        if (d == null) setBackgroundColor(0x22888888)
    }
    // Second line: advertiser if given, else the body text.
    // Found by tag: the previous bind may have moved it from advertiserView to bodyView.
    val secondary = findViewWithTag<TextView>(TAG_SECONDARY)
    if (!ad.advertiser.isNullOrBlank()) {
        secondary.text = ad.advertiser
        advertiserView = secondary; bodyView = null
    } else {
        secondary.text = ad.body.orEmpty()
        advertiserView = null; bodyView = secondary
    }
    mediaView?.mediaContent = ad.mediaContent
    setNativeAd(ad)
}

/**
 * True once [slot] has an ad to show (and starts loading one). Lazy grids use it to add the ad
 * cell only when it has content — an empty cell would leave a hole in the poster grid.
 */
@Composable
fun rememberAdLoaded(slot: AdSlot): Boolean {
    if (!Ads.canShow) return false
    val ctx = LocalContext.current
    LaunchedEffect(slot) { NativeAds.ensure(ctx, slot) }
    val ad by NativeAds.state(slot).collectAsState()
    return ad != null
}
