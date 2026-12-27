<img src="clients/logo.svg" align="right" width="76" alt="WanderDial icon">

# WanderDial · 世界之声

**Turn the dial. Wander the world.**<br>
转动旋钮，漫游世界。

[简体中文](README.md)　|　**English**　·　[Official website](https://thehandsomecatwantsacutefish.github.io/WanderDial/en/)　·　[Listen now](https://thehandsomecatwantsacutefish.github.io/WanderDial/play/)　·　[Latest release](https://github.com/TheHandsomeCatWantsACuteFish/WanderDial/releases/latest)　·　[Report a problem](https://github.com/TheHandsomeCatWantsACuteFish/WanderDial/issues)

WanderDial (pronounced “Wander Dial”) is a free internet radio player with over 55,000 stations worldwide. Listen on **iPhone, iPad or desktop** with the web app (PWA), download the **Android, Windows or Linux** app, or install the **Chrome or Edge** extension. Catch local traffic reports on your commute, tune in to FIP from France while you work, or fall asleep to Jazz24. There are no in-app ads or accounts. The interface is available in **English and Simplified Chinese**.

All clients share a station catalog. WanderDial groups multiple streams for the same station into one entry and **automatically tries another stream if a connection fails**. You can browse and search offline. Live audio requires an internet connection.

<p align="center">
  <img src="docs/home-en.png" width="14%" alt="Discover stations on Android">
  <img src="docs/windows-en.png" width="44%" alt="Shared Windows and Linux player tuned to Jazz24">
  <img src="docs/extension-en.png" width="22%" alt="Browser extension playing Jazz24">
  <img src="docs/pwa-en.png" width="14.5%" alt="Mobile web app (PWA) playing Jazz24 above the station list">
  <br><sub>Android · Windows / Linux · Chrome / Edge · Web app (PWA)</sub>
</p>

## [Listen in your browser · Web app (PWA)](https://thehandsomecatwantsacutefish.github.io/WanderDial/play/)

WanderDial is a progressive web app (PWA). Open it on your phone or computer and pick a station to listen right away. No download is required. Browse by region or genre, save favorites, revisit recent stations, switch streams and set a sleep timer. Add WanderDial to your Home Screen to launch the player with one tap.

### Add WanderDial to your iPhone Home Screen

1. Open the [WanderDial player](https://thehandsomecatwantsacutefish.github.io/WanderDial/play/) in **Safari** and wait for the station list. If the link opens inside another app, switch to Safari first.
2. Tap **Share** (the square with an upward arrow). If you don’t see it in the toolbar, open the **Page Menu** and choose **Share**.
3. Scroll down and tap **Add to Home Screen**. If it’s missing, tap **Edit Actions** at the bottom of the list to add it.
4. Turn on **Open as Web App** if shown, then tap **Add**. Open **WanderDial** from your Home Screen and tap a station to listen.

[Step-by-step guide](https://thehandsomecatwantsacutefish.github.io/WanderDial/en/#iphone) · [Apple’s iPhone guide](https://support.apple.com/guide/iphone/iphea86e5236/ios)

On iPad, use the Share menu in Safari. On desktop, look for the install option in Chrome or Edge.

- **Stations and connectivity.** The web player lists only stations with HTTPS streams. Some broadcasters restrict browser playback or use unsupported formats. Once the catalog is cached you can search offline. Live radio always needs an internet connection.
- **Lock Screen and background playback.** On supported devices, pause and resume from the Lock Screen or Control Center. System restrictions can affect background playback and sleep timers.
- **Local data.** Favorites and settings stay on your device. Clearing site data can remove them.

## What’s new in 0.1.15

- **Take your stations to a new device.** Export favorites and custom stations, preview the changes and merge them on another device. Importing twice skips duplicates.
- **Find stations faster.** Search by dial frequency or type a station name without spaces. Each tab remembers its filters and scroll position.
- **Skip stations from the lock screen.** On supported devices, use the previous and next buttons on a headset or in system controls. Pausing keeps the original sleep deadline.
- **Set your own sleep timer.** Choose 1 to 240 minutes or add another 15 minutes while listening.
- **Recover from a brief outage.** If a working stream stalls while offline, the player waits up to 20 seconds for the connection to return. Pausing or stopping during the wait cancels the reconnect.

## Download and install

Upgrading from an earlier release? On Android, install over your existing app. On Windows, quit the old player, extract the new ZIP to a fresh folder and run `WanderDial.exe`. For Chrome or Edge, extract into the original folder and reload the extension to keep your favorites and settings.

**[Download the latest stable version from the WanderDial website](https://thehandsomecatwantsacutefish.github.io/WanderDial/en/#downloads)**. Download links and checksums update automatically after each release. The direct GitHub links below point to release 0.1.15.

| Platform | Release 0.1.15 | Installation |
| --- | --- | --- |
| Android 8.0 or later | [Signed APK](https://github.com/TheHandsomeCatWantsACuteFish/WanderDial/releases/download/v0.1.15/WanderDial-0.1.15.apk) | Open the APK on your phone and follow the installation prompts. |
| Windows 10 / 11 x64 | [Portable ZIP](https://github.com/TheHandsomeCatWantsACuteFish/WanderDial/releases/download/v0.1.15/WanderDial-Windows-x64-0.1.15.zip) | Extract the entire archive and run `WanderDial.exe`. Keep the DLLs and the `ui` folder alongside it. |
| Linux x86-64 | [AppImage](https://github.com/TheHandsomeCatWantsACuteFish/WanderDial/releases/download/v0.1.15/WanderDial-0.1.15-x86_64.AppImage) | Make the portable file executable, then launch it. |
| Ubuntu / Debian amd64 | [DEB](https://github.com/TheHandsomeCatWantsACuteFish/WanderDial/releases/download/v0.1.15/WanderDial-0.1.15-amd64.deb) | Install with APT and open WanderDial from the applications menu. |
| Chrome / Edge on desktop | [Extension ZIP](https://github.com/TheHandsomeCatWantsACuteFish/WanderDial/releases/download/v0.1.15/WanderDial-Chrome-Edge-0.1.15.zip) | Extract the ZIP to a permanent folder and follow the steps below. |

[Release notes and source](https://github.com/TheHandsomeCatWantsACuteFish/WanderDial/releases/tag/v0.1.15) · [SHA-256 checksums](https://github.com/TheHandsomeCatWantsACuteFish/WanderDial/releases/download/v0.1.15/SHA256SUMS.txt) · [Desktop guide in Chinese](docs/desktop.md)

The Windows app requires .NET Framework 4.8 and the [WebView2 Runtime](https://developer.microsoft.com/microsoft-edge/webview2/). The executable is unsigned, so Windows may display an unknown publisher warning.

**Install on Linux**

Choose one option in your download directory. Use the **DEB** on Ubuntu 24.04 or other systems that restrict user namespaces. The AppImage requires user namespaces. If only FUSE is missing, append `--appimage-extract-and-run` to the launch command.

```sh
# Ubuntu / Debian
sudo apt install ./WanderDial-0.1.15-amd64.deb
```

```sh
# AppImage
chmod +x WanderDial-0.1.15-x86_64.AppImage
./WanderDial-0.1.15-x86_64.AppImage
```

**Install the browser extension**

1. Open `chrome://extensions` in Chrome or `edge://extensions` in Edge.
2. Enable **Developer mode**, choose **Load unpacked**, and select the folder that directly contains `manifest.json`.
3. Pin **WanderDial** to your toolbar. Click the icon to listen or use the expand button in the upper right to open the full player. The extension is not yet listed in either browser store. Keep the extracted folder in place.

## Change the language

WanderDial follows your system language by default. The extension follows the browser’s display language. WanderDial uses Simplified Chinese for Chinese locales and English for all other locales.

- **Android** — Tap **＋** → **Language · 界面语言**. You can also tap the app name in the upper left and select **Language**.
- **Windows, Linux, browser extension and web player** — Open **Settings** (设置与更新) and use the language selector at the top.

Choose **System default**, **简体中文**, or **English**. Each client remembers its choice. Region names, genres, and controls change with the interface. Station names, custom names, favorites, and history stay intact. Upgrade the application itself to get this feature. For an unpacked extension, extract the new files over the original folder and reload it from the extensions page.

## Start listening

- **Find a station.** Open **Worldwide** to choose a country or region. Select **China** for a second regional filter. You can search for **Hong Kong, China**, **Macao, China**, or **Taiwan, China** by the full name shown in the region list. Search by station, place, or genre. Try `英国 BBC` to find BBC stations in the UK. On desktop, press `Ctrl+K` to search.
- **Switch streams.** Select the two arrows (⇄) next to the heart to choose another stream for the same station. If audio fails to start or stalls for 5 seconds, WanderDial tries the next stream. A station with only one stream gets one retry. If all streams fail, select **Try again** or **Choose a stream**. Single-stream stations offer **Try again**. You can still press and hold a station on Android or use **···** to see details.
- **Save a station or set a timer.** Tap the heart to add a favorite. Open **Favorites** or **Recent** to find it again. Tap the moon for a preset or enter 1 to 240 minutes. You can add 15 minutes when 225 minutes or less remain.
- **Listen in the background.** Android supports system media controls. Use the tray to restore the window or stop playback on Windows and supported Linux desktops. Without a tray, Linux keeps the window in the taskbar. You can close the extension popup and keep listening while the browser stays open.
- **Add a station.** Use **＋** to enter an HTTPS stream URL or import a UTF-8 M3U station list. The web player requires HTTPS. Other versions also accept HTTP. Each import can contain up to 1,000 stations in a file of up to 1 MB. For an HLS stream, paste the stream URL directly.

### Search and playback tips

**Change stations from your headphones or lock screen.** Use the system’s previous and next track buttons while listening. To switch streams for the same station, use ⇄ in the player. Pausing from system controls keeps the original sleep deadline. Available controls depend on the device, operating system and browser.

**Find a station by name or frequency.** Try `CNR3`, `CNR 3`, `BBCWorldService` or `FM103.9`. Once the full catalog loads, you can also search Favorites and Recent by catalog aliases and frequencies. If no stations match, **Clear filters** keeps your search text so you can look in a wider area. Switching tabs and coming back restores your place when possible.

To edit a custom station, long-press its row on Android or open **⋯** on other clients. Choose **Edit custom station**. Renaming keeps the audio playing. After changing the URL, press Play to reconnect. Favorites and history follow the edit. To clear listening history, use **Clear** under **Recent** on Android or **Clear listening history** in Settings on other clients.

### Backup and restore

Open **＋ → Backup and restore** on Android or **Settings** on other clients. Choose **Export backup** and transfer `WanderDial-backup.json` to your new device. Choose **Restore backup**, review the counts and select **Merge stations**. Existing stations stay in place. Importing twice adds no duplicates. Verify the restored lists before removing the old app.

The file excludes listening history. Custom URLs are stored in plain text and may contain private tokens. Keep the file private. The receiving app skips unavailable catalog entries. The PWA also skips HTTP-only stations. Both devices need a version with backup support.

### Desktop keyboard shortcuts

Use these in the player window or extension popup. Text fields and menus keep their usual behavior. When a button has focus, Space activates it.

| Key | Action |
| --- | --- |
| `←` / `→` | Previous / next station |
| `Space` | Play or stop |
| `M` | Mute or unmute |
| `Ctrl+K` | Focus search and select the current text |

## Where the stations come from

WanderDial builds its directory from the public [Radio Browser](https://www.radio-browser.info/) catalog. These figures describe the **snapshot bundled with 0.1.12 through 0.1.15**, dated December 16, 2026. Counts change as the catalog updates.

| Coverage and test reports | Stations | Streams | Stations with backups |
| --- | ---: | ---: | ---: |
| [China (CN)](docs/CN-check.md) | 1,412 | 2,332 | 517 |
| [Other regions](docs/world-check.md) | 54,036 | 59,715 | 4,505 |
| **Total** | **55,448** | **62,047** | **5,022** |

### How updates work

[GitHub Actions](https://github.com/TheHandsomeCatWantsACuteFish/WanderDial/actions/workflows/catalog.yml) is scheduled to check existing streams and new candidates every Sunday at 19:37 UTC. The checks decode a short audio sample and, for HLS, verify that the live playlist advances. New streams must pass before they enter the catalog. One failed check moves an existing stream down the list. Removal requires repeated failures. See the [catalog maintenance guide in Chinese](docs/updates.md) for the safeguards.

With automatic updates enabled, WanderDial checks when you open or return to it and waits 24 hours after a successful check. If a network request fails, Android and the Chrome / Edge extension can retry the next time you open or return to the player after 15 minutes. You can check manually at any time. If the catalog has changed, the client downloads about 6 MB and verifies the new file before switching. If the update fails, the local catalog stays available. **Catalog updates do not require reinstalling WanderDial.** Cached updates to the web player take effect after you close all open player tabs. Other clients require a new download for app upgrades.

You can check manually, see the last check time, or turn off automatic updates on any platform. On Android, tap **＋** or **WanderDial** at the top, then choose **Station updates**. On Windows, Linux, in the extension or in the web player, open **Settings**.

**Station updates** (mirror and offline imports require 0.1.8 or later)

- Choose **＋ → Station updates** on Android or **Settings** on Windows, Linux and in the extension. Select **Update now** at any time, even with automatic checks off.
- **Automatic** tries GitHub first and switches to jsDelivr if needed. Choose **GitHub direct** or **jsDelivr mirror** to use just one source. The mirror may lag behind GitHub. Availability varies by network.
- If neither source is reachable, ask someone you trust to [download the latest offline file](https://github.com/TheHandsomeCatWantsACuteFish/WanderDial/releases/download/catalog-v1/WanderDial-stations.airdial) and send you `WanderDial-stations.airdial`. Choose **Import file** or **Import offline file**. The import works offline and keeps custom stations. Use **＋** to import personal M3U playlists separately.

## Privacy and feedback

Searches, favorites, listening history, and custom stations stay on the device. They do not sync across devices. When WanderDial recognizes a saved station after an update, it uses the new streams. It keeps custom stations and unmatched entries.

- Your device connects directly to the broadcaster. WanderDial has no analytics service and does not record or relay programs. Broadcasters and their providers receive network information such as your IP address. Some streams use unencrypted HTTP. Prefer HTTPS and import only trusted lists.
- Online checks contact GitHub and its file servers or jsDelivr, depending on the selected source. The extension needs HTTP and HTTPS host permissions to retrieve streams and HLS segments across many domains. It does not read web pages or browsing history.
- Stations may go offline or restrict access by region. Genre labels come from station names and tags, and stations with similar names can be grouped incorrectly. [Open an issue](https://github.com/TheHandsomeCatWantsACuteFish/WanderDial/issues/new) with the station name, region, platform, stream hostname, and what happened. Omit personal information, private URLs, and access tokens.

## Build and maintain WanderDial

[Player development and regression testing](docs/development.en.md) · [中文](docs/development.md)

The repository includes the Android app in `app/`, the shared Windows, Linux and extension interface and player in `clients/`, and catalog tools in `scripts/`. The bundled `app/src/main/assets/stations.pack` is a gzip-compressed SQLite database. You can build all clients without scanning the stations again.

<details>
<summary><strong>Build Android, Windows, Linux and the browser extension</strong></summary>

### Android

Install JDK 17, Android SDK Platform 36, and Build Tools 35.0.0. Open the repository root in Android Studio or set `JAVA_HOME` and `ANDROID_HOME` and run the following command.

```powershell
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug assembleRelease
```

On Linux and macOS, replace `.\gradlew.bat` with `./gradlew`. Robolectric tests cover search, pagination, imports, persistence, rendering, stream fallback, and the sleep timer. Test previews are in `app/build/previews/`.

- The debug build is `app/build/outputs/apk/debug/app-debug.apk`. Its package name ends in `.debug`.
- The unsigned release is `app/build/outputs/apk/release/app-release-unsigned.apk`.

### Web player (PWA)

With Node.js 24, run `npm ci --prefix clients --ignore-scripts` and `node clients/build-pwa.mjs`. Serve `build/site/play/` from its own HTTPS subdirectory. The build extracts HTTPS streams and bundles the first 100 stations with the player. The full web catalog downloads in the background and goes into IndexedDB after verification. The service worker caches the player and offline import tools, leaving the catalog to the app. Live streams are never cached. Updates still work via the GitHub `airdial-data` branch, jsDelivr or an offline file.

After building the website, run `npx playwright install chromium webkit` and `node test-pwa.mjs` from `clients` to check installation guidance, languages, fallback and offline startup.

### Linux x86-64

Use Node.js 24, npm, curl, unzip, dpkg and squashfs-tools. Run these commands from the repository root to create both packages in `out/linux/`. The app shares `clients/ui/` with Windows. See the [Linux workflow](.github/workflows/linux.yml) for dependencies and playback tests for both formats.

```sh
npm ci --prefix clients --ignore-scripts
node --test clients/linux/test.cjs
bash clients/linux/build.sh
```

### Windows and the extension

On Windows x64, install Node.js 24 and .NET Framework 4.8. Run these commands from the repository root to create both ZIP files in `out/`.

```powershell
npm ci --prefix clients
./clients/build.ps1
```

To build just the extension, install the dependencies and run `node clients/build.mjs`. Load the unpacked extension directory from `out/`. The [desktop guide in Chinese](docs/desktop.md) covers the live playback tests.

</details>

<details>
<summary><strong>Rebuild the station catalog from scratch</strong></summary>

The [Radio catalog workflow](.github/workflows/catalog.yml) handles routine updates. To regenerate the bundled snapshot, use Python 3.11 or newer. The final command writes to `app/src/main/assets/stations.pack`. The first step retrieves entries marked available by the [Radio Browser API](https://api.radio-browser.info/). Add `--input stations.json` to use an existing JSON array. The checks cover China first, then the remaining regions.

```sh
python scripts/catalog.py --save-export out/stations.json
python -m pip install aiohttp av numpy Babel
python scripts/probe_cn.py out/raw.pack out/check.jsonl
python scripts/probe_cn.py out/raw.pack out/check.jsonl --attempt 2 --all
python scripts/probe_cn.py out/raw.pack out/check.jsonl --attempt 3
python scripts/filter_cn.py out/raw.pack out/check.jsonl out/cn.pack out/report.csv
python scripts/probe_world.py out/cn.pack out/world.jsonl
python scripts/probe_world.py out/cn.pack out/world.jsonl --attempt 2 --jobs 48 --timeout 18 --connect 10
python scripts/probe_world.py out/cn.pack out/world.jsonl --attempt 3 --jobs 40 --timeout 20 --connect 12
python scripts/test_world.py
python scripts/filter_world.py out/cn.pack out/world.jsonl app/src/main/assets/stations.pack out/streams.csv out/regions.csv --export out/stations.json
```

Use new export and log filenames for each rebuild. Reuse the same log across attempts for a given region set. Repeat the same command to resume an interrupted run. Wait at least a minute between attempts and add a fourth or fifth pass if needed. Lower `--jobs` and `--host-jobs` to reduce concurrency. With `probe_world.py`, use `--system-proxy` to use the system HTTP proxy.

A full scan consumes considerable bandwidth and results depend on the network and time of day. Before publishing, review reports, aliases, session parameters, and changed URLs. Run `python scripts/update_catalog.py check`. Update the expected counts in Android tests, `CatalogUpdates.BUNDLED_REVISION` and the bundled digest and revision in `clients/ui/catalog.js`, then rebuild and test. Keep raw exports and per-stream logs local.

</details>

<details>
<summary><strong>Sign and publish a release</strong></summary>

Separate workflows handle the [Android build](.github/workflows/android.yml), [Linux builds and playback tests](.github/workflows/linux.yml), [catalog updates](.github/workflows/catalog.yml), and [package publishing](.github/workflows/publish.yml). Keep signing keys local. Sign the release APK in Android Studio or run `./scripts/sign.ps1` on Windows after building it.

Use `./scripts/sign.ps1 -Initialize` only when creating signing credentials for a new app. Reuse the original credentials for upgrades and increment the version in `app/build.gradle`. Credentials default to `.android/airdial-signing` under the current user's home directory. Back up keys and passwords securely in encrypted storage. Never commit them or attach them to releases.

On a physical phone, test lock-screen playback, Bluetooth disconnection, incoming calls, poor connectivity, and the sleep timer. Verify the signed packages and SHA-256 checksums. The version, filenames, input commit, and digests in the publishing workflow must match the release files.

</details>

## Credits and rights

Thanks to the [Radio Browser community](https://www.radio-browser.info/) for the public directory. WanderDial uses [AndroidX Media3](https://developer.android.com/media/media3/session/background-playback) on Android and components including WebView2, Electron, hls.js and sql.js on desktop. See [third-party notices](docs/NOTICE.md). The project has not yet specified a license for its original code.

The directory's terms do not cover broadcasts, station names, or trademarks. WanderDial respects subscriptions, sign-in requirements, and regional restrictions. Follow local rules and station terms, and check permissions before redistribution. Rights holders can request corrections or removal through [Issues](https://github.com/TheHandsomeCatWantsACuteFish/WanderDial/issues).
