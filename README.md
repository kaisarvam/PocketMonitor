<div align="center">

# Pocket Monitor 2.1

**A monitor and remote for the DJI Osmo Pocket 4P (Pocket 4 Pro), for Android phones and tablets.**

**Made for the Pocket 4P only.** It has not been tested with the Pocket 4, Pocket 3 or any other camera.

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

*Screenshots are from phones, with demo values; flat colours stand in for the camera picture and photos.*

> This is an independent project. It is not affiliated with or endorsed by DJI.

## New in 2.4

- **Practice with the real controls:** set up the camera first, then film with the same zoom stick, gimbal stick
  and record button as the shooting screen. Walking has its own separate panel.
- **Full-screen live view:** the picture now fills phones and tablets. The preview's edges are cropped where the
  shapes differ; recordings keep the whole frame.
- **Better fit on more screens:** practice and tutorial screens were adjusted for phones, tablets, unfolded
  phones and larger system text.

<img src="docs/screenshots/practice-setup.jpg" alt="Setting up the camera before practice" width="100%">

## New in 2.3

- **Practice mode:** rehearse any of the 60 moves on screen. Walk, aim and zoom a pretend camera around a
  demo subject, follow the live advice, and get a score with tips.

<img src="docs/screenshots/practice.jpg" alt="Practice mode" width="100%">

## New in 2.2

- **Better tutorials:** a new animated character, richer scenes and clearer route maps.
- **Hands free:** the steps can be read aloud while you practise.
- **Study your way:** drag through a shot, tap to enlarge it, slow it down, and mark the moves you have learnt.

## New in 2.1

- **Made for phones too:** a compact layout that uses the whole display, including beside the camera cut-out.
- **Joystick top speed:** choose how fast the gimbal turns with the stick pushed to its edge.
- **A bigger battery badge**, with a separate charging mark.
- **Fixed:** controls staying hidden after closing a panel, and missing face boxes on wide phones.

Everything from 2.0 is here: the redesigned interface, 60 special move tutorials, offline mode, Manual Super
Resolution (Beta) and full-detail viewing.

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
| Joystick top speed, recenter, follow modes, selfie flip | Subject and face tracking, focus mode | Channels, wind reduction, direction, vocal boost |

| Photo settings | Monitor aids | LUT preview |
| :---: | :---: | :---: |
| <img src="docs/screenshots/photo-settings.jpg" alt="Photo settings"> | <img src="docs/screenshots/monitor.jpg" alt="Monitor aids"> | <img src="docs/screenshots/lut.jpg" alt="LUT preview"> |
| Aspect ratio, file type, timer | Grid, level, histogram, zebra, peaking, false colour | Built-in looks and your own `.cube` files |

## Gallery and editor

| Saved files | Photo editor |
| :---: | :---: |
| <img src="docs/screenshots/gallery.jpg" alt="Gallery"> | <img src="docs/screenshots/editor.jpg" alt="Photo editor"> |
| Browse, filter, select, share and delete | Tune, curves, crop, heal, brush, portrait and looks |

## Learn to shoot

| 60 special moves | App guides |
| :---: | :---: |
| <img src="docs/screenshots/tutorial.jpg" alt="Special move tutorial"> | <img src="docs/screenshots/guides.jpg" alt="App guides"> |
| What the camera sees, where you walk, and each step, read aloud if you like | Short animations for every mode and setting |

<img src="docs/screenshots/walkthrough.jpg" alt="Which buttons to press" width="70%">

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

- Made for the Osmo Pocket 4P; tested with one Pocket 4P, one tablet (Xiaomi Mi Pad 6) and one phone (Galaxy S24 Ultra).
- The camera picture is 16:9, so wider screens show black at its sides.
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
