# Krypton (Beta)

A privacy-focused Android browser built on Mozilla's GeckoView engine.

> **Beta:** this is an early version. Expect bugs and missing features.

## Features

- Tabs and private tabs; normal tabs are restored after restart (can be turned off)
- Forward, reload, stop, share, find in page and desktop site
- Bookmarks and optional browsing history (off by default)
- Download manager and a long-press menu for links and images
- uBlock Origin built in (pinned version, verified by SHA-256 at build time)
- DNS-over-HTTPS and HTTPS-Only mode
- Total Cookie Protection and Resist Fingerprinting
- Strict tracking protection, tracking-parameter removal and Global Privacy Control
- No Google Safe Browsing connections
- Cookies and site data cleared on exit, with per-site exceptions (**Keep cookies** in the ⋮ menu)
- Brave Search or DuckDuckGo
- Camera, microphone and location off by default; notifications and clipboard blocked
- Asks before every download (downloads can also be turned off)
- Sign-in pop-ups open as new tabs; Back closes them
- Home screen colors and custom wallpaper
- Updates from GitHub Releases, checked automatically once a day (can be turned off)
- Tor through [Orbot](https://orbot.app), with WebRTC disabled and no direct fallback (not a replacement for Tor Browser)
- DNS choice: Quad9, Mullvad, Cloudflare, AdGuard or system DNS
- Optional WebRTC blocking and local phishing protection ([phishing-filter](https://gitlab.com/malware-filter/phishing-filter) list)
- Fingerprint or screen lock, and **Clear now**
- Sites without HTTPS can be opened after a warning
- 10 languages: English, Polish, German, Spanish, French, Italian, Portuguese, Russian, Ukrainian, Japanese

## Preview

![Krypton interface mockups](docs/mockups.svg)

*These are mockups drawn from the source code, not real screenshots.*

## Privacy notes

- Private tabs are not restored and do not appear in history. Their downloads are not saved to the download list, but the files stay on the device.
- Bookmarks, history (if turned on) and the download list are kept after **Exit and clear**; open tabs are not.

## Requirements

- Android 8.0 or newer
- ARM64 device

## Installation

1. Open the **Releases** page of this repository.
2. Download `krypton.apk` on your phone.
3. Open the file and allow installing apps from this source if Android asks.
4. Accept the terms, choose a search engine and start browsing.

## Updating uBlock Origin

To update uBlock Origin, change `UBO_VERSION` and `UBO_SHA256` together in `.github/workflows/build.yml`.

## Credits

Built with [GeckoView](https://mozilla.github.io/geckoview/) (MPL 2.0) and [uBlock Origin](https://github.com/gorhill/uBlock) (GPLv3). Each project keeps its own license.

Krypton was built using open-source software. © Ndyy
