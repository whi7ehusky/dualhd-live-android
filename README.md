# DualHD Live v1.0.0 — Universal Android ATSC 1.0 TV App

Watch free over-the-air ATSC 1.0 broadcast TV on your Android phone, foldable, or tablet using a **Hauppauge WinTV-dualHD ATSC (Model 01595, USB ID `2040:826D`)** USB tuner — written in pure Kotlin with no root, no PC, and no NDK required.

> **IMPORTANT — Required Firmware Is NOT Included**
>
> This app requires the Silicon Labs tuner firmware file **`dvb-tuner-si2157-a30-01.fw`** (11,645 bytes) to talk to the Hauppauge WinTV-dualHD hardware. That file is **not** included in this repository or APK for licensing reasons. You must supply your own copy (for example, from a Linux system's `/lib/firmware/` directory or your vendor driver package) and load it once from inside the app.

---

## Screenshots

### Mobile Portrait Views
<p align="center">
  <img src="SCR/vertical1.png" width="240" alt="Portrait Screenshot 1">
  <img src="SCR/vertical2.png" width="240" alt="Portrait Screenshot 2">
  <img src="SCR/vertical3.png" width="240" alt="Portrait Screenshot 3">
</p>

### Tablet & Landscape Views
<p align="center">
  <img src="SCR/landscape1.png" width="480" alt="Landscape Screenshot 1">
  <img src="SCR/landscape2.png" width="480" alt="Landscape Screenshot 2">
</
  p>

## What You Need (Requirements)

If you're brand new and gathering parts, here is everything required to use DualHD Live:

- **Android Device:** Any phone, foldable, or tablet running **Android 8.0 (Oreo / API 26) or newer**.
  - **Universal APK:** Because the app is pure Kotlin with no native C++ binaries, one APK works across **all Android CPU types** (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`) — from older budget phones to newer flagships and tablets.
  - **Responsive UI:** Automatically scales buttons, text, spacing, and channel columns from compact 4-inch screens up through large phones, foldables (folded & unfolded), and tablets.
- **USB OTG Support + Adapter:** Your Android device must support **USB Host / USB OTG**, and you will need a **USB-C (or Micro-USB) OTG adapter** to connect the tuner stick. *(Some older phones benefit from a powered USB OTG hub if the port supplies limited power.)*
- **USB TV Tuner:** **Hauppauge WinTV-dualHD ATSC (Model 01595, USB ID `2040:826D`)**. *(Make sure it is the North American **ATSC** model, not the European DVB model.)*
- **TV Antenna:** Any standard VHF/UHF over-the-air TV antenna connected to the tuner's coax jack.
- **Firmware File (Not Included):** Your own copy of **`dvb-tuner-si2157-a30-01.fw`** (11,645 bytes).
- **Video Player App:** **VLC for Android** (free, strongly recommended for MPEG-2 video and AC-3 audio decoding).

---

## Simple Quick Start (Anyone Can Follow!)

1. **Install the app** on your Android device (Android 8.0+, universal APK). The first time you open it, a one-time welcome screen will remind you about the firmware file and show these steps again.
2. **Connect your hardware:** plug your TV antenna into the Hauppauge WinTV-dualHD stick, then plug the stick into your phone using your USB OTG adapter. Tap **OK** when Android asks for USB permission.
3. **Load the firmware once:** tap **Load Firmware (.fw)** (either on the welcome screen, the yellow top banner, or in **Settings → Setup & Firmware**) and pick your own `dvb-tuner-si2157-a30-01.fw` file. It stays saved inside the app so you don't have to pick it every time.
4. **Add your TV channels:**
   - **Live in East Tennessee?** Type your 5-digit ZIP code (any `377xx`, `378xx`, or `379xx` ZIP, like `37902`) into the main **Tune** box and tap **Tune**. It instantly loads the 15-station Knoxville Market #65 channel list.
   - **Live somewhere else?** Tap **Manage → Scan Airwaves (RF 2–36)** to search for local antennas, or tap **Add Channel** to enter a station manually.
5. **Watch TV:** tap any channel tile to tune and launch playback in your video player (**VLC for Android** is strongly recommended for smooth MPEG-2 video and AC-3 audio decoding).
6. **Check emergency alerts (optional):** while tuned to a local **PBS** station, open the **EAS / WARN** tab to watch live **PBS WARN** emergency data packets directly on Tuner 0.

---

## Features & Extra Tools Included

### Core TV & Streaming
- **Pure-Kotlin USB Driver:** Talks directly to `EM28174`, `LGDT3306A`, and `Si2157` over standard Android USB Host APIs (no native C++ library or root needed).
- **Local HTTP MPEG-TS Server:** Streams live TV on `http://127.0.0.1:8080/live.ts` plus an M3U playlist for VLC or other compatible players.
- **Subchannel Selector Chips:** Quickly switch between subchannels (e.g., `15.1`, `15.2`, `15.3`) on the tuned RF channel.
- **Offline PSIP / EPG TV Guide:** Caches Next-3 program info straight from the broadcast stream (`EpgStore`).
- **Manual Tuning & Channel Management:** Tune any RF 2–36 frequency directly, run a full airwave scan, long-press tiles to reorder or remove channels, and clear all channels back to blank anytime.
- **East TN ZIP Quick-Load:** Typing any `377xx`, `378xx`, or `379xx` ZIP into the Tune box loads the Knoxville Market #65 station preset.

### Emergency Alerts (PBS WARN & Digital EAS)
- **PBS WARN Monitor (Tuner 0):** Automatically listens for `PID 0x0911` on whichever channel is tuned (carried by most local PBS stations).
- **CMAC 2.0 XML Parser & Heartbeat Counter:** Decodes incoming CAP/CMAC alert payloads and tracks live link heartbeats.
- **Offline US Alert Map:** Visualizes targeted FIPS/area codes on a built-in map view (`UsAlertMapView`).
- **Raw PID 911 Recorder & Exporter:** Saves raw `.bin` captures for inspection or sharing.
- **Digital SCTE-18 EAS Monitor:** Watches for broadcast emergency alert signaling inside the transport stream.

### Android Experience & Customization
- **Foreground Service & Notification Channels:** Keeps playback and alerts alive with separate notification channels for real alerts vs. routine link tests, plus a quick shortcut to Android battery optimization settings.
- **Organized Sectioned Settings:** Grouped into *Setup & Firmware*, *Playback & Display*, *Alerts & Background*, *Developer & Experimental T1*, and *About & License*.
- **Themes & Layouts:** Multiple color themes (Obsidian, etc.) and channel views (**Grid**, **List**, or **Compact**).
- **First-Open Welcome & Persistent Firmware Banner:** Shows setup steps on first launch and keeps a clickable banner visible until firmware is loaded (also reopenable anytime from Settings).

---

## Developer & Experimental Tuner 1 (T1) Debug Mode

The second tuner (**T1**, `0x0E` / `EP 0x85`) is **not yet producing valid MPEG-TS video** — it locks RF signals cleanly and matches Tuner 0's demodulator registers, but returns a repeating 4-byte pattern instead of TS packets.

To keep the app clean and prevent kids or casual users from accidentally poking raw hardware registers, the **T1 controls**, **Auto-Diag**, and **Paste Script** developer runner are **hidden by default**.

- **To enable Developer Mode:** open **Settings → Developer & Experimental T1**, read the warning explaining the tools and hardware risks, and enter the verification code **`9999`**.
- **To disable Developer Mode:** toggle it back off in Settings (**no passcode required** to turn it off).
- See **[`TECHNICAL.md`](TECHNICAL.md)** for full register logs, what has already been tested, and how developers with a Linux/Windows PC can help crack T1.

---

## Known Bugs & Limitations

- **Tuner 1 (`0x0E` / `EP 0x85`) unsolved:** Second tuner locks onto RF channels and reports strong SNR, but emits a frozen 4-byte pattern (`10 21 20 00` / `10 21 A0 00` / `18 21 20 00` / `08 20 00 00`) instead of valid MPEG-TS. Hidden behind Dev Mode (`9999`).
- **Firmware not bundled:** You must provide your own `dvb-tuner-si2157-a30-01.fw` (11,645 bytes).
- **General US ZIP lookup disabled:** The old nationwide ZIP-to-city lookup helper is disabled in the UI (kept in code for possible future use). Only East TN ZIPs (`377xx`–`379xx`) auto-load the Knoxville preset.
- **ATSC 1.0 (8-VSB) only:** No QAM cable tuning, no analog FM/NOAA radio, and no analog audio SAME tone decoding.
- **External player needed:** The app serves MPEG-TS locally and relies on an external player like **VLC** for video and AC-3 audio decoding.
- **PBS WARN requires tuning a PBS channel:** Because T1 is not working yet, PBS WARN alerts are only monitored while T0 is actively tuned to a PBS station.
- **Limited hardware testing:** The APK is universal (Android 8.0+, all CPUs & screen sizes), but real-world USB testing so far was done on a Hauppauge WinTV-dualHD **Model 01595** (`2040:826D` bulk mode) with a **Moto G Stylus 2025** (Android 15). Also a TCL 50XL NxtPaper 5G  (Android 15).
- **Debug APK builds:** GitHub Actions produces unsigned debug APKs intended for sideloading/testing, not Play Store distribution.

---

## AI Transparency & Author

This project was **primarily AI-coded**, with **whi7ehusky** handling real-world hardware testing, live phone debugging, diagnostics, and direction. Honest disclosure matters, especially for open-source projects, so please know this codebase was largely generated through AI-assisted collaboration.

- **Author / GitHub:** [`whi7ehusky`](https://github.com/whi7ehusky)
- **Contact:** [`tpnntipline@gmail.com`](mailto:tpnntipline@gmail.com) — for questions, bug reports, project requests, or optional donations (donations are never expected, especially with AI doing the heavy lifting!).

---

## License & Disclaimer

DualHD Live is released under the **GNU General Public License v3.0 (GPLv3)** — see [`LICENSE`](LICENSE).

**No Warranty / Use at Your Own Risk:** This software is provided "as is" without warranty of any kind. The author (`whi7ehusky`) accepts **no responsibility or liability** for any damage, data loss, bricked hardware, or mishaps involving your Android device, USB adapter, antenna, or USB tuner.
