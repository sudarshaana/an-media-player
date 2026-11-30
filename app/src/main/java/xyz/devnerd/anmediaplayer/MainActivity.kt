package xyz.devnerd.anmediaplayer

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.viewmodel.compose.viewModel
import xyz.devnerd.anmediaplayer.security.AppLock
import xyz.devnerd.anmediaplayer.settings.SettingsViewModel
import xyz.devnerd.anmediaplayer.ui.App
import xyz.devnerd.anmediaplayer.ui.components.LockScreen
import xyz.devnerd.anmediaplayer.ui.screens.settings.SettingsActions
import xyz.devnerd.anmediaplayer.ui.theme.AnMediaPlayerTheme

class MainActivity : AppCompatActivity() {
    override fun onStart() {
        super.onStart()
        AppLock.onActivityStart()
        // Foreground again: start downloads that were parked because Android refused the
        // download service while we were in the background.
        xyz.devnerd.anmediaplayer.data.DownloadsStore.onAppForeground()
    }

    override fun onStop() {
        AppLock.onActivityStop(isChangingConfigurations)
        super.onStop()
    }

    // Every activity we launch (ActivityResult pickers, share sheet, context.startActivity)
    // funnels through here — lets App lock tell "opened a picker" from "left the app".
    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        AppLock.noteInternalLaunch()
        super.startActivityForResult(intent, requestCode, options)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // TVs are fixed-landscape — undo the manifest portrait lock on Leanback devices.
        if (isTvDevice()) requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        enableEdgeToEdge()
        setContent {
            val vm: SettingsViewModel = viewModel()
            val settings by vm.settings.collectAsState()
            val lockState = AppLock.state
            val covered = lockState != AppLock.State.UNLOCKED

            // Consent form + ads SDK start only once the app is open (never over the lock screen).
            LaunchedEffect(lockState) {
                if (lockState == AppLock.State.UNLOCKED) xyz.devnerd.anmediaplayer.ads.Ads.start(this@MainActivity, isTvDevice())
            }

            // With App lock on, keep app content out of the Recents thumbnail (Android 13+).
            LaunchedEffect(settings.appLock) {
                if (android.os.Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!settings.appLock)
            }

            AnMediaPlayerTheme(themeMode = settings.themeMode, accent = settings.accent) {
                Box(Modifier.fillMaxSize()) {
                    // Stays composed under the lock (nav + player state survive) but hidden from accessibility.
                    Box(if (covered) Modifier.fillMaxSize().clearAndSetSemantics {} else Modifier.fillMaxSize()) {
                        App(
                            settings = settings,
                            settingsActions = SettingsActions(
                                onThemeMode = vm::setThemeMode,
                                onAccent = vm::setAccent,
                                onBrowseView = vm::setBrowseView,
                                onNavPattern = vm::setNavPattern,
                                onPlayerLayout = vm::setPlayerLayout,
                                onResumeBehavior = vm::setResumeBehavior,
                                onAutoPlayNext = vm::setAutoPlayNext,
                                onSubtitlesDefault = vm::setSubtitlesDefault,
                                onKeepScreenOn = vm::setKeepScreenOn,
                                onWifiOnly = vm::setWifiOnly,
                                onAppLock = vm::setAppLock,
                                onAppLockDelay = vm::setAppLockDelay,
                                onShareServers = vm::setShareServers,
                                onDownloadDir = vm::setDownloadDir,
                                onSetSort = vm::setSort,
                                onBrowserTipsSeen = vm::setBrowserTipsSeen,
                            ),
                        )
                    }
                    if (covered) LockScreen(lockState, onLockUnavailable = { vm.setAppLock(false) })
                }
            }
        }
    }

    private fun isTvDevice(): Boolean {
        val ui = getSystemService(android.content.Context.UI_MODE_SERVICE) as android.app.UiModeManager
        return ui.currentModeType == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION ||
            packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)
    }
}
