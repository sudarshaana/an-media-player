package xyz.devnerd.anmediaplayer.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import xyz.devnerd.anmediaplayer.security.AppLock

/**
 * Opaque cover over the whole app while [AppLock] is not UNLOCKED. Content underneath stays
 * composed (navigation and player state survive) but is hidden and gets no input.
 * [onLockUnavailable] is called if the phone's screen lock was removed after App lock was
 * turned on — only the owner can remove it, so we let them in and turn App lock off rather
 * than lock them out for good.
 */
@Composable
fun LockScreen(state: AppLock.State, onLockUnavailable: () -> Unit) {
    val activity = LocalContext.current as? FragmentActivity
    var prompting by remember { mutableStateOf(false) }
    val canAuth = remember(state) { activity?.let { AppLock.canAuthenticate(it) } ?: false }

    fun prompt() {
        if (activity == null || prompting) return
        prompting = true
        AppLock.authenticate(activity, "Unlock An Media Player") { ok ->
            prompting = false
            if (ok) AppLock.unlock()
        }
    }

    // Back on the lock screen leaves the app instead of reaching the content behind it.
    BackHandler { activity?.moveTaskToBack(true) }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        if (state == AppLock.State.UNKNOWN) return@Surface // settings still loading: plain cover
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            if (canAuth) prompt()
            runCatching { focus.requestFocus() }
        }
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Outlined.Lock, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
            Text("An Media Player is locked", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
            if (canAuth) {
                Button(onClick = { prompt() }, modifier = Modifier.focusRequester(focus)) { Text("Unlock") }
            } else {
                Text(
                    "This phone no longer has a screen lock, so App lock can't verify you. Continue to open the app; App lock will be turned off.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Button(onClick = { onLockUnavailable(); AppLock.unlock() }, modifier = Modifier.focusRequester(focus)) { Text("Continue") }
            }
        }
    }
}
