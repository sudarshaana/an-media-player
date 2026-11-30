# Code review fix plan

Source: full review of the `app` module (2026-11-30). 23 findings, grouped into
batches. Work one batch at a time: fix, install on the Galaxy S23, verify, then
stop (same rhythm as the phase plan in `CLAUDE.md`). Tick items as they land.

Severity: **P0** crash / data loss / credential leak · **P1** wrong behavior or
privacy · **P2** performance · **P3** polish / hygiene.

---

## Batch 1: Crashes and data loss (P0)

**Done 2026-11-30, verified on S23.** 1.1 reproduced live: `ForegroundServiceStartNotAllowedException` on Wi-Fi return while backgrounded, now caught, item stays QUEUED, resumes via Range on reopen. 1.2 normal path verified (byte-exact copy, IS_PENDING cleared, partial removed); SAF-failure path compile-only. 1.3 stress: 3× add/remove during an active transfer, no crash. 1.4 compile-only (6 h limit not triggerable). Extra: notification channels guarded for API 24–25.

### 1.1 Background start of the download service crashes ☑
- **Where:** `data/Persistence.kt:470` (`maybeStartService`)
- **Problem:** Wi-Fi returning while the app is backgrounded → network callback →
  `pumpQueue()` → `startForegroundService()`. Android 12+ throws
  `ForegroundServiceStartNotAllowedException`; uncaught.
- **Fix:** Wrap the start in `try/catch (ForegroundServiceStartNotAllowedException)`
  (API 31+). On failure leave items `QUEUED` and resume them on the next
  foreground (`ProcessLifecycleOwner` `ON_START` → `pumpQueue()`). Longer term:
  move transfers to WorkManager (Phase 11), which handles this natively.
- **Verify:** Wi-Fi-only on, queue a download, switch to mobile data, background
  the app, switch Wi-Fi back on: no crash, download resumes on reopen.

### 1.2 Completed downloads deleted when the destination can't be opened ☑
- **Where:** `data/Persistence.kt:559` (SAF folder), `:578` (MediaStore Downloads)
- **Problem:** `openOutputStream(...)?.use {}` silently skips the copy on `null`,
  then `src.delete()` runs and an empty entry is recorded as DONE.
- **Fix:** Treat a `null` stream as failure (`?: error("cannot open output")`),
  delete the half-created doc / MediaStore row, keep `src`, fall back to the next
  destination. Only delete `src` after a successful, size-checked copy. On Q+
  insert with `IS_PENDING = 1` and clear it after the copy.
- **Verify:** Pick a SAF folder, revoke its permission in system settings, finish
  a download: file still playable from the app-private fallback.

### 1.3 Download list mutated from multiple threads ☑
- **Where:** `data/Persistence.kt:599-617` (`reportProgress`, `update`), `remove`, `enqueue`
- **Problem:** IO threads do `indexOfFirst` then `items[i] = …` while the main
  thread removes rows; indices shift, so the wrong row is overwritten or an
  `IndexOutOfBounds` occurs.
- **Fix:** Route every `items` mutation through one lock (reuse `queueLock`), or
  post all mutations to `Dispatchers.Main.immediate`. Look up by id inside the
  critical section.
- **Verify:** Run 2 downloads and delete one mid-transfer repeatedly: no crash,
  other row's progress intact.

### 1.4 Download service ignores the Android 15 time limit ☑
- **Where:** `data/DownloadService.kt`
- **Problem:** targetSdk 36 → `dataSync` FGS capped at 6 h/day; without
  `onTimeout` the system force-stops the app.
- **Fix:** Override `onTimeout(startId, fgsType)` → `DownloadsStore.pauseAll()` +
  `stopSelf()`. Post a "Downloads paused, tap to resume" notification.

---

## Batch 2: Security and privacy (P0/P1)

**Done 2026-11-30, verified on S23.** Deviations from the plan, by decision ("flexible but safe"):
- 2.2: Settings ▸ "Share servers I add" (default off) + per-server switch on Connect. Always blocked: sign-in servers, credentials in URL, 192.168/16, loopback, link-local, single-label / .local/.lan hosts. 10/8 and 172.16/12 stay shareable (ISP/BDIX servers live there). Suggested-catalog adds never re-submit. ip-api.com (HTTP) replaced by ipapi.co (HTTPS).
- 2.3: no backup exclusion. Passwords are AES-GCM with a non-exportable Keystore key, so backups carry only ciphertext (restored elsewhere → password must be re-entered); servers/bookmarks/progress still back up. Plaintext from older builds migrates on first launch (verified: old build → plaintext, new build → `enc:v1:`, decrypts in Edit). Also fixed: JSON null stored as the string "null" for user/password.
- 2.4: fallback removed; key comes from `local.properties`. **Key still needs rotating** (in git history).
- 2.5: built. Settings ▸ App lock (fingerprint/face/PIN via BiometricPrompt; turning on *and* off needs auth), "Lock after leaving" Now/1/5/15 min, 2-min grace for our own pickers, fails closed on cold start, content stays composed under the cover (nav/player state survive), Recents thumbnail hidden on Android 13+. If the phone's screen lock is later removed, the lock screen lets the owner in and turns App lock off.
- Extra: Settings ▸ "Download on Wi-Fi only" switch (setting existed but had no UI, default on). Connect screen no longer claims "DataStore + Tink".
- 2.1 compile-verified only (needs a 401 server reached through the WebView fallback).

### 2.1 WebView sends server credentials to any host (P0) ☑
- **Where:** `ui/screens/browser/WebViewBrowserScreen.kt:108`
- **Problem:** `onReceivedHttpAuthRequest` answers every host with the saved
  server's user/password; wrong credentials loop forever.
- **Fix:** Only `proceed` when `host` equals the server URL's host, and only once
  per page load (track a flag; second request → `handler.cancel()` + show error).

### 2.2 Saved servers uploaded to the backend without consent (P1) ☑
- **Where:** `data/Persistence.kt:117-122`, `data/ServerApi.kt:73`, `data/IspDetector.kt`
- **Problem:** Every saved server's name, URL and auth flag, plus the user's
  public IP and ISP lookup (ipinfo.io, ip-api.com over plain http), are sent
  silently. Private LAN servers too.
- **Fix:**
  - Add Settings ▸ Privacy ▸ "Share servers to improve suggestions" (default
    **off**), persisted in `SettingsRepository`. Only submit when on.
  - Never submit servers with `auth = true` or private-range hosts
    (10/8, 172.16/12, 192.168/16, `.local`).
  - Switch the ip-api fallback to HTTPS, or drop it.
  - Mention the data flow in the store listing / privacy policy.

### 2.3 Plaintext passwords included in cloud backup (P1) ☑
- **Where:** `data/Persistence.kt:180`, `res/xml/backup_rules.xml`, `res/xml/data_extraction_rules.xml`
- **Fix:** Exclude `datastore/repo.preferences_pb` from cloud backup and device
  transfer (both XML files). Encrypt `password` with an Android Keystore AES key
  before writing; migrate existing plaintext values on first load.

### 2.4 Committed OpenSubtitles API key (P1) ☑
- **Where:** `app/build.gradle.kts:33`
- **Fix:** Rotate the key on opensubtitles.com. Default the fallback to `""` so
  the key only comes from `local.properties` / CI secret. (Already in git history,
  so rotation is the real fix.)

### 2.5 App lock setting does nothing (P1) ☑
- **Where:** `settings/SettingsRepository.kt:78` (`appLock`), no consumer
- **Fix:** Either implement it (`BiometricPrompt` with device-credential fallback
  on cold start and after N min in background) or hide the toggle until it is.

---

## Batch 3: Playback correctness (P1)

### 3.1 Audio keeps playing after the PiP window is dismissed ☐
- **Where:** `ui/screens/player/PlayerScreen.kt:296-302`
- **Fix:** Also pause on `Lifecycle.Event.ON_STOP` (PiP dismissal stops the
  activity). Hide controls while `isInPictureInPictureMode` via
  `OnPictureInPictureModeChangedProvider`.

### 3.2 http→https redirects break streams ☐
- **Where:** `ui/screens/player/PlayerScreen.kt:197`
- **Fix:** Build the player with
  `DefaultMediaSourceFactory(DefaultDataSource.Factory(context, OkHttpDataSource.Factory(sharedClient)))`.
  OkHttp follows cross-protocol redirects, and this also enables 3.4 and 4.3.

### 3.3 Subtitle matched to the wrong episode ☐
- **Where:** `data/source/MediaSource.kt:261` (`matchSubtitle`)
- **Fix:** Require the char after the stem to be `.` or end of name (allows
  `Ep1.srt`, `Ep1.en.srt`; rejects `Ep10.srt`). Prefer exact `stem.srt` / `stem.vtt`
  first, then `stem.<lang>.<ext>`.

### 3.4 Login-protected servers only work for listing ☐
- **Where:** `HttpMediaSource.kt:154` (h5ai POST), `Persistence.kt:503` (downloads),
  player datasource, Coil thumbnails
- **Fix:** One OkHttp interceptor that adds `Authorization: Basic …` when the
  request host matches a saved server with `auth = true`. Install it on the
  shared client used by listing, downloads, Coil and ExoPlayer (after 3.2).
  Overlaps Phase 12.

---

## Batch 4: Caching and concurrency (P1/P2)

### 4.1 Thumbnails stuck blank after fast scroll or a network blip ☐
- **Where:** `data/Persistence.kt:294-300` (`ThumbCache.resolve`), `:268` (`firstImageUrl`)
- **Problem:** `runCatching` swallows `CancellationException` and caches `null`;
  transient errors also cache `null` forever.
- **Fix:** Rethrow `CancellationException`; cache `null` only on a successful
  listing with no image; remove from `inflight` in `finally`. Make `inflight` a
  `ConcurrentHashMap.newKeySet()`.

### 4.2 Failed metadata lookups cached as "no match" ☐
- **Where:** `data/MovieMeta.kt` (`OmdbRepo.fetch` / `get`)
- **Fix:** Distinguish "network failed" (don't cache) from "searched, no hit"
  (cache `null`).

### 4.3 Shared `SimpleDateFormat` across threads ☐
- **Where:** `data/source/HttpMediaSource.kt:52`
- **Fix:** Format inside the call with a local `SimpleDateFormat`, or a
  `ThreadLocal`. (`java.time` needs core-library desugaring at minSdk 24.)

---

## Batch 5: Performance (P2)

### 5.1 Progress written to disk every 500 ms ☐
- **Where:** `ui/screens/player/PlayerScreen.kt:375-387`, `data/Persistence.kt:157-163`
- **Fix:** Keep the 500 ms UI poll, but persist every 10 s plus on pause, seek,
  episode change and dispose. Debounce the DataStore write in `AppRepo`. Cap
  history (e.g. 500 newest records) on save.

### 5.2 Main-thread storage read at startup ☐
- **Where:** `data/Persistence.kt:67`, `:337`
- **Fix:** Load asynchronously on `Dispatchers.IO`; expose a `loaded` state and
  show the splash / skeleton until it flips. Read the DataStore once and share it
  between `AppRepo` and `DownloadsStore`.

### 5.3 Eight separate OkHttp clients ☐
- **Where:** ServerApi (2), IspDetector, OpenSubtitlesApi, DownloadsStore,
  HttpMediaSource, MovieMeta, ServerHealth
- **Fix:** One `Net.client` singleton; derive per-use timeouts with
  `client.newBuilder().readTimeout(…)` (shares pool + dispatcher). Pass it to Coil
  (`OkHttpNetworkFetcherFactory { Net.client }`) and Media3 (3.2).

### 5.4 Release build not shrunk ☐
- **Where:** `app/build.gradle.kts` (`isMinifyEnabled = false`)
- **Fix:** Enable `isMinifyEnabled` + `isShrinkResources`. Add keep rules if
  needed (Cast `CastOptionsProvider` is referenced from the manifest, so it's kept
  automatically). Smoke-test the release build on device: browse, play, cast,
  download.

---

## Batch 6: Polish and hygiene (P3)

### 6.1 Download ID collisions ☐
- **Where:** `data/Persistence.kt:398` (`idFor`)
- **Fix:** Join parts with a separator (`\u0000`) and use SHA-1/MD5 hex. Keep
  reading old `dl_<hash>` ids for existing rows.

### 6.2 PiP always 16:9 ☐
- **Where:** `ui/screens/player/PlayerScreen.kt:398`
- **Fix:** Use `exo.videoSize` for the aspect ratio (clamped to the allowed
  2.39:1 … 1:2.39 range). Add `setAutoEnterEnabled(true)` on API 31+ so home
  gesture enters PiP while playing.

### 6.3 Repo housekeeping ☐
- Commit the removal of `composeApp/build/` (26 tracked files) and `.idea/`;
  add `**/build/` and `/.idea/` to `.gitignore`.
- Decide on `composeApp/`, `shared/` and `iosApp/` (not in `settings.gradle.kts`):
  remove, or move to their own branch / repo.
- Delete the untracked `.syncthing.local.properties.tmp`, and ignore
  `.syncthing.*`.

---

## Suggested order

| Batch | Scope | Why first |
|---|---|---|
| 1 | Crashes and data loss | User-visible crashes / lost files |
| 2 | Security and privacy | Credential leak, consent; needed before any public release |
| 3 | Playback correctness | Core feature; 3.2 unblocks 3.4 |
| 4 | Caching and concurrency | Small, contained fixes |
| 5 | Performance | Needs the shared client from 5.3 for 3.2/3.4; can be pulled earlier |
| 6 | Polish and hygiene | Anytime |

Note: 5.3 (shared OkHttp client) is a small prerequisite for 3.2 and 3.4, so do
it at the start of Batch 3.
