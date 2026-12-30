# DualHD Live v1.0.0 — Technical Notes & T1 Findings

Hardware reference for developers exploring the **Hauppauge WinTV-dualHD ATSC (Model 01595)** driver in pure Kotlin.

---

## 1. Hardware Architecture (`2040:826D` Bulk / `2040:026D` Isoc)

| Component | Bus / Address | Notes |
| --- | --- | --- |
| USB Bridge | `EM28174` (chip ID `0x71`) | Vendor control requests: `REQ_REG=0x00`, `I2C_STOP=0x02`, `I2C_NOSTOP=0x03` |
| I2C Bus | `EM 0x06 = 0x45` | Selects Bus 1 at 400 kHz |
| Tuner 0 (T0) | `LGDT3306A @ 0x59` → `Si2157 @ 0x60` | TS1 on Bulk **`EP 0x84`**, `EM 0x5D = 0x40`, `EM 0x5F = 0x01` |
| Tuner 1 (T1) | `LGDT3306A @ 0x0E` → `Si2157 @ 0x62` | TS2 on Bulk **`EP 0x85`**, `EM 0x5E = 0x40`, `EM 0x5F = 0x10` |

### Working T0 Sequence (Verified ~20–24 dB SNR Lock)
1. Select I2C Bus 1 at 400 kHz: `EM 0x06 = 0x45`.
2. Open `LGDT3306A` I2C repeater gate: reg `0x0002 &= 0x7F`.
3. Power up `Si2157`, upload user-supplied `dvb-tuner-si2157-a30-01.fw` (11,645 bytes = `685 × 17`) in **17-byte chunks**, send `EXIT_BOOTLOADER` (`0x01, 0x01`) → reports FW `3.0.52`.
4. Tune ATSC 8-VSB:
   - `DTV_MODE` (`0x0703`): `[0x14, 0x00, 0x03, 0x07, 0x06, 0x01]` (6 MHz, inversion=1)
   - `DTV_LIF_FREQ` (`0x0706`): `[0x14, 0x00, 0x06, 0x07, 0xB2, 0x0C]` (3250 kHz)
   - `TUNER_TUNE_FREQ` (`0x41`): LE32 Hz
5. Configure `LGDT3306A` for ATSC 8-VSB + serial MPEG-TS:
   - `0x0005/0x0006 = 0xA5/0x64` (PLL `0x2564`, 25 MHz XTAL)
   - `0x0071` bits 7,6 = `0` (serial, byte SOP)
   - `0x0070 |= 0x16` (`TPCLKSUPB | RISING | VALID_HIGH`)
   - Soft reset: toggle `0x0000` bit 7 low (20 ms) → high (20 ms)
6. Enable TS1 capture without PID filter: `EM 0x5D = 0x40`, `EM 0x5F = 0x01`.

---

## 2. PBS WARN Parsing (`PID 0x0911` & `0x038F`)

- On ATSC PBS stations (tested on `WKOP RF29` in Knoxville), PBS WARN packets arrive inside the regular `T0` MPEG-TS stream on **`PID 0x0911`** (and heartbeat/ancillary data on `0x038F`).
- Payload uses an **8-byte framing skip** followed by **176-byte XML** fragments carrying **CMAC 2.0** alert payloads.
- App extracts valid XML alerts, increments heartbeat stats, logs FIPS codes to `UsAlertMapView`, and supports raw `.bin` capture export.

---

## 3. Unsolved Issue: Tuner 1 (`0x0E` / `EP 0x85`)

T1 boots, accepts `dvb-tuner-si2157-a30-01.fw`, tunes RF channels, and achieves **~20–22 dB SNR lock** on `WKOP RF29`, matching T0's performance. However, bulk reads from **`EP 0x85`** never contain `0x47` sync bytes — instead, every read returns a **repeating 4-byte pattern** such as:
- `10 21 20 00`
- `10 21 A0 00`
- `18 21 20 00`
- `08 20 00 00`

### Summary of What Was Tested on Real Hardware (`Moto G Stylus 2025`, Android 15)
- **Full 256-register `LGDT3306A` diff (`0x00..0xFF`):** T0 (`0x59`) and T1 (`0x0E`) are **100% bit-for-bit identical** except live tracking/SNR/status counters (`8D`, `9A..A3`, `CE`, `D1`, `D8..E1`, `EB..F7`).
- **`LG 0x0070` gating:** Bits `7` (`TPOUTEN`), `5` (`TPCLKOUTEN`), `3` (`TPDATAOUTEN`), and `1` (`TPVALPOL` when `TPCLKSUPB=0`) immediately gate `EP 0x85` down to **`0 B`** — proving T1's TS bus physically reaches the `EM28174`.
- **`EM 0x5F` gating:** Values `00 / 20 / 30 / 70 / B0 / F0` drop `EP 0x85` to `0 B` (bit 5 acts as TS2 PID filter enable).
- **Bridge register & USB sweeps:** Tested `EM 08, 09, 0B, 0D, 0E, 0F, 10..12, 20, 50..51, 56..5B, 5C (00..FF), 5D, 5E, 5F, 80/84/85/86/87/8C..8F, 90/94, CF, D0`; `5F=11` with both tuners locked to `WKOP`; `IF0 alt0/alt1`; `CLEAR_HALT`; and `UsbRequest(x4)`. Every streaming configuration produced the frozen 4-byte pattern above.
- **Note on NVIDIA Shield:** Shield TV supports this tuner using standard upstream Linux kernel drivers (`em28xx`, `lgdt3306a`, `si2157`) — there is no proprietary Shield-only file to extract.

---

## 4. Call for Help (Need a USB Capture!)

`whi7ehusky` does **not** have a Linux or Windows PC available for packet captures. If you own a **Hauppauge WinTV-dualHD 01595 (`2040:826D`)** and a PC:

1. Capture USB traffic with **`usbmon` / Wireshark** (Linux) or **USBPcap / Wireshark** (Windows) while tuning **Tuner 1 (`EP 0x85`)** (ideally alongside Tuner 0).
2. Share the exact `EM28174` vendor control writes (`0x40 / 0x00`), alternate interface selection, and `LGDT3306A` (`0x0E`) init sequence that produces real `0x47` MPEG-TS packets on `EP 0x85`.
3. Open an issue/PR or email [`tpnntipline@gmail.com`](mailto:tpnntipline@gmail.com).

### Built-In Developer Tools
Enable **Settings → Developer & Experimental T1** (verification code **`9999`**) to unlock:
- **Auto-Diag:** Automated sweep report generator for T1.
- **Paste Script Runner:** Single-box command runner supporting plain commands or `B64:...` strings (`EM`, `EMR`, `LG`, `LG0`, `LGR`, `CTRL`, `ALT`, `CHALT`, `SLEEP`, `TUNE`, `READ`, `DUMP`, `SAVE_*`).
