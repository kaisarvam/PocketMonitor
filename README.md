<div align="center">

# Pocket Monitor 2.0

**A big-screen monitor and remote for the DJI Osmo Pocket 4 Pro, for Android.**

[![Build](https://github.com/kaisarvam/PocketMonitor/actions/workflows/build.yml/badge.svg)](https://github.com/kaisarvam/PocketMonitor/actions/workflows/build.yml)
[![Release](https://img.shields.io/github/v/release/kaisarvam/PocketMonitor)](https://github.com/kaisarvam/PocketMonitor/releases/latest)
[![License](https://img.shields.io/badge/license-Apache%202.0-blue)](LICENSE)

[**Download the APK**](https://github.com/kaisarvam/PocketMonitor/releases/latest) ·
[User guide](docs/USER_GUIDE.md) ·
[What's new](CHANGELOG.md)

<img src="docs/screenshots/live-video.jpg" alt="Live view in Video mode" width="100%">

</div>

Live view, camera and gimbal control, HDR and Super Resolution photos, 60 filming tutorials, a gallery,
a photo editor and colour grading with LUTs. Written in plain Java.

*Screenshots show the real app with demo values; a flat colour stands in for the camera picture.*

> This is an independent project. It is not affiliated with or endorsed by DJI.

## New in 2.0

- **A redesigned interface:** a mode bar along the bottom, photo types above the picture, settings in side
  panels, and icons with labels.
- **60 special move tutorials**, each animated, with a walkthrough of which buttons to press.
- **Offline mode:** tutorials, app guides and saved files work without a camera.
- **Manual Super Resolution (Beta):** the gimbal takes a grid of photos and they are joined into one wider picture.
- **Better metering:** photo modes set exposure themselves and lock it only after you tap Start.
- **Full-detail viewing:** magnified photos show every pixel of the file, edited or not.

## The screen

| Video | Photo |
| :---: | :---: |
| <img src="docs/screenshots/live-video.jpg" alt="Video mode"> | <img src="docs/screenshots/live-photo.jpg" alt="Photo mode"> |
| Record, zoom, gimbal stick, position gauges and drawn paths | Standard, SuperPhoto, HDR and Super Res above the picture |

## Camera menus

| Exposure | Colour | Format |
| :---: | :---: | :---: |
| <img src="docs/screenshots/exposure.jpg" alt="Exposure panel"> | <img src="docs/screenshots/color.jpg" alt="Colour panel"> | <img src="docs/screenshots/format.jpg" alt="Format panel"> |
| Auto or manual, compensation, white balance | Normal, 10-bit, HDR, D-Log, D-Log2 | 1080p or 4K and frame rate |

| Gimbal | Tracking and focus | Audio |
| :---: | :---: | :---: |
| <img src="docs/screenshots/gimbal.jpg" alt="Gimbal panel"> | <img src="docs/screenshots/tracking.jpg" alt="Tracking panel"> | <img src="docs/screenshots/audio.jpg" alt="Audio panel"> |
| Recenter, follow modes, speed, selfie flip | Subject and face tracking, focus mode | Channels, wind reduction, direction, vocal boost |

| Photo settings | Monitor aids | LUT preview |
| :---: | :---: | :---: |
| <img src="docs/screenshots/photo-settings.jpg" alt="Photo settings"> | <img src="docs/screenshots/monitor.jpg" alt="Monitor aids"> | <img src="docs/screenshots/lut.jpg" alt="LUT preview"> |
| Aspect ratio, file type, timer | Grid, level, histogram, zebra, peaking, false colour | Built-in looks and your own `.cube` files |

## Learn to shoot

| 60 special moves | App guides |
| :---: | :---: |
| <img src="docs/screenshots/tutorial.jpg" alt="Special move tutorial"> | <img src="docs/screenshots/guides.jpg" alt="App guides"> |
| What the camera sees, where you walk, and each step | Short animations for every mode and setting |

The tutorials only teach: they never move or zoom the camera.

## Works without a camera

<img src="docs/screenshots/home.jpg" alt="Connect screen with offline choices" width="70%">

## Everything else

- Bluetooth pairing, live view over the camera's own Wi-Fi, and automatic reconnect
- Manual HDR (Beta): 5 to 8 bracketed photos merged on the device
- Gimbal joystick, one-tap centre front or back, and paths you draw for the gimbal to trace
- Gallery with playback, favorites, multi-select, download, share and delete
- Photo editor for JPEG and RAW: tone, colour, crop, detail, healing, brush and portrait tools
- Layered colour grading with LUTs, saved as a new copy

See [docs/FEATURES.md](docs/FEATURES.md) for what has been confirmed on real hardware.

## Getting started

1. Install the APK (Android 10 or newer, ARM) and allow Bluetooth (nearby devices).
2. Turn the camera on, open the app and tap **Scan for cameras**. After the first time, the app connects to the
   saved camera by itself (this can be switched off under **Monitor**).
3. Pick your camera, tap **Approve** on its screen, and allow the Wi-Fi connection.

For manual exposure and D-Log modes, switch PRO on at the camera first.

DJI's official LUT files are not included. To use the D-Log2 looks, download the Pocket 4P LUTs from DJI and
add them in the app with **Import .cube**, keeping their original file names.

## Build

You need JDK 17 and the Android SDK (platform 36).

```sh
./gradlew testDebugUnitTest assembleDebug
```

On Windows use `.\gradlew.bat`. The APK is written to `app/build/outputs/apk/debug/`.

| Path (under `app/src/main/java/com/pocketmonitor/app`) | Contents |
| --- | --- |
| `.` | Screens and on-screen controls |
| `moves` | Special move tutorials and their animations |
| `ble` | Bluetooth scan and pairing |
| `net` | Camera Wi-Fi and data link |
| `protocol` | Camera message encoding and parsing |
| `video` | Decoding, stitching, LUTs, grading and export |

## Known limitations

- Tested with one camera (Osmo Pocket 4 Pro) and one tablet (Xiaomi Mi Pad 6).
- Laid out for tablets; phone screens have not been checked.
- Manual HDR and Super Resolution need a tripod and a still scene. HDR has not been retested since the latest
  exposure change.
- Super Resolution can leave a faint double edge where photos meet; the source photos are kept when a join
  could not be checked.
- The special moves have not all been filmed for real.
- Favorites are kept in the app, not written to the camera.

## Privacy

Face detection runs on the device with Google ML Kit, which sends usage diagnostics to Google.

## Contributing

Issues and pull requests are welcome. See [CONTRIBUTING.md](CONTRIBUTING.md).

## Credits and licence

A Java rewrite of [OpenPocketCine](https://github.com/erik-sutton95/OpenPocketCine) and parts of
[OpenCine](https://github.com/erik-sutton95/OpenCine) by Erik Sutton and contributors.
Licensed under [Apache 2.0](LICENSE). See [NOTICE](NOTICE).
