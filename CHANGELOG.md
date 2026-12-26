# Changelog

This project follows [Semantic Versioning](https://semver.org/).

## [2.4] - 2026-12-26

### Added
- Practice starts with a setup step: mode, follow mode, gimbal speed, joystick top speed, lens direction, zoom and
  tracking, each explained, with what the move needs in metres, degrees and stick push
- A simulated gimbal: follow modes, speeds, the reach of each axis and the Center buttons' swing
- Practice runs the app's own joystick code (top speed, soft start, braking near the ends) and range bars, and
  starts from the joystick top speed, follow mode and speed set in the Gimbal panel
- Tracking by drawing a box round the subject

### Fixed
- Practice and tutorial screens fit more screen shapes: keys no longer clipped on phones, the score card no longer overlaps the walking keys, long move names wrap, and tab and Pause labels fit on small tablets and unfolded phones
- Larger system text no longer cuts off the practice keys
- On very narrow screens the zoom bar is shorter, so it no longer runs under the gimbal stick
- The "In the app" walkthrough's Gimbal panel now shows Joystick top speed, and moves that use the gimbal
  stick have a step for setting it

### Changed
- Practice uses the shooting screen's own controls: zoom stick, gimbal stick, zoom buttons and bar, record
  button and the Center buttons
- Walking, height and turning moved to a separate "You" panel beside the zoom stick, under the left thumb
- "Keep walking" leaves you walking so the same thumb can zoom
- Larger touch targets on phones, and the tutorial's Pause button is no longer cut off on narrow screens
- Aim assist was removed; tracking does that job, as on the camera
- The live picture now fills the screen; where the camera's shape differs from the screen's, the edges of the preview are cropped (the recording is unchanged). Upright video is still shown whole

## [2.3] - 2026-12-26

### Added
- Practice mode for all 60 moves: walk, raise, aim and zoom a pretend camera around a demo subject
- Live advice, a dashed outline of where the subject should be, and your position on the route map
- A scored take out of 100 with up to three stars and tips; replay your take or watch it done properly
- Aim assist for moves that follow or circle the subject

### Changed
- The "Practice" list filter is now called "Harder"

### Fixed
- The sky could be drawn dim at the start of a move

## [2.2] - 2026-12-26

### Added
- Tutorials can read each step aloud with the phone's voice, waiting for it before moving on
- Drag across a tutorial's picture to move through the shot by hand, or tap it to enlarge it
- Mark moves as learnt, see the count, and list Easy, Practice, Hand-held or still-to-learn moves
- Previous and next step buttons and half speed
- The guide reopens on the move last chosen

### Changed
- A new person in the tutorial pictures, seen from the front, side and back and walking with the move
- Sky, hills, fuller trees, distance and zoom readout and a progress bar in the shot
- Arrows and Start and Stop marks on the route map, drawn closer for short moves

### Fixed
- "Special moves" and "JPEG+RAW" wrapped onto two lines on some phones

## [2.1] - 2026-12-24

### Added
- Joystick top speed in the Gimbal panel: 5 to 100% of full speed, 25% (the earlier speed) by default, with
  a reset. How far the stick is pushed still sets the speed, up to that limit
- A large camera battery badge, with a separate badge while charging

### Changed
- A layout made for phones: smaller controls around a clear middle, the gimbal buttons in one column, and
  tighter tutorial, guide and editor screens. Tablets keep their layout
- The whole display is used, including the area beside the camera cut-out, with the system bars hidden
- Tutorials draw the phone's own screen when shown on a phone
- The photo button shows a camera

### Fixed
- Closing a side panel with its cross left the sticks, record button, zoom and mode bars hidden
- Face boxes were never offered on wide phone screens

## [2.0] - 2026-12-23

### Changed
- Super Resolution joins on the first try, without asking to retry; the source photos are kept when a join
  could not be checked
- Photo mode meters for itself unless Manual is picked in the app
- Manual HDR and Super Resolution stay on auto exposure until Start, then lock exposure and focus
- Super Resolution sets its exposure from the live picture at a low ISO, holding back highlights
- A redesigned interface: a mode bar along the bottom, photo types above the picture, settings in side
  panels, icons with labels, and a restyled connect screen, gallery and editor
- Special moves are now tutorials only: nothing in them moves or zooms the camera

### Removed
- The camera setup and automatic turn and zoom of special moves

### Fixed
- Special moves opened from the live view were hidden behind the picture

### Added
- 60 special move tutorials, each with a walkthrough of the app's buttons
- Offline mode on the first screen: tutorials, app guides and saved files without a camera
- Manual Super Resolution (Beta, tripod): four photos around the view, or a 2×2, 3×3, 5×5 or 6×6 grid (up to 36
  photos), are joined into one wider picture on the device, then the source photos are removed. Tripod warning, locked exposure, white
  balance and focus, and one gallery tile per set.
- Magnifying a photo shows the file's full detail, also with a look, colour grade, crop, rotation, retouching or
  brush work applied. Saved copies keep every pixel of the photo (before, large ones were halved).

## [1.0.0] - 2026-12-23

Version 1. See the [user guide](docs/USER_GUIDE.md).

### Added
- Clear camera in the gallery: erases every file on the camera after two confirmations
- Reset to default values for the per-shot ISO and shutter of Manual HDR
- Manual HDR: 5 to 8 photos at one locked ISO, evenly spaced 0.5 to 2 stops apart (1.5 by default),
  merged on the device into one 4K JPEG
- Per-shot ISO and shutter speed for Manual HDR, and an option to show that ISO in the live view
- Merge to HDR in the gallery for photos you have already taken
- Photo settings: photo mode, aspect ratio, file type and timer, with the size in the top bar
- A photo editor: tune, white balance, curves, crop, rotate, perspective, detail, vignette, heal,
  brush, portrait, looks and colour lab, with undo and redo
- Editing of the camera's RAW (DNG) photos, saved as a copy
- RAW, JPG, D-Log and D-Log2 labels in the gallery
- A view of the files saved on the device that works without the camera
- The name of the applied LUT in the top bar
- Special moves: an animated guide to ten gimbal moves, with typed instructions, checks before you
  start, one-tap camera setup and a reminder that stays on the live view while filming
- The camera's part of a special move: it turns or zooms for you while you walk

### Changed
- Manual HDR starts with a 3-second countdown after the shutter, with no card check before the shots
- Video and photo settings are shown according to the shooting mode
- Smoother, slower zoom from the joystick, slider and buttons
- Smoother, slower gimbal movement with the joystick, drawn paths and special moves
- A drawn path is traced along its line, and Loop retraces it on the way back
- A compact move reminder at the bottom, clear of the picture

### Fixed
- A file whose number the camera does not give no longer stops the others from being deleted
- Select all and Delete in the gallery also deletes merged HDR pictures, after one confirmation
- Nothing the app sends can push the gimbal against the ends of its travel

### Known issues
- Manual HDR needs a tripod and a still scene; anything that moves can blur or show twice
- The camera can refuse one of the shutter speeds, and that exposure is then repeated
- Thin pale edges can show around fine patterns on very bright surfaces

## [0.1.1] - 2026-12-22

### Added
- Gallery favorites with a Favorites filter
- Delete photos and videos on the camera, with a confirmation first
- Multi-select in the gallery for download, favorite and delete
- Downloads that keep running with a progress notification
- Edit and Export menus, per-clip edits, grade presets and copy/paste of an edit
- Monitor aids: thirds grid, level, histogram, zebra, focus peaking and false colour
- The current ISO and shutter speed in the top bar
- Clean view that keeps the movement and zoom controls, a saved camera with one-tap connect, and a keep-screen-on option

### Changed
- On-screen buttons, sticks and the zoom row are nearly solid, so they stand out from the picture
- The path pad now covers only the range the gimbal can be sent to
- Redrawn connection screen, control panels and LUT list, with aligned top bars

### Fixed
- A Wi-Fi drop now reconnects over the live view instead of returning to the connection screen
- Reopening the app no longer creates a second screen that cannot find the camera
- Face boxes and hints no longer appear on top of controls
- Option buttons in panels are no longer cut off at the edge
- Gallery messages such as "Deleting…" are readable over the thumbnails

## [0.1.0] - 2026-12-22

First public release.

### Added
- Bluetooth pairing and live view over the camera's Wi-Fi
- Camera, zoom and gimbal controls, including drawn motion paths
- Face suggestions and subject tracking
- Media gallery with playback, download and share
- LUT preview, built-in looks, `.cube` import, layered colour grading and export

[1.0.0]: https://github.com/kaisarvam/PocketMonitor/releases/tag/v1.0.0
[0.1.1]: https://github.com/kaisarvam/PocketMonitor/releases/tag/v0.1.1
[0.1.0]: https://github.com/kaisarvam/PocketMonitor/releases/tag/v0.1.0
