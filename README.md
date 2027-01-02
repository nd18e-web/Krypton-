<p align="center">
  <img src="docs/logo.png" width="128" alt="Krypton logo">
</p>

<h1 align="center">Krypton (Beta)</h1>

A private web browser for Android, built on Mozilla's GeckoView.

It's still early, so you may run into bugs or missing features.

<p>
  <img src="docs/home.jpg" width="240" alt="Home screen">
  <img src="docs/menu.jpg" width="240" alt="Page menu">
  <img src="docs/settings.jpg" width="240" alt="Settings">
</p>

## What it does

**Browsing**
- Normal and private tabs. Normal tabs come back after a restart, unless you turn that off.
- Bookmarks, and history if you switch it on
- Find in page, desktop site, sharing
- Downloads, with a question before each one
- Brave Search or DuckDuckGo
- Search widget (you can also add it by long-pressing the app icon)
- Your own home screen color and wallpaper

**Privacy**
- uBlock Origin is built in
- HTTPS-Only mode and DNS-over-HTTPS (Quad9, Mullvad, Cloudflare, AdGuard or your system DNS)
- Strict tracking protection, cookie isolation, fingerprinting resistance, Global Privacy Control
- Tracking parameters are stripped from links
- No connections to Google Safe Browsing. Phishing is checked on your phone against the [phishing-filter](https://gitlab.com/malware-filter/phishing-filter) list, updated daily while you use the app.
- Cookies and site data are cleared on exit. Use **Keep cookies** for sites you want to stay signed in to, or **Clear now** at any time.
- Camera, microphone and location are off by default. Notifications and clipboard access are blocked.
- Optional WebRTC blocking and fingerprint or screen lock
- Tor through [Orbot](https://orbot.app). This is not a replacement for Tor Browser.

Available in English, Polish, German, Spanish, French, Italian, Portuguese, Russian, Ukrainian and Japanese.

## Good to know

- Private tabs aren't restored or saved in history. Files you download in them stay on your phone, but aren't listed in the app.
- **Exit and clear data** closes your tabs but keeps bookmarks, history (if on) and the download list.

## Install

You need Android 8.0 or newer on an ARM64 phone.

1. Go to **Releases**.
2. Download `krypton.apk`.
3. Open it. If Android asks, allow installing from this source.

The app checks for updates once a day. You can turn that off.

## Credits

Built with [GeckoView](https://mozilla.github.io/geckoview/) (MPL 2.0) and [uBlock Origin](https://github.com/gorhill/uBlock) (GPLv3). Each keeps its own license.

© Ndyy
