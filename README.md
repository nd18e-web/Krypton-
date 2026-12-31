# Krypton (Beta)

A privacy-focused Android browser built on Mozilla's GeckoView engine.

This is an early version. Expect bugs and missing features.

<p>
  <img src="docs/home.jpg" width="240" alt="Home screen">
  <img src="docs/menu.jpg" width="240" alt="Page menu">
  <img src="docs/settings.jpg" width="240" alt="Settings">
</p>

## Features

- Tabs and private tabs. Normal tabs come back after a restart (can be turned off).
- Forward, reload, stop, share, find in page, desktop site
- Bookmarks and optional history (off by default)
- Download manager, long-press menu for links and images, asks before every download
- uBlock Origin built in, pinned version checked by SHA-256 at build time
- DNS-over-HTTPS (Quad9, Mullvad, Cloudflare, AdGuard or system DNS) and HTTPS-Only mode
- Total Cookie Protection, Resist Fingerprinting, strict tracking protection, tracking parameter removal, Global Privacy Control
- No Google Safe Browsing connections
- Cookies and site data cleared on exit, with per-site exceptions (**Keep cookies** in the menu), and **Clear now**
- Camera, microphone and location off by default. Notifications and clipboard blocked.
- Sign-in pop-ups open as new tabs
- Tor through [Orbot](https://orbot.app), with WebRTC disabled and no direct fallback. This is not Tor Browser.
- Optional WebRTC blocking and local phishing protection ([phishing-filter](https://gitlab.com/malware-filter/phishing-filter) list)
- Fingerprint or screen lock
- Brave Search or DuckDuckGo
- Home screen colors and wallpaper
- Search widget, also added by long-pressing the app icon
- Updates from GitHub Releases, checked once a day (can be turned off)
- English, Polish, German, Spanish, French, Italian, Portuguese, Russian, Ukrainian, Japanese

## Privacy notes

- Private tabs are not restored and do not appear in history. Their downloads are not added to the download list, but the files stay on the device.
- Bookmarks, history (if on) and the download list are kept after **Exit and clear data**. Open tabs are not.

## Requirements

Android 8.0 or newer, ARM64.

## Installation

1. Open the **Releases** page of this repository.
2. Download `krypton.apk` on your phone.
3. Open it and allow installing apps from this source if Android asks.

## Building

The APK is built by [the workflow](.github/workflows/build.yml). It downloads uBlock Origin, unpacks it into `app/src/main/assets/ublock`, and signs the release with the `KEYSTORE_BASE64` and `KEYSTORE_PASSWORD` secrets.

## Credits

Built with [GeckoView](https://mozilla.github.io/geckoview/) (MPL 2.0) and [uBlock Origin](https://github.com/gorhill/uBlock) (GPLv3). Each project keeps its own license.

© Ndyy
