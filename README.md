<p align="center"><img src="art/banner.png" width="480" alt="Stoep"></p>

# Stoep

**Your Ring cameras and doorbells on your Android TV / Google TV.**

*Stoep* is the South African word for the front porch, so the app answers the question "who's on the stoep?" There is no Ring app for Google TV, so I made one.

- A grid of your cameras, built for the remote: plugged-in and wired cameras play **live** in their tiles, and battery cameras show recent snapshots so their batteries last.
- Press OK for full-screen live view, and Back to return to the grid.
- Light: a 0.5 MB app that uses about 35 MB of memory on the TV.
- No accounts, analytics or trackers. Your Ring sign-in stays on a machine in your own home.

Website: **https://stoeptv.com**

> **Not affiliated with Ring or Amazon.** Stoep is an independent, unofficial project. Ring is a trademark of Amazon.com, Inc. or its affiliates.

## How it works

```
 Ring cloud  ←(unofficial API, WebRTC)→  helper (a computer at home)  ←(home Wi-Fi, HTTP + key)→  Stoep TV app
```

- **`helper/`** is a small Node server built on the community library [`ring-client-api`](https://github.com/dgreif/ring). It keeps your Ring sign-in, fetches snapshots, and turns a camera's live stream into HLS with ffmpeg: one full-quality stream for full screen, and one small stream for its tile.
- **`tv/`** is the Android TV app (Java, minSdk 26, targetSdk 34). Its only library is Media3 ExoPlayer.
- **`docs/`** is the website, served by GitHub Pages.

## Read this first: the unofficial API

Ring has no public API for personal apps. Stoep uses the same reverse-engineered API as Homebridge and Home Assistant, through `ring-client-api`. That means:

- Using it **may be against Ring's terms of service**. You decide whether that's acceptable.
- It **can break without warning** whenever Ring changes its servers. If it does, update `ring-client-api` in `helper/package.json`, run `npm install`, and restart the helper.
- Live view does not appear to need a Ring Protect plan. Recordings and motion snapshots do.
- If you've turned on Ring's **end-to-end encryption**, live view from third-party tools such as this one probably won't work.

### Live tiles and battery cameras

A battery camera counts as plugged in when Ring reports it charging or set to wired power. The helper re-reads this every minute and the TV every 5 minutes. Only plugged-in and wired cameras stream in the grid, because a live stream keeps a camera awake and would drain its battery.

Battery cameras can't take a snapshot while they're recording, so the helper takes a new snapshot of each at most every 10 minutes. Each tile shows how old its snapshot is.

While the grid is open, every plugged-in camera streams continuously through Ring's servers. Ring may count this as live views.

## 1. Run the helper

You need a computer that stays on at home (a Mac, a Linux box or a NAS) with Node 20+ and ffmpeg.

```bash
cd helper
npm install --ignore-scripts
npm run signin     # once: Ring email, password (hidden) and the two-step code, typed in this terminal
npm start          # keep this running
```

- **You sign in to Ring in the helper's terminal only**, never on the TV or over the network. The password is never stored or logged. Only Ring's refresh token is kept, in `helper/data/token.json`, which only the owner can read. Ring rotates that token about every hour and the helper saves each new one.
- In the Ring app, the sign-in appears as **"Stoep"** under *Control Center → Authorized Client Devices*, where you can remove it.
- The helper speaks plain HTTP on your home network, and every request needs the key the TV gets when it pairs. Keep the helper off the internet: don't forward its port.

Settings, as environment variables:

| Variable | Default | What it does |
| --- | --- | --- |
| `STOEP_PORT` | `8787` | Port the helper listens on |
| `STOEP_DATA_DIR` | `helper/data` | Where the token and paired TVs are kept |
| `STOEP_FFMPEG` | `ffmpeg` | Path to ffmpeg |
| `STOEP_VIDEO` | `x264` | `x264` re-encodes the full-screen stream so it starts quickly and plays steadily; `copy` passes Ring's H.264 through and uses less CPU |
| `STOEP_MAX_LIVE` | `4` | Live streams at once |
| `STOEP_DEBUG` | unset | `1` logs the library's debug output |

### With Docker

```bash
cd helper
docker compose up -d --build
docker compose run --rm stoep node signin.js
```

## 2. Install the TV app

Build it (JDK 17 and the Android SDK with platform 34):

```bash
cd tv
./gradlew assembleRelease
# → tv/app/build/outputs/apk/release/app-release.apk
```

Then sideload it. Turn on developer options and USB debugging on the TV, then:

```bash
adb connect <tv-ip>:5555
adb install -r tv/app/build/outputs/apk/release/app-release.apk
```

## 3. Pair the TV

```bash
cd helper
npm run pair       # prints the helper's address and an 8-digit code (valid 10 minutes, one use)
```

Open **Stoep** from the TV's app list, then type the helper's address (for example `192.168.1.20:8787`) and the code.

- To pair again, or to switch to a helper at a new address, choose **Pair again** in the app. The TV keeps its old key until the new pairing works.
- To unpair every TV, stop the helper and delete `helper/data/devices.json`.

## Uninstall

- **TV:** `adb uninstall com.stoep.tv`, or Settings → Apps → Stoep → Uninstall.
- **Helper:** stop it and delete `helper/data` (that removes the token), then remove "Stoep" from Ring's Control Center.

## Privacy

- Nothing is sent anywhere except between your TV, your helper and Ring.
- The helper's logs mask email addresses and anything that looks like a token.
- The website (`docs/`) loads no third-party scripts, fonts or trackers.

## Credits

- [`ring-client-api`](https://github.com/dgreif/ring) by dgreif and contributors (MIT) does the hard work of talking to Ring.
- [Media3 ExoPlayer](https://github.com/androidx/media) (Apache 2.0) plays the streams.
- The wordmark and website use [Outfit](https://github.com/Outfitio/Outfit-Fonts) (SIL Open Font License 1.1, `docs/fonts/OFL.txt`).
- The halo mark (`art/`) is original to this project.
- The sample camera photos on the website (`docs/img/`) are CC0: the front door, driveway and pool from [rawpixel](https://www.rawpixel.com/), and the back garden by dlprager from the [WordPress Photo Directory](https://wordpress.org/photos/photo/872667c44a/).

## Licence

[MIT](LICENSE) © 2026 Matt Walton
