<p align="center"><a href="README.md">Русский</a> · <strong>English</strong></p>

<p align="center">
  <img src="design/efirno/Efirno.png" alt="Efirno" width="270">
</p>

<h1 align="center">Efirno · Live TV for Android and Android TV</h1>

<p align="center">
  Look up a show, find a local station or tune in to a channel from another country.<br>
  The channel catalogue is included. All you need is an internet connection. No account or in-app ads.
</p>

<p align="center">
  <a href="https://github.com/wendercurent/Efirno/releases/latest/download/Efirno.apk"><img alt="Download universal APK" src="https://img.shields.io/badge/Download_APK-2.2.0-63E6C6?style=for-the-badge&amp;labelColor=102833"></a>
  <img alt="Android 6.0 or later" src="https://img.shields.io/badge/Android-6.0%2B-63E6C6?style=for-the-badge&amp;labelColor=102833">
  <a href="LICENSE"><img alt="MIT License" src="https://img.shields.io/badge/License-MIT-63E6C6?style=for-the-badge&amp;labelColor=102833"></a>
</p>

<p align="center">
  <a href="#installation">Installation</a> ·
  <a href="#phone-and-remote-controls">Controls</a> ·
  <a href="https://github.com/wendercurent/Efirno/releases">All releases</a> ·
  <a href="https://github.com/wendercurent/Efirno/issues/new/choose">Report an issue</a>
</p>

[![Efirno TV home screen with the navigation rail, UK listings and quick picks](docs/screenshots/wide-en.png)](docs/screenshots/wide-en.png)

*Efirno 2.2.0 in TV mode. Select a TV screenshot to view it at 1920 × 1080.*

## Installation

| Choose one download | Best for |
| --- | --- |
| **[Universal · 46.8 MB](https://github.com/wendercurent/Efirno/releases/latest/download/Efirno.apk)** | TVs, streaming boxes, phones and tablets. Choose this if you are unsure |
| [ARM64 · 16 MB](https://github.com/wendercurent/Efirno/releases/latest/download/Efirno-arm64.apk) | A 64-bit Android system on ARM |
| [ARMv7 · 15.2 MB](https://github.com/wendercurent/Efirno/releases/latest/download/Efirno-armv7.apk) | A 32-bit Android system on ARM |

1. Open the APK. For the first install on a TV, you can use a USB drive and a file manager. If prompted, allow installs from that source for the installation.
2. Select the location next to the logo and choose your country. The default is Russia. Pick a region and feed time where available.
3. Tap a channel or press **OK** on the remote. Programme listings and signal checks load in the background.

**Upgrading from a previous release?** Install the APK over the previous official build to keep your favourites and settings. In 2.2.0, go to **Settings → About Efirno → Check for updates**. When an update is available, choose **Download and install**. Efirno downloads the universal APK from GitHub and checks its SHA-256 digest and signing certificate. Confirm the installation in Android. Future updates require no browser or USB drive.

Efirno runs on Android 6.0 or later, Android TV and Google TV. For a TV running Tizen or webOS, use an Android TV box. The interface follows your system language and supports English and Russian. Switch languages under **Settings → App → Language**.

## Find something to watch

- **Local channels.** The 2.2.0 catalogue includes over 11,000 channels. Narrow the list to a region, include national channels or pick a time-shifted feed. Availability varies by network and location.
- **Programme search.** Search for a film, series or show to find live and upcoming broadcasts over the next 24 hours. Voice search is available on supported devices.
- **Browse by time.** Find shows that started in the last 15 minutes, see what starts in the next 90 minutes or choose something that finishes within an hour.
- **My TV.** Keep favourites, view your history and build custom lists. Reorder channels to change the order in which the player switches between them.
- **World tour.** Open **Channels → World tour** to try a random station. Each switch takes you to another country and channel. After a minute of viewing, the country appears on your map in Settings. Press Back to return to your filters.

[![Channel catalogue with stream status and remote focus](docs/screenshots/channels-tv-en.png)](docs/screenshots/channels-tv-en.png)

In **Guide**, select a time and a channel. Set a reminder for an upcoming show to get a notification about five minutes before it starts. Times follow your device clock. Listings depend on the country and provider.

[![TV guide with hourly filters and programme listings](docs/screenshots/guide-tv-en.png)](docs/screenshots/guide-tv-en.png)

## Phone and remote controls

<p align="center">
  <img width="31%" src="docs/screenshots/home-en.png" alt="Home on a phone">
  <img width="31%" src="docs/screenshots/genres-en.png" alt="Genre and quality filters">
  <img width="31%" src="docs/screenshots/schedule-en.png" alt="Programme listings on a phone">
</p>

| Action | Phone | TV remote |
| --- | --- | --- |
| Play a channel | Tap the card | Press OK |
| Open channel options | Hold the card or tap ⋯ | Hold OK |
| Show player controls | Tap the video | Press OK |
| Switch channels | Swipe left or right | CH+ / CH− or ↑ / ↓ with controls hidden |

Remap the arrows under **Settings → App → Remote control**. Use the mini-player to keep watching while browsing the catalogue.

**If playback stalls**, open **Source** to try another stream or set a 480p, 720p or 1080p quality limit. **Settings → Playback** includes buffering options and stream diagnostics. **Signal found** means a source responded recently on your network. Playback also depends on regional restrictions and device codecs.

## Captions and translation

1. Use **CC** when a channel supplies captions. Adjust text size, font, colour, opacity, background and timing under **Subtitles**.
2. For channels without captions, open **Settings → Speech recognition**. Download a Vosk model for the spoken language or choose **From ZIP**. Select the installed model and pick **Auto** or **Always use speech recognition**. Recognition runs locally on player audio without using the microphone.
3. Under **TV guide**, install the Google Translate packs for your language pair. The same packs work with captions. You can show the original and the translation together.

Models are optional downloads. Recognition speed depends on the device. Captions and translations can lag or contain errors.

[![Speech recognition settings on TV, including light and extended models](docs/screenshots/speech-tv-en.png)](docs/screenshots/speech-tv-en.png)

**Family viewing.** Channels marked 18+ are hidden by default. To set a PIN on a shared device, go to **Settings → About Efirno** and select the **Build** row five times. Set a PIN before handing the device to a child. Filtering depends on provider labels.

## Sources and privacy

Favourites, history, settings and reminders stay on the device. The app has no built-in ads or analytics. Broadcasters may include ads in their streams. Providers see your IP address when the app loads catalogues, logos, listings or streams and when it checks availability. Some streams use HTTP. Voice search uses the system speech service. Google ML Kit may send [technical diagnostics](https://developers.google.com/ml-kit/terms/data-disclosure).

The catalogue draws on [iptv-org](https://github.com/iptv-org/iptv), [Free-TV](https://github.com/Free-TV/IPTV), [Nexonic](https://github.com/nexonic-technologies/nexonic-iptv), [FreeCastHub](https://github.com/freecasthub/public-iptv) and [Kodinerds](https://github.com/jnk22/kodinerds-iptv). Listings come from [Open-EPG](https://www.open-epg.com/app/guides.php), [EPG.today](https://epg.today/free?lang=ru), [EPGX](https://epg.iptvx.one/), [EPGShare](https://epgshare01.online/epgshare01/) and [Wanwei EPG](https://epg.wwwsta.com/en/docs/). Follow each broadcaster’s terms and regional access rules.

## Development

Efirno is written in Kotlin and plays HLS and MPEG-DASH with AndroidX Media3. The build requires JDK 17, Android SDK Platform 36 and Build Tools 36.1.0.

~~~sh
./gradlew testDebugUnitTest assembleDebug
~~~

On Windows, run `.\gradlew.bat testDebugUnitTest assembleDebug`. See the [build and signing guide in Russian](docs/build.md) for release builds and catalogue refreshes.

To [report a problem](https://github.com/wendercurent/Efirno/issues), include the device model, Android version, app version and steps to reproduce it. Keep PINs, personal data and private stream URLs out of public issues.

## Licence

Original code is available under the [MIT licence](LICENSE). Third-party libraries and data have their own terms. Broadcasts, channel names and logos belong to their respective owners. See [sources and notices](app/src/main/assets/NOTICES.txt).
