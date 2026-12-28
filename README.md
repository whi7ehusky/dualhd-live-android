# DualHD Live v1.2 — Android ATSC 1.0 TV App (arm64-v8a)

Pure-Kotlin Android app optimized for **Moto G Stylus 2025 (arm64-v8a, Android 15)** and Android 8–15 devices with the **Hauppauge WinTV-dualHD ATSC (Model 01595 / 2040:826D)**.

### What's New in v1.2
- **16× pipelined async `UsbRequest` reader** (256 KB in flight) + urgent thread priority
- **16.5 MB (~6.8 s) packet-aligned ring buffer** + selectable **5s / 3s / 1s read-ahead** (starts on a **PAT `0x0000`** packet so video + AC-3 audio lock instantly)
- **Android 15 edge-to-edge WindowInsets fix** (status bar, punch-hole, and gesture bar never overlap buttons)
- **Foreground Service + WakeLock + Battery button** (tap Battery → set DualHD Live to **Unrestricted** on Motorola)
- **`arm64-v8a` targeted build** + `largeHeap="true"` + auto-connect on USB attach + clear selected-channel highlights

### Optional VLC Setting for a Full 5s Cushion
In **VLC for Android → Settings → Advanced → Network caching value**, set **3000–5000** (ms) to match the app's 5s read-ahead buffer.

## Build the APK on GitHub (No PC)
1. Upload all files from this ZIP to your GitHub repo (overwriting existing files, keeping `.github/workflows/build-apk.yml`).
2. Open the **Actions** tab and wait ~2 minutes for the green checkmark.
3. Grab `app-debug.apk` directly from **Releases** and install right over v1.0/v1.1.
