# Krypton (Beta)

A privacy-focused Android browser built on Mozilla's GeckoView engine.

> **Beta:** this is an early version. Expect bugs and missing features.

## Features

- uBlock Origin built in
- DNS-over-HTTPS (Quad9) and HTTPS-Only mode
- Total Cookie Protection and Resist Fingerprinting
- Strict tracking protection, tracking-parameter removal and Global Privacy Control
- No Google Safe Browsing connections
- Cookies and site data cleared on exit, with per-site exceptions (★)
- Brave Search or DuckDuckGo
- Camera, microphone and location off by default; notifications and clipboard blocked
- Download switch, home screen colors and custom wallpaper
- Updates from GitHub Releases
- 10 languages: English, Polish, German, Spanish, French, Italian, Portuguese, Russian, Ukrainian, Japanese

## Preview

![Krypton interface mockups](docs/mockups.svg)

*These are mockups drawn from the source code, not real screenshots.*

## Requirements

- Android 8.0 or newer
- ARM64 device

## Installation

1. Open the **Releases** page of this repository.
2. Download `krypton.apk` on your phone.
3. Open the file and allow installing apps from this source if Android asks.
4. Accept the terms, choose a search engine and start browsing.

## License

Krypton's own code is licensed under the [Mozilla Public License 2.0](LICENSE). © Ndyy

## Third-party software

- [GeckoView](https://github.com/mozilla-firefox/firefox) – MPL 2.0
- [uBlock Origin](https://github.com/gorhill/uBlock) – GPLv3. The official release is bundled; the build may remove unused languages and signature files (see `.github/workflows/build.yml`). Its code is otherwise unchanged.
- [OkHttp](https://github.com/square/okhttp), [AndroidX](https://github.com/androidx/androidx), [Kotlin](https://github.com/JetBrains/kotlin) – Apache 2.0

Each component keeps its own license.
