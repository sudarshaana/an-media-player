# Ad plan: AnMediaPlayer

Plan for adding in-app ads (Google AdMob) to the app. Nothing here is built yet.

---

## 0. Gate: policy risk (decide before any code)

AdMob and Google Play both ban monetizing apps that **give access to copyrighted
content without permission**. On its own, AnMediaPlayer is a neutral player: the
user types a server address, like VLC or Kodi. These parts change that:

| Feature | Why it's a risk |
|---|---|
| Suggested servers (`SuggestedServersScreen`, `ServerApi` catalog by ISP) | The app itself points users to BDIX FTP servers full of commercial movies and series |
| OMDb posters and ratings on Home | Store screenshots and reviewer sessions show Hollywood titles front and center |
| "Share servers I add" | Grows that catalog from user submissions |

If a reviewer decides the app is for piracy, the result can be **the whole AdMob
account getting disabled** (every app on it, devnerd.xyz included), not just this app.

**Options:**
1. **Remove the catalog from builds that show ads** (recommended). Ads go in a `play`
   flavor with no suggested servers and no default server list. Store screenshots use
   your own NAS or public-domain test media.
2. **Keep the catalog and run ads anyway.** Highest revenue, and also the highest risk
   to the AdMob account.
3. **Don't run ads.** Use a one-time "Supporter" purchase or donations instead
   (see §6). There is no AdMob risk; the Play listing risk from the catalog still applies.

Pick one before anything else is built.

---

## 1. Rules: where ads never go

- **Never during playback.** That covers the player, PiP, Chromecast control, and
  the autoplay "next episode" countdown.
- **Never on the App lock screen**, and never right after an unlock.
- **Never on TV / Leanback.** AdMob doesn't support Android TV; `isTvDevice()` turns
  ads off entirely.
- **No app-open ads.** They clash with App lock and with resuming a movie.
- **No ads offline** (Downloads → On this device with no network): just skip the slot,
  no empty box.
- An ad must never shift a list while the user is scrolling or reaching for a tap target.

---

## 2. Placements

| # | Where | Format | Rule | Notes |
|---|---|---|---|---|
| P1 | Home, between "Continue watching" and "Bookmarks" | Native (card, same size as a shelf row) | 1 per Home | Styled like the app's cards, with an "Ad" label |
| P2 | Browser list/grid | Native row/tile | After row 8, then every 25 rows; none in folders with fewer than 10 items | Ad tile matches the grid cell size, so it doesn't break layout |
| P3 | Servers screen, Downloads screen | Adaptive anchored banner above the nav bar | Always while the screen is visible | Not on Settings, Connect or Series |
| P4 | After closing the player | Interstitial | Only if the user watched ≥ 10 min, at most 1 per 30 min, at most 3 per day, never between autoplayed episodes | Preload when playback starts; show after `BackHandler` saves progress |
| P5 | Downloads: "Download faster" | Rewarded (optional) | User taps it | Gives 4 parallel downloads instead of 2 (`MAX_ACTIVE`) for 24 h. Nothing essential sits behind an ad |

Start with P1–P3. Add P4 only if retention holds (see §7). P5 is optional.

---

## 3. Consent and privacy

- **UMP SDK** (Google User Messaging Platform): get consent before `MobileAds.initialize`.
  Needed for EEA/UK users; it's harmless elsewhere.
- Settings → SECURITY & PRIVACY: add **"Ad privacy choices"**, shown when
  `ConsentInformation.privacyOptionsRequirementStatus == REQUIRED`.
- Manifest: the `com.google.android.gms.permission.AD_ID` permission is added by
  play-services-ads; declare it in Play Console.
- Play Console **Data safety**: add Device or other IDs, App interactions, Diagnostics
  (collected by the ads SDK, shared for advertising).
- **Privacy policy**: update the AnMediaPlayer page on devnerd.xyz/manage to cover
  AdMob, advertising ID and UMP (use `/app-publishing`).
- Content rating: answer "Contains ads: yes" in Play Console.
- Set the maximum ad content rating to **T** (`RequestConfiguration.setMaxAdContentRating`).

---

## 4. Technical design

**Dependencies**
- `com.google.android.gms:play-services-ads`
- `com.google.android.ump:user-messaging-platform`
- (P5/§6) `com.android.billingclient:billing-ktx`

**Build**
- `APPLICATION_ID` meta-data in the manifest from `local.properties` (same pattern as the
  OpenSubtitles key).
- Debug builds always use Google's **test ad unit IDs**; real IDs only in release.
- If option 1 in §0 is chosen: add `foss` (no ads, has catalog) and `play` (ads, no
  catalog) product flavors.
- R8/minify: play-services-ads ships its own keep rules; check the release build.

**Code (new package `ads/`)**

| File | Job |
|---|---|
| `AdsGate.kt` | One place that answers "may I show an ad here?": consent OK, not TV, not Supporter, not locked, online, frequency caps. Caps stored in DataStore (`lastInterstitialAt`, `interstitialsToday`) |
| `AdsInit.kt` | UMP consent flow from `MainActivity.onStart` (after the App lock unlock), then `MobileAds.initialize` on a background thread |
| `NativeAdCard.kt` | Compose wrapper (`AndroidView` + `NativeAdView`) in Home-card and Browser-row/tile layouts; uses theme colors and Manrope |
| `NativeAdPool.kt` | Preloads 2–3 native ads, hands them out, destroys them on screen dispose; refills in the background |
| `BannerAd.kt` | Adaptive anchored banner; pauses/resumes with the lifecycle |
| `InterstitialManager.kt` | Preloads on player start, shows from `PlayerHost` on exit if `AdsGate` allows |

**Where it hooks in**
- `HomeScreen`: insert a `NativeAdCard` slot between shelves.
- `BrowserItems` (lazy list/grid): insert ad items at fixed indexes with stable keys
  (`"ad-8"`, `"ad-33"`), so scroll position and item animations stay stable.
- `App.kt` Scaffold: banner above the `NavigationBar` on the Servers and Downloads routes only.
- `PlayerHost`: interstitial on close, after progress is saved.
- `SettingsScreen`: "Ad privacy choices", and "Remove ads" if §6 is done.

---

## 5. AdMob setup (in the console)

Use `/app-publishing` (AdMob section):
1. Add app "An Media Player" (Android, not yet on Play → link it after release).
2. Create ad units: `home_native`, `browser_native`, `servers_banner`,
   `downloads_banner`, `player_exit_interstitial`, (`downloads_rewarded`).
3. Turn on UMP GDPR message in Privacy & messaging.
4. Add `app-ads.txt` to devnerd.xyz.

---

## 6. "Remove ads" (Supporter) purchase

- One-time in-app product `supporter`, about ৳300 / $2.99, using Play Billing.
- Removes every ad and unlocks P5's perk permanently.
- `AdsGate` reads the entitlement, cached in DataStore and re-checked with
  `queryPurchasesAsync` on startup.
- Settings: "Remove ads" row; it shows "Supporter ✓" once bought.

This is also the whole monetization plan if §0 option 3 is chosen.

---

## 7. Rollout and measurement

| Phase | Scope | Test on device |
|---|---|---|
| A | §0 decision, flavors (if needed), UMP consent, `AdsGate`, privacy policy + Data safety | Consent form shows (use a debug EEA geography), no ads on TV emulator |
| B | P1 Home native + P3 banners | Test ads load; no layout jump; dark + light theme; offline hides the slot |
| C | P2 Browser native | Scroll 200-item folder: no jank, ad keys stable, grid/list both OK |
| D | P4 interstitial with caps | Watch < 10 min → no ad; ≥ 10 min → one ad; second within 30 min → none; autoplay chain → none |
| E | §6 Supporter purchase (+ P5 optional) | License test account: buy → ads gone after restart |

Watch in Firebase/Play Console for 2 weeks after each phase: day-1/day-7
retention, session length, crash-free rate, uninstalls, ratings mentioning ads, and
AdMob eCPM per unit. If retention falls by more than 5 %, remove P4 first.

---

## 8. Open questions

1. §0: which option (remove catalog from ad builds / keep it / no ads)?
2. Is the Supporter purchase wanted, and at what price?
3. Is P5 (rewarded download speed) wanted?
4. Is the app already linked to an AdMob account and a Firebase project?

---

## 9. Implemented (test ads)

Built on 2026-11-30 with Google's test ad IDs and checked on a OnePlus 9. AdMob's native ad
validator reported "No implementation issues found" on every slot.

| Slot | Where | Style |
|---|---|---|
| P1 `HOME` | Home, between Continue watching and Bookmarks (hidden on the empty first-run screen) | Card: media + icon, headline, button |
| `BROWSER_ITEM` | Browser list (row) and grid (one 2:3 cell), 2nd position. The grid cell is added only once an ad has loaded | Row / Tile |
| `BROWSER_BAR` | Pinned under the browser list/grid | Bar |
| `DOWNLOADS_ITEM` | Downloads list, 2nd position (needs ≥ 1 item) | Row |
| `DOWNLOADS_BAR` | Pinned at the bottom of Files (both tabs) | Bar |
| `PLAYER_PAUSE` | Centre of the player while paused (after 0.6 s). Prev/-10/Play/+10/Next move beside the seek bar; ✕ closes it until the next pause. Not in Cinema layout, PiP, lock, TV | Card |
| P4 `PlayerExitAd` | Interstitial on closing the player: ≥ 10 min watched since the last one, ≥ 30 min apart, ≤ 3/day, never between episodes. Debug: 30 s watched, 1 min apart | Interstitial |

Code: `app/src/main/java/xyz/devnerd/anmediaplayer/ads/` (`Ads`, `NativeAds`, `NativeAdSlot`, `PlayerExitAd`).
Consent: UMP runs once App lock is open; "Ad privacy choices" appears in Settings when required.

### Adding the real IDs

Debug builds always use test IDs. Release builds read these from `local.properties`
and fall back to the test IDs for any that are missing:

```properties
admob.appId=ca-app-pub-XXXXXXXXXXXXXXXX~YYYYYYYYYY
admob.nativeHome=ca-app-pub-XXXXXXXXXXXXXXXX/1111111111
admob.nativeBrowser=ca-app-pub-XXXXXXXXXXXXXXXX/2222222222
admob.nativeDownloads=ca-app-pub-XXXXXXXXXXXXXXXX/3333333333
admob.nativePlayer=ca-app-pub-XXXXXXXXXXXXXXXX/4444444444
admob.interstitial=ca-app-pub-XXXXXXXXXXXXXXXX/5555555555
```

Not done yet: §0 policy decision, privacy policy and Data safety updates, `app-ads.txt`, the Supporter purchase.
