# BULL DOWNLOAD MANAGER (BDM)

<img src="app/src/main/res/drawable-nodpi/logo.png" width="96" alt="">

An ad-free browser and download manager for Android 8.0 and newer, written in Kotlin with Jetpack Compose. Free, without an account and without tracking.

**[Download the APK](../../releases/latest)**: take `BDM.apk`. Use `BDM-old-32bit-phones.apk` only if it does not install.

বাংলায়: এটি বিজ্ঞাপন ছাড়া ব্রাউজার ও ডাউনলোড ম্যানেজার। ওপরের লিংক থেকে `BDM.apk` নামিয়ে ইনস্টল করুন।

## What it does

- Downloads files in up to 16 parts and continues after a pause or a lost connection
- Finds videos on web pages, with qualities and subtitles (yt-dlp, HLS and direct files)
- Blocks ads, trackers and pop-ups with EasyList
- Plays videos with gestures, zoom and background sound
- Hides videos in a vault behind a PIN or fingerprint
- Writes subtitles with AI on the phone, as spoken or in English
- Shows articles in a reading view with four themes and Bangla letters, and reads them aloud with the phone's own voices
- Encrypted DNS, tabs, incognito tabs, and an encrypted password manager

Save only what is yours or what the owner allows. The app is not connected to any video site.

## Your data

There is no server of ours. Downloads, vault, passwords and history stay on the phone. The app talks to the websites you open, to the search engine and DNS you chose, and to GitHub, EasyList and Hugging Face for updates and AI models. "Translate to Bangla" opens the page through Google Translate, so Google sees that page.

## Build it yourself

You need JDK 17 and the Android SDK with platform 36.

```
bash tools/get-sherpa.sh
./gradlew :app:assembleRelease
```

The APKs appear in `app/build/outputs/apk/release`. They are signed with your own test key, so they do not install over an official version. The official key is not in this repository.

| Folder | What is in it |
| --- | --- |
| `app` | The Android app |
| `app/src/main/scripts` | The scripts that run inside web pages |
| `app/src/main/assets` | Mozilla's Readability.js, exactly as Mozilla publishes it |
| `tools` | The build script and the GitHub workflow |
| `public`, `api` | The download website, for Vercel |

## Publishing a version

Upload a new `BDM.zip`. The workflow puts its files into the repository, builds and signs both APKs, and makes a release with the text of `WHATS_NEW.md`. Before writing a new text there, move the old one to `CHANGELOG.md`, under a heading with its version. The download website shows it within five minutes, and the app itself offers it to everyone within a day.

Do not delete old releases: GitHub forgets their download numbers, and the total on the website becomes smaller.

## Who made it

- **[farabihasan727](https://github.com/farabihasan727)**: the original app, BULL DOWNLOAD MANAGER.
- **Akayed Md. Mazharul Islam**: the idea and direction of the redesign into Bull Browser. This covers the new name, the glossy bar at the bottom with its own look settings, the start page and side menu, tab groups, gestures people can build themselves, web apps, controls for each site, immersive mode and the data saver. Akayed chose the features, reviewed the screens and decided what had to change.

## Licence

Copyright © 2026 farabihasan727

This program is free software: you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later version. It is distributed without any warranty. See [LICENSE](LICENSE), and [THIRD_PARTY.md](THIRD_PARTY.md) for the work of others that it contains.

### Name and logo

The licence is for the code. It does not cover the names "BULL DOWNLOAD MANAGER" and "BDM" or the bull logo and the app icon. If you publish a changed version, give it your own name, logo and application id, so that nobody takes it for this app. See [NAME-AND-LOGO.md](NAME-AND-LOGO.md).
