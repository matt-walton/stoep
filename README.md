# Stoep

Your own Ring cameras and doorbells on your Android TV / Google TV. *Stoep* is the South African word for the front porch, so the app answers the question "who's on the stoep?"

Stoep is a personal, unofficial project for Ring cameras. Ring and Amazon have nothing to do with it, and it uses no Ring logo or name.

```
 Ring cloud  ←(unofficial API, WebRTC)→  helper (Mac / home server)  ←(your Wi-Fi, HTTP + key)→  Stoep TV app
```

- **`helper/`** is a small Node server built on the community library [`ring-client-api`](https://github.com/dgreif/ring). It keeps your Ring sign-in, fetches snapshots, and turns a camera's live stream into HLS with ffmpeg.
- **`tv/`** is the Android TV app (Java, minSdk 26, targetSdk 34, about 0.5 MB). It shows a grid of cameras: plugged-in and wired cameras play live (small, silent) in their tiles; cameras on battery show refreshing snapshots. OK opens live view full screen and Back returns to the grid. Its only library is Media3 ExoPlayer, and it has no analytics or trackers.

## Read this first: the unofficial API

Ring has no public API for personal apps. Stoep uses the same reverse-engineered API as Homebridge and Home Assistant, through `ring-client-api`. That means:

- Using it **may be against Ring's terms of service**.
- It **can break without warning** whenever Ring changes its servers. If that happens, update `ring-client-api` in `helper/package.json`, then run `npm install` and restart the helper.
- Live view does not appear to need a Ring Protect plan. Recordings and motion snapshots do. Battery cameras can't take a snapshot while they're recording, so the helper takes a new snapshot of a battery camera at most every 10 minutes (to spare the battery), and a tile can show "waiting for a snapshot" right after a live view. Each tile shows how old its snapshot is. Live view (OK) is always live.
- **Live tiles and power.** A battery camera counts as plugged in when Ring reports it charging or set to wired power (`external_connection` / `power_mode: wired`); the helper re-reads this every minute and the TV every 5 minutes. Only those cameras stream in the grid, because a live stream keeps a camera awake and would drain a battery. While Stoep is open on the grid, each plugged-in camera streams continuously through Ring's servers, which Ring may count as live views. The helper encodes two versions of each stream (full screen and a 640×360 tile), so it uses more CPU while tiles are playing.
- If you've turned on Ring's **end-to-end encryption**, live view from third-party tools such as this one probably won't work.

## The helper

Needs Node 20+ and ffmpeg.

```bash
cd helper
npm install --ignore-scripts
npm run signin     # once: Ring email, password (hidden) and the two-step code, typed in this terminal
npm start          # keep this running
npm run pair       # whenever you pair a TV: prints the address and an 8-digit code (10 minutes, one use)
```

- **Sign-in happens in the helper's terminal only.** The password is never stored or logged. Only Ring's refresh token is kept, in `helper/data/token.json`, which only the owner can read. Ring rotates that token about every hour and the helper saves each new one. In the Ring app, the sign-in appears as **"Stoep"** under *Control Center → Authorized Client Devices*, where you can remove it.
- Every request from the TV carries a random key created at pairing; the helper keeps only its hash, in `data/devices.json`. To unpair every TV, delete that file.
- Settings, as environment variables: `STOEP_PORT` (default 8787), `STOEP_DATA_DIR`, `STOEP_FFMPEG`, `STOEP_VIDEO=x264|copy` (`copy` passes Ring's H.264 through and uses less CPU; the default `x264` re-encodes for a quicker, steadier start), `STOEP_MAX_LIVE` (default 4, live streams at once), `STOEP_DEBUG=1`.
- The connection between the TV and the helper is plain HTTP on your home network, so keep the helper off the internet. Don't forward its port.

### On a home server (Docker)

```bash
cd helper
docker compose up -d --build
docker compose run --rm stoep node signin.js
docker compose run --rm stoep node pair.js     # the address it prints is the container's: use the server's own IP instead
```

Data lives in `helper/data`. To move the helper from the Mac, copy `helper/data/token.json` and `devices.json` across (and stop the Mac's helper first: only one helper should use a token). Then choose **Pair again** on the TV and type the server's address.

## Build the TV app

```bash
cd tv
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
./gradlew assembleRelease
# → tv/app/build/outputs/apk/release/app-release.apk
```

## Install on the TV

With network ADB on (USB debugging switched on in the TV's developer options), using the tv.py and b64push.py tools from the cleanyourtv project:

```bash
cd path/to/your/adb-tools
export TV_HOST=<tv-ip>:5555
tools/venv/bin/python -I tools/b64push.py ./tv/app/build/outputs/apk/release/app-release.apk /data/local/tmp/stoep.apk
tools/venv/bin/python -I tools/tv.py 'pm install -r /data/local/tmp/stoep.apk; rm -f /data/local/tmp/stoep.apk'
```

Or with plain adb: `adb connect <tv-ip>:5555 && adb install -r tv/app/build/outputs/apk/release/app-release.apk`.

Open **Stoep** from the TV's app list. The first time, type the helper's address (for example `192.168.1.20:8787`) and the code from `npm run pair`.

## Uninstall

- TV: `tools/tv.py 'pm uninstall com.stoep.tv'` (or `adb uninstall com.stoep.tv`), or Settings → Apps → Stoep → Uninstall.
- Helper: stop it and delete `helper/data` (that removes the token), then remove "Stoep" from Ring's Control Center.

## Art

`art/mark.svg` is the halo mark: a thick amber ring open at the bottom like a doorway, with a lens in the middle, on deep navy. `art/banner.svg` is the TV banner. Both are original to this project.
