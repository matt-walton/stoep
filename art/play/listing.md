# Google Play listing

Text and answers for the Play Console. Graphics are in this folder.

## Store listing

**App name** (30 characters max)

> Stoep: cameras on your TV

**Short description** (80 max)

> See your Ring cameras and doorbells on Android TV, through a helper at home.

**Full description** (4,000 max)

> Stoep shows your Ring cameras and doorbells on Android TV and Google TV, in a grid built for the remote.
>
> • Wired and plugged-in cameras play live in the grid
> • Battery cameras show recent snapshots and how old they are, so their batteries last
> • Press OK for full-screen live view, Back to return
> • No accounts, ads, analytics or trackers
>
> HOW IT WORKS
> Stoep has two parts. A small, free, open-source helper runs on a computer in your home (a Mac, a Linux box or a NAS, or in Docker) and signs in to Ring once. This app talks only to that helper, over your home network. Your Ring password is never typed on the TV.
>
> You need to set up the helper before the app can show your cameras. Instructions: https://stoeptv.com/docs/
>
> Want to look first? Choose "Try with sample cameras" on the first screen.
>
> GOOD TO KNOW
> Ring has no public API for personal apps. The helper uses the same unofficial API as Homebridge and Home Assistant, which can stop working when Ring changes its servers. Live view won't work with Ring's end-to-end encryption turned on.
>
> Stoep is free and open source (MIT): https://github.com/matt-walton/stoep
>
> Stoep is not affiliated with, endorsed by or sponsored by Ring or Amazon. Ring is a trademark of Amazon.com, Inc. or its affiliates.

**Graphics**

| Asset | File |
| --- | --- |
| App icon, 512 × 512 | `icon-512.png` |
| Feature graphic, 1024 × 500 | `feature-1024x500.png` |
| Android TV banner, 1280 × 720 | `tv-banner-1280x720.png` |
| Android TV screenshots, 1920 × 1080, unaltered | `tv-screenshot-1-grid.png`, `tv-screenshot-2-grid.png`, `tv-screenshot-3-full-screen.png` (taken on a TV in sample-camera mode) |

**Category:** House & Home. **Tags:** pick the closest to "smart home" and "security cameras".

**Contact details:** an email shown publicly on the listing (required), and the website https://stoeptv.com.

**Privacy policy:** https://stoeptv.com/privacy/

## App content answers

| Section | Answer |
| --- | --- |
| Privacy policy | https://stoeptv.com/privacy/ |
| Ads | No ads |
| App access | Some functionality is restricted. Instructions: "The app needs the Stoep helper running on a computer on the same network, signed in to the user's own Ring account. To review without one, choose **Try with sample cameras** on the first screen: it shows the full camera grid and full-screen view with built-in sample photos. Setup guide: https://stoeptv.com/docs/" |
| Content rating | Complete the IARC questionnaire: utility app, no violence, no user-generated content shared with others, no purchases. |
| Target audience | 18 and over |
| News app | No |
| Data safety | No data collected, no data shared. The app sends nothing off the device except requests to the user's own helper on the local network, and it holds no account. |
| Government app | No |
| Financial features | None |
| Health | No |

## Release steps

1. Create the developer account (personal), pay the US$25 fee and verify your identity.
2. Create the app: name "Stoep", default language English (United States), App, Free.
3. Fill in the store listing and the App content answers above.
4. Under Setup → App signing, use Play App Signing (default). Upload the bundle signed with the upload key.
5. Build the bundle: `cd tv && ./gradlew bundleRelease` → `app/build/outputs/bundle/release/app-release.aab`. It is signed with the upload key in `~/.stoep/` when that exists.
6. Testing → Closed testing: create a track, upload the bundle, add at least 12 testers (an email list or a Google Group), publish the track and share the opt-in link. Testers must stay opted in for 14 days in a row.
7. Advanced settings → Form factors: add Android TV, upload the TV banner and TV screenshots, and opt in.
8. After 14 days, apply for production access, then create a production release with the same bundle (or a newer `versionCode`).

Every new upload needs a higher `versionCode` in `tv/app/build.gradle`.

## The upload key

`~/.stoep/stoep-upload.jks` with its passwords in `~/.stoep/keystore.properties`, outside the repo. Back both up to a password manager. With Play App Signing, a lost upload key can be reset through Play Console support, but it takes time.
