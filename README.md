# DualHD Live — Android ATSC 1.0 TV App

Pure-Kotlin Android app for the **Hauppauge WinTV-dualHD ATSC (Model 01595 / 2040:826D)** that streams real-time MPEG-TS directly to **VLC for Android** or **ExoPlayer** over `http://127.0.0.1:8080/live.ts`.

- **No PC, no root, no NDK/C++ required**
- **Exact hardware-verified registers** (EM28174 `0x71`, LGDT3306A PLL `0x2564`, rising-edge serial TS, Si2157 `inversion=1`)
- **All 7 Knoxville, TN ATSC 1.0 stations** pre-loaded (6 WATE, 7 WKNX, 8 WVLT, 10 WBIR, 15 WKOP, 43 WTNZ, 54 WPXK)

## Build the APK on GitHub (No PC)
1. Create a new empty repository on GitHub (e.g., `dualhd-live-android`).
2. Upload all files from this ZIP (keeping folder paths including `.github/workflows/build-apk.yml`).
3. Open the **Actions** tab and wait ~2 minutes for the green checkmark.
4. Grab `app-debug.apk` directly from **Releases** (or the Actions artifact)!

## First Run on Android
1. Install `app-debug.apk` and **VLC for Android**.
2. Plug in your WinTV-dualHD with an OTG cable and tap **Connect USB**.
3. Tap **Load .fw** once to pick `dvb-tuner-si2157-a30-01.fw` (it caches inside the app automatically).
4. Tap any Knoxville station button (e.g., **43 WTNZ** or **10 WBIR**), then tap **Open Live in VLC**.
