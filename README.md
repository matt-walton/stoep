<p align="center"><img src="art/banner.png" width="400" alt="Stoep"></p>

# Stoep: Ring cameras on Android TV

[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

An Android TV and Google TV app for your own Ring cameras and doorbells. A small helper runs on a computer at home, talks to Ring through the unofficial API ([`ring-client-api`](https://github.com/dgreif/ring)) and serves the TV app over your local network.

- Grid of all cameras on the account, navigated with the remote
- Live video in the grid for wired and plugged-in cameras (HLS from ffmpeg)
- Snapshots for battery cameras, at most one every 10 minutes, with their age shown
- Full-screen live view on OK, Back to return
- Ring sign-in happens once, in the helper's terminal. Only Ring's refresh token is stored, on the helper
- TV and helper are paired with a one-time code; every request needs the paired key
- No accounts, analytics or trackers
- TV app: Java, Media3 ExoPlayer, minSdk 26, about 1 MB
- Helper: Node 20+ and ffmpeg, or Docker

## Documentation

Setup and configuration: **https://stoeptv.com/docs/**

## Quick start

```bash
# helper (on a computer that stays on)
cd helper
npm install --ignore-scripts
npm run signin        # Ring email, password and two-step code
npm start

# TV app (JDK 17, Android SDK 34)
cd tv && ./gradlew assembleRelease
adb connect <tv-ip>:5555
adb install -r app/build/outputs/apk/release/app-release.apk
# then turn network debugging off again on the TV

# pair: prints the helper address and an 8-digit code
cd helper && npm run pair
```

## Unofficial API

Ring has no public API for personal apps. Stoep uses the same reverse-engineered API as Homebridge and Home Assistant. It may be against Ring's terms of service and can break when Ring changes its servers. Live view won't work with Ring's end-to-end encryption turned on.

The helper and the TV talk over plain HTTP on your network. Every request needs the paired key, but the key isn't encrypted on the way. See [Security and privacy](https://stoeptv.com/docs/#security).

## Repository

| Path | Contents |
| --- | --- |
| `helper/` | Node helper: Ring sign-in, snapshots, live HLS, pairing |
| `tv/` | Android TV app |
| `docs/` | Website and docs, served by GitHub Pages at stoeptv.com |
| `art/` | Logo and banner sources; `art/play/` has the Google Play listing and graphics |

## Contributing

Commits follow [Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/). See [CONTRIBUTING.md](CONTRIBUTING.md).

## License

[MIT](LICENSE) © 2026 Matt Walton.

Stoep is not affiliated with, endorsed by or sponsored by Ring or Amazon. Ring is a trademark of Amazon.com, Inc. or its affiliates.

Credits: [`ring-client-api`](https://github.com/dgreif/ring) (MIT), [Media3 ExoPlayer](https://github.com/androidx/media) (Apache 2.0), [Outfit](https://github.com/Outfitio/Outfit-Fonts) font (SIL OFL 1.1). Sample photos on the website and below by [Josh Lemmon](https://unsplash.com/@wolfie_website) on Unsplash ([Unsplash License](https://unsplash.com/license)).

## Screenshot

Camera grid (sample photos):

<img width="800" alt="Stoep camera grid with four cameras" src="art/screenshot.png">
