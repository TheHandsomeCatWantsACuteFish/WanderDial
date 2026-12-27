# Player development and regression testing

[中文](development.md) · [Build all clients](../README.en.md#build-and-maintain-wanderdial)

This guide covers playback behavior, builds and regression tests for WanderDial 0.1.15.

## Where to make changes

| Feature | Android | Windows, Linux, extension and PWA |
| --- | --- | --- |
| Playback, stream selection, offline recovery and sleep | [RadioService.java](../app/src/main/java/org/airdial/radio/RadioService.java) | [player.js](../clients/ui/player.js) |
| Station list, controls and timer menu | [MainActivity.java](../app/src/main/java/org/airdial/radio/MainActivity.java) | [app.js](../clients/ui/app.js) and [style.css](../clients/ui/style.css) |
| M3U import | [Library.java](../app/src/main/java/org/airdial/radio/Library.java) | `playlistTitle` and the file input handler in [app.js](../clients/ui/app.js) |
| Custom stations, favorites and history | [Library.java](../app/src/main/java/org/airdial/radio/Library.java) | [library.js](../clients/ui/library.js) handles persistence. [app.js](../clients/ui/app.js) handles edits and window updates. |
| Search and navigation | [StationSearch.java](../app/src/main/java/org/airdial/radio/StationSearch.java), [Catalog.java](../app/src/main/java/org/airdial/radio/Catalog.java) and [Station.java](../app/src/main/java/org/airdial/radio/Station.java) | `searchTerms` and `matchesSearch` in [catalog.js](../clients/ui/catalog.js), plus `filter` and `step` in [app.js](../clients/ui/app.js) |
| Backup and restore | [Backup.java](../app/src/main/java/org/airdial/radio/Backup.java) | [backup.js](../clients/ui/backup.js) and the [shared test fixture](../app/src/test/resources/backup-v1.json) |
| Translations | [English](../app/src/main/res/values/strings.xml) and [Chinese](../app/src/main/res/values-zh/strings.xml) | [language.js](../clients/ui/language.js) |

The extension uses [worker.js](../clients/ui/worker.js) to serialize commands and an offscreen document to play audio. The popup can close at any time. Keep playback deadlines independent of its UI. The PWA reuses one audio element and distinguishes a system pause from an explicit stop. Edit the source files, then regenerate the clients under `out/` and `build/site/play/`.

## Behavior to verify

| Scenario | Expected result |
| --- | --- |
| Tap a stalled station again four seconds into startup | The original five-second deadline stays in effect. Explicitly picking a stream with ⇄ still starts a new connection. |
| No playback progress for five seconds while online | Try the next stream. Retry a single stream once. A hard error can trigger an earlier switch. |
| A working stream stalls and the device reports that it is offline | Wait up to 20 seconds from detection without cycling through every URL. A network change alone should leave working audio alone. |
| Connectivity returns during the wait | Reconnect to the same stream, using a replacement if a catalog update removed that URL. After the wait expires, show a network error and require a manual retry. |
| Stop, pause via system controls, select another station or let the sleep timer expire during the wait | A late network event, media callback or page wake must not restart the old station. |
| Set seven minutes, then add 15 minutes after 30 seconds | Stop 22 minutes after the first setting. Changing stations retains the deadline. Canceling the timer keeps playback running. |

Android checks for a default network when playback stalls, then checks once per second during the wait. The shared player uses `navigator.onLine` and the `online` event. A router can stay connected even if a broadcaster is unreachable. In that case the usual stream fallback rules apply.

The custom duration accepts whole minutes from 1 to 240. Add 15 minutes when at most 225 minutes remain. Android uses `SystemClock.elapsedRealtime()`. The shared player stores an absolute deadline in `until`. Check expiration before reconnecting after suspension. Always extend the original deadline because the display rounds up to the next minute.

## Headphones, lock screen and media keys

While playing or connecting, previous and next track cycle through stations. The ⇄ control changes the stream for the current station. System pause keeps the station, stream and sleep deadline. Skip commands should have no effect while paused. System stop cancels the timer. Check that a late catalog lookup or network event cannot restart playback after pause or timer expiry.

| Client | How the player selects a station |
| --- | --- |
| Android | `RadioService.RadioControls` routes Media3 skip commands to `MainActivity.step` in the foreground. When the activity stops, the service keeps the filtered order of personal lists. In Discover it queries the full catalog by region, genre and search text, including pages the user has yet to scroll to. |
| Windows, Linux and PWA | `player.js` sends media keys to the same `step` function in `app.js` as the on-screen buttons. Both apply pending search input. The PWA ignores skips during an audio session interruption. The desktop player reconnects to the live stream on resume. |
| Chrome / Edge | At playback start the popup passes ordered personal station IDs or Discover filters to the offscreen player. The player skips deleted entries. On the first Discover skip, `media-queue.js` reads the local catalog and caches matching rows. The queue survives closing the popup during playback. |

The browser can reclaim the extension audio document during a long pause. If the window still has the paused state, manual resume checks the original deadline first. Losing the entire session can also lose the timer. Check which buttons the target OS and headset actually deliver.

Run [test-media.mjs](../clients/test-media.mjs) to exercise preferred streams, wraparound, deletions, rapid skips and pause during lookup in an offline extension with simulated media keys. The desktop suite checks resuming in the app after a system pause. Android's `RadioTest` uses a loopback server with no public streams.

## Search, filters and navigation

Normalize input with Unicode NFKC and lowercase it. Name matching also tries a form without spaces, hyphens or periods for queries containing Latin letters. Keep station IDs, display names and URLs intact. Frequency searches depend on the labels and keywords actually present in the catalog.

| Check | Expected behavior |
| --- | --- |
| Search for `CNR3`, `cnr 3`, `ＣＮＲ－３` and `BBCWorldService` | The first three find CNR-3 音乐之声. The last finds BBC World Service. |
| Favorite 北京交通广播 and look up `FM1039`, `ＦＭ１０３．９`, `103.9 FM` and `103.9MHz` | Once the bundled catalog is ready, the station matches in Discover and in any saved list containing it. Bare numbers retain their literal meaning. |
| Type a query and immediately skip or shuffle | Apply the latest input first. An empty result leaves playback alone. Shuffle avoids the current station when other matches exist. |
| Switch tabs and return | Restore the first visible station and scroll offset when possible. On Android, leaving search returns to the previous list. The shared UI keeps each tab’s search and filters in the current window. Selecting the active tab again resets it. |
| Search while a region and genre exclude all matches | **Clear filters** removes those restrictions and keeps the query. Offer **Clear search** if the query alone has no matches. |

Android reads `keywords` from SQLite and refreshes saved entries when the catalog opens. The shared player looks up each saved station by ID. Personal backups exclude the index. A station with no catalog match remains searchable by its saved fields. Run Android catalog queries off the main thread and reject stale search and navigation callbacks. The input delay is 220 ms on Android and 120 ms elsewhere. Search, Enter and navigation commands apply pending input immediately.

Run [test-search.mjs](../clients/test-search.mjs) for offline extension search, scroll restoration, filter reset and rapid navigation. Android uses `RadioTest` for catalog and saved entries, shuffle and returning from search. The PWA suite checks frequency and name searches in Chromium and WebKit.

## Custom stations and history

Long-press a station on Android or open **⋯** on its row on other clients. Select **Edit custom station**. A custom station uses its first URL as its ID. A catalog station uses its region code and name. Both can share a stream URL. Editing or deleting a custom station must leave the catalog entry alone.

| Scenario | Expected result |
| --- | --- |
| Favorite and play a custom station, then rename it or import a new name for the same URL | Audio continues. Favorites, history and the player show the new name. Preserve alternate streams and the last working stream. |
| Enter a URL already in use by another custom station or submit an outdated form from a second window | Warn the user and keep existing entries intact. Saving a new URL stops the old connection and timer. Only Play opens the new URL. |
| Remove the current custom station | Ask for confirmation. Stop playback and pending retries. Remove the matching favorite and history entry. Keep any catalog station sharing its URL. |
| Close the extension popup during startup, let playback start, stop it, then reopen | The station appears in history. A subsequent failed or canceled connection leaves the last successful selection intact. |
| Clear history while listening, then reopen the popup | Playback continues. History stays empty until the next deliberate play. Favorites and custom stations remain available. |

Android saves the affected lists together with one `SharedPreferences.Editor.apply()` and keeps 80 recent entries. The shared player keeps 100. In the extension, [audio.html](../clients/ui/audio.html) loads `library.js` and the audio owner writes `recent` and `last` on the `playing` event. Reopening the popup reads the current state without recording another listen. The PWA uses the `wanderdial:` storage prefix. Clearing history also clears remembered stream choices.

`localStorage` has no multi-key transactions. On a failed write, `saveLibrary` tries to restore the earlier values in reverse order and skips entries another window has since changed. Revoked permissions and concurrent writes can prevent a full rollback. Data stays local to the current profile.

Run `test-listening.mjs` below for two-window edits, quota errors, popup closure and history clearing. Use `test-offline.mjs` for eviction and shared URLs. Run `test-background.mjs` to confirm that deleting a station still cancels retries when the browser has reclaimed the audio document.

## Backup and restore

Open **＋ → Backup and restore** on Android or **Settings → Favorites and custom stations** on other clients. The UTF-8 file `WanderDial-backup.json` has a 4 MiB limit. Each list accepts up to 5,000 entries. A station can have up to 128 streams. Processing stays on the device. Custom URLs may include private tokens. Never commit a real user backup.

```json
{
  "format": "WanderDial",
  "version": 1,
  "custom": [{"name": "My FM", "urls": ["https://example.org/live"]}],
  "favorites": [{"code": "CN", "name": "北京交通广播"}, {"custom": 0}]
}
```

- Catalog favorites contain only a region code and name. Resolve them using the full local catalog and known aliases. Skip missing entries. A backup cannot provide alternate URLs for catalog stations.
- Custom favorites refer to a zero-based index in `custom`. Preserve the local entry for a matching first usable URL. The PWA filters out HTTP streams. A station with no HTTPS streams and its favorite count as two skipped entries.
- Validate the format, version, limits, indices and URLs before previewing additions, duplicates and unavailable entries. Append new entries only after confirmation. Preview again if another window changes the counts. Restore leaves playback, history, volume, language and sleep settings alone. History and remembered stream choices are excluded from exports.
- Android uses the system document picker. The Windows and Linux hosts restrict downloads to JSON backups created by the local UI. Check file generation, host download handling and the final save dialog separately.

## Extension audio document loss

Play local audio in the expanded extension window, then close its offscreen document after playback begins. Keep the window visible. Every five seconds the visible player checks that a live audio document still exists. It should report the interruption, clear the timer display and retain the selection. Pressing Play should restart playback. A hidden window refreshes its state when visible again. During startup, the worker retains the original timeout and stream fallback behavior.

Use `test-listening.mjs` for this check. Muted browsers can reclaim the offscreen document. The test separates cold starts, clearing history during playback and delayed playback after popup closure. Verify sustained background playback on real devices as well.

## Local checks

Run these commands from the repository root with JDK 17, Android SDK 36, Node.js 24 and PowerShell 7. Skip dependency installation if already set up. The browser tests use temporary profiles, simulated playback and local audio fixtures.

```powershell
.\gradlew.bat testDebugUnitTest lintDebug assembleRelease
npm ci --prefix clients --ignore-scripts
./clients/node_modules/.bin/playwright.cmd install chromium webkit
node clients/test-streams.mjs
node clients/test-web-session.mjs
node --test clients/linux/test.cjs
node clients/build.mjs
node clients/test-desktop.mjs
node clients/test-layout.mjs
node clients/test-search.mjs
node clients/test-media.mjs
node clients/test-listening.mjs
node clients/test-backup.mjs
node clients/test-offline.mjs
node clients/test-background.mjs
```

- Find Android results under `app/build/reports/tests/testDebugUnitTest/index.html`. The outage test uses a silent loopback socket and simulates a previously successful playback sample.
- Run the two JavaScript clock tests independently for quick feedback. Start with `test-web-session.mjs` for wake or lock-screen bugs. The background test waits for eight silent streams in sequence and takes about a minute.
- To test Edge on Windows, set `$env:TEST_CHANNEL = 'msedge'` and rerun the layout, listening and background tests. Run `Remove-Item Env:TEST_CHANNEL` afterwards.
- PWA tests open both website home pages. Save the GitHub Release API response as `build/release.json` and put all five packages and `SHA256SUMS.txt` under `build/packages/`. The website build verifies them. If both home pages are already built and unchanged, run just the final two commands.

```powershell
python -m unittest discover -s website
python website/build.py build/release.json build/packages
node clients/build-pwa.mjs
node clients/test-pwa.mjs
```

The Android, extension and PWA tests read the same backup fixture. The extension suite also checks downloads, cancellation, repeated restores, concurrent edits and rejection of invalid files without changing local data. After building the Windows archive, run `./clients/test-windows.ps1 -Backup` to check a real WebView2 export. Verify cancellation and overwrite prompts manually.

## Manual checks

Play the second of three filtered stations and set a seven-minute timer. Lock the screen and use a headset to skip to the third station and then back around to the first. Pause from system controls and verify that skipping stays silent. Resume in the app and check that playback ends at the original deadline. Also try closing the extension popup, locking Android immediately after typing a search, and interrupting the iPhone PWA with a call.

Import this UTF-8 playlist and check that the title is `Radio, FM`. The sample URL only tests parsing. Importing an HLS media playlist with `#EXT-X-` tags should prompt the user to paste the live stream URL.

```m3u
#EXTM3U
#EXTINF:-1 group-title="Jazz, Blues",Radio, FM
https://example.org/live
```

Before release, check Wi-Fi and cellular handoff, incoming calls, headphone disconnection and sleep expiry while locked on an Android phone and an iPhone home-screen PWA. Confirm that reconnecting after a stop leaves the player silent. Include device, OS, language, initial stream number and steps in bug reports. Omit private URLs and access credentials.
