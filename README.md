# Pocket Monitor

[![Build](https://github.com/kaisarvam/PocketMonitor/actions/workflows/build.yml/badge.svg)](https://github.com/kaisarvam/PocketMonitor/actions/workflows/build.yml)
[![Release](https://img.shields.io/github/v/release/kaisarvam/PocketMonitor)](https://github.com/kaisarvam/PocketMonitor/releases/latest)
[![License](https://img.shields.io/badge/license-Apache%202.0-blue)](LICENSE)

An Android monitor and remote for the DJI Osmo Pocket 4 Pro, written in plain Java: live view,
camera and gimbal control, HDR photos, a media gallery, a photo editor and colour grading with LUTs.

> This is an independent project. It is not affiliated with or endorsed by DJI.

## Download

Get the latest APK from [Releases](https://github.com/kaisarvam/PocketMonitor/releases/latest).
Android 10 or newer, ARM devices.

## Features

- Bluetooth pairing, then live view over the camera's own Wi-Fi with auto-reconnect
- Record control, exposure, white balance, colour mode, format, zoom and shooting modes
- Manual HDR: a 3-second countdown, then 5 to 8 bracketed photos merged on the device, with a locked
  ISO and even spacing, and per-shot values that can be reset to default
- Photo mode, aspect ratio, file type and timer
- Top bar with ISO, shutter speed, applied LUT, battery and free space
- Gimbal joystick, one-tap centre front or back, and position gauges
- Slow, eased gimbal and zoom movement, kept inside the gimbal's travel
- Drawn motion paths: the gimbal traces your line, and Loop retraces it on the way back
- Special moves: ten animated, step-by-step tutorials with one-tap camera setup; where a move needs
  it, the camera turns or zooms by itself while you walk
- Face suggestions and subject tracking
- Clean view that keeps the movement and zoom controls on screen
- Gallery with playback, favorites, multi-select, download, share and delete (saved HDR pictures included), and clearing the whole camera; downloads continue in
  the background with a notification
- Monitor aids: thirds grid, level, histogram, zebra, focus peaking and false colour
- Photo editor for JPEG and RAW: tone, colour, crop, detail, healing, brush and portrait tools
- Saved files can be browsed and edited without the camera
- LUT preview, built-in looks, `.cube` import and layered colour grading, saved as a new copy
- Per-clip edits, grade presets, and copy and paste of an edit

Read the [user guide](docs/USER_GUIDE.md) for how each part works, and [docs/FEATURES.md](docs/FEATURES.md) for what has been confirmed on real hardware.

## Getting started

1. Install the APK and allow Bluetooth (nearby devices).
2. Turn the camera on, open the app and tap **Scan for cameras**. After the first time, the button connects to the saved camera.
3. Pick your camera, tap **Approve** on its screen, and allow the Wi-Fi connection.

For manual exposure and D-Log modes, switch PRO on at the camera first.

### D-Log2 LUTs

DJI's official LUT files are not included. To use the D-Log2 looks, download the Pocket 4P
LUTs from DJI and add them in the app with **Import .cube**, keeping their original file names.

## Build

You need JDK 17 and the Android SDK (platform 36).

```sh
./gradlew testDebugUnitTest assembleDebug
```

On Windows use `.\gradlew.bat`. The APK is written to `app/build/outputs/apk/debug/`.

## Project layout

| Path (under `app/src/main/java/com/pocketmonitor/app`) | Contents |
| --- | --- |
| `.` | Screens and on-screen controls |
| `ble` | Bluetooth scan and pairing |
| `net` | Camera Wi-Fi and data link |
| `protocol` | Camera message encoding and parsing |
| `video` | Decoding, LUTs, grading and export |

## Known limitations

- Tested with one camera (Osmo Pocket 4 Pro) and one tablet (Xiaomi Mi Pad 6).
- Laid out and checked on a tablet; phone screens have not been checked.
- Manual HDR needs PRO switched on, a tripod and a still scene. It has been checked on an indoor
  scene; bright daylight has not been checked.
- Favorites are kept in the app, not written to the camera.

## Privacy

Face detection runs on the device with Google ML Kit, which sends usage diagnostics to Google.

## Contributing

Issues and pull requests are welcome. See [CONTRIBUTING.md](CONTRIBUTING.md).

## Credits and licence

A Java rewrite of [OpenPocketCine](https://github.com/erik-sutton95/OpenPocketCine) and parts of
[OpenCine](https://github.com/erik-sutton95/OpenCine) by Erik Sutton and contributors.
Licensed under [Apache 2.0](LICENSE). See [NOTICE](NOTICE).
