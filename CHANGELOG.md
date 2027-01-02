# Changelog

What changed in each OpenRide release, newest first. The APKs are on the [Releases page](https://github.com/digitalducktape/openride/releases).

## 1.7.0 (not released yet)

Most of this release was built by [jimbasilio](https://github.com/jimbasilio), with interval workouts from [pyrr](https://github.com/pyrr) and smoother video from [NikoWeaver](https://github.com/NikoWeaver). Thank you!

### Added

- Interval workouts in Just Ride. Pick a preset or set your own warm-up, rounds, hard, recovery and cooldown. You get a countdown, a cadence to aim for, the whole workout as blocks, and beeps before each change that you can mute. Each part says how hard to go, and the cadence box turns green when you're on target. History and the summary show how each part went. ([#139](https://github.com/digitalducktape/openride/issues/139), [#140](https://github.com/digitalducktape/openride/pull/140), [#148](https://github.com/digitalducktape/openride/pull/148), [#151](https://github.com/digitalducktape/openride/pull/151))
- A guided 20-minute FTP test, from **Intervals** on Home or **Settings → FTP**. It shows your average as you go and suggests a new FTP at the end. A checkered flag marks the end of the 20 minutes, and the cooldown winds down in four steps. ([#148](https://github.com/digitalducktape/openride/pull/148), [#151](https://github.com/digitalducktape/openride/pull/151))
- An **FTP & zones** page with your FTP over time and your seven power zones. ([#148](https://github.com/digitalducktape/openride/pull/148))
- Race your own best when you take a class again, or on a Just Ride with a time goal. Beat it and you get a crown and fireworks. Only rides from 1.7 on can be raced. ([#135](https://github.com/digitalducktape/openride/pull/135))
- A new Home with your week, your last classes, and 20, 30, 45 and 60 minute goals. Games has its own tile under Just Ride. ([#136](https://github.com/digitalducktape/openride/pull/136))
- A page for each class with your past rides on it. Nothing records until you tap **Start class**. ([#136](https://github.com/digitalducktape/openride/pull/136))
- **Ride again** in History, and **Reset PRs** for a fresh start that keeps your rides. ([#136](https://github.com/digitalducktape/openride/pull/136))
- Distance is saved with every ride, with weekly, monthly and lifetime totals. Older rides get theirs from their recorded power. It's also in the history CSV and the ride webhook. ([#141](https://github.com/digitalducktape/openride/issues/141), [#144](https://github.com/digitalducktape/openride/pull/144))
- Power and heart rate zones on the floating card. ([#129](https://github.com/digitalducktape/openride/pull/129))

### Changed

- History and the ride summary name the class, who made it, and whether you ended early. A class counts as completed only if you finish it. ([#134](https://github.com/digitalducktape/openride/pull/134))
- Going back during a ride asks if you want to pause, end or stay. The ride shows on the other tabs, and a class picks up where you left it. ([#132](https://github.com/digitalducktape/openride/pull/132))
- When a class ends you can keep riding or finish and save. ([#132](https://github.com/digitalducktape/openride/pull/132))
- The same choice comes up when a Just Ride reaches its goal. If you've stopped pedaling, the ride saves itself after a minute. ([#148](https://github.com/digitalducktape/openride/pull/148))
- Lifetime totals and personal records have their own cards at the top of History. ([#148](https://github.com/digitalducktape/openride/pull/148))
- Bigger cadence and resistance numbers in Just Ride. ([#133](https://github.com/digitalducktape/openride/pull/133))
- **Settings** keeps the everyday choices on its first page and the rest under **Advanced**. ([#133](https://github.com/digitalducktape/openride/pull/133))
- Classes start with captions hidden, unless you've chosen otherwise. ([#133](https://github.com/digitalducktape/openride/pull/133))
- One **Set up music** button walks you through music access. ([#130](https://github.com/digitalducktape/openride/pull/130))
- A ride under a minute can be discarded when you end it. ([#134](https://github.com/digitalducktape/openride/pull/134))
- The summary suggests a new FTP only if it beats the one you have. ([#134](https://github.com/digitalducktape/openride/pull/134))

### Fixed

- Class video no longer stops and starts on the original Bike, whose tablet has an older web player. ([#73](https://github.com/digitalducktape/openride/issues/73), [#138](https://github.com/digitalducktape/openride/pull/138))
- The floating card goes back to where you put it after you close the full view. ([#129](https://github.com/digitalducktape/openride/pull/129))
- Opening Games over a paused ride asks what to do with that ride first. Before, nothing you played was recorded. ([#142](https://github.com/digitalducktape/openride/pull/142))
- The 30 min filter finds classes that run a little over 30 minutes. ([#134](https://github.com/digitalducktape/openride/pull/134))
- **Restore from file** no longer closes the app on a tablet with no file browser. ([#133](https://github.com/digitalducktape/openride/pull/133))
- On a regular Bike with Peloton's November 2026 update, OpenRide could freeze the numbers in Peloton's own ride when it read the bike at the same time. It now tries that ride's numbers first. The idea is from [AfferFree](https://github.com/doudar/AfferFree) 0.3.7. It hasn't been tried on a bike yet.
- OpenRide recognizes a Bike+ with Peloton's newer sensor board when it reads through AfferFree. Nobody on the team has one to try.

### Before you update

1.7 upgrades the ride database, and older versions can't open it afterwards. If you might go back, tap **Settings → Back up** first and keep the file somewhere off the bike.

## 1.6.0 (2026-12-23)

Most of this release was built by [jimbasilio](https://github.com/jimbasilio). Thank you!

### Added

- Heart rate zones. Enter a birth year or a max heart rate in **Settings → Edit profile**, and your heart rate shows its zone on the ride screens and the floating card. The ride summary shows your time in each zone. ([#115](https://github.com/digitalducktape/openride/pull/115), [#116](https://github.com/digitalducktape/openride/pull/116))
- A live graph of the last two and a half minutes in classes and Just Ride. Tap cadence, output, resistance or heart rate to choose what it shows. ([#117](https://github.com/digitalducktape/openride/pull/117), [#122](https://github.com/digitalducktape/openride/pull/122))
- A seven-zone power gauge under your output, if you've set an FTP. ([#117](https://github.com/digitalducktape/openride/pull/117), [#122](https://github.com/digitalducktape/openride/pull/122))
- The time left in a class. Tap the timers to hide them. ([#118](https://github.com/digitalducktape/openride/pull/118), [#121](https://github.com/digitalducktape/openride/pull/121))
- Music controls beside a fullscreen class, and a way to turn on music access without leaving the class. ([#118](https://github.com/digitalducktape/openride/pull/118), [#121](https://github.com/digitalducktape/openride/pull/121))
- Heart rate from a watch paired through [Grupetto](https://github.com/doudar/grupetto). A paired strap takes priority. ([#114](https://github.com/digitalducktape/openride/pull/114))
- OpenRide can tell Grupetto 0.0.81 or newer when a ride starts, pauses or ends, so a paired watch can follow along. Android asks for permission once. ([#120](https://github.com/digitalducktape/openride/pull/120))
- OpenRide asks once if you want your numbers over other apps, so you no longer have to find the switch in **Settings** first. The switch is still there. ([#124](https://github.com/digitalducktape/openride/issues/124))
- Support for a regular Bike with Peloton's newer tablet (`g700`, Android 13), based on [AfferFree](https://github.com/doudar/AfferFree) 0.3.3. It hasn't been tried on that tablet yet.

### Changed

- In a class, your numbers and the buttons sit around the video and no longer cover it. ([#113](https://github.com/digitalducktape/openride/pull/113))
- Just Ride uses the same metrics bar and the same Pause and End buttons as a class. ([#119](https://github.com/digitalducktape/openride/pull/119), [#122](https://github.com/digitalducktape/openride/pull/122))

### Fixed

- OpenRide can read the sensors through Grupetto when both are installed, so they don't compete for the bike's USB connection. ([#111](https://github.com/digitalducktape/openride/pull/111))
- **Hide class captions** also catches captions that load late, at the start of a class. ([#112](https://github.com/digitalducktape/openride/pull/112))
- On a Bike+ with Grupetto or AfferFree installed, resistance and output could drop to 0 when the apps competed for the bike's USB connection. OpenRide now has permission to share their connection and backs off when another app is using it. If Android refuses, a notice says how to fix it. ([#123](https://github.com/digitalducktape/openride/pull/123))
- Automatic backups no longer pile up, or stop altogether, after OpenRide is reinstalled. ([#126](https://github.com/digitalducktape/openride/pull/126))
- The first tap after starting a ride is no longer lost.
- **Settings** fits on one screen again, with no scrolling.
- The keyboard no longer covers the field you're typing in on **Edit profile**.

### Before you update

1.6 upgrades the ride database, and older versions can't open it afterwards. If you might go back, tap **Settings → Back up** first and keep the file somewhere off the bike.

## 1.5.0 (2026-12-20)

### Added

- Ride webhook: send a summary of each ride to an address you choose, such as Home Assistant or your own server. It's off until you set it up, and each rider has their own. See [what's sent](docs/WEBHOOK.md). Thanks to johnnnjoseph. ([#106](https://github.com/digitalducktape/openride/pull/106))
- Auto-pause can be turned off, so the ride and class keep going when you stop pedaling. Thanks to jimbasilio. ([#107](https://github.com/digitalducktape/openride/pull/107))
- A setting to hide class captions. The CC button still turns them on. Thanks to jimbasilio. ([#108](https://github.com/digitalducktape/openride/pull/108))

### Fixed

- Peloton's November 2026 update blocks other apps from the bike's sensors and made OpenRide close on opening. OpenRide now opens normally and reads the bike directly, with no second app to install. If yours already closes on opening, [install the new version from a computer](docs/INSTALL.md#if-the-bikes-numbers-stop-after-a-peloton-update). Thanks to jimbasilio for the PR ([#109](https://github.com/digitalducktape/openride/pull/109)) and to [doudar](https://github.com/doudar), whose open source [AfferFree](https://github.com/doudar/AfferFree) it's built on.

## 1.4.0 (2026-12-06)

### Added

- Ride stats over other apps. Start a ride, switch to Netflix, Zoom, a browser or anything else, and your ride keeps recording. A bubble, a single row or a full card floats on top; drag it anywhere and pinch to resize it. Thanks to DarkWingMcQuack for the idea. ([#100](https://github.com/digitalducktape/openride/issues/100))
- Metric units. ([#103](https://github.com/digitalducktape/openride/issues/103))

### Changed

- Settings fits on one page. ([#104](https://github.com/digitalducktape/openride/pull/104))

## 1.3.0 (2026-11-14)

### Added

- A Low, Normal or High setting for lean steering in the camera games. ([#96](https://github.com/digitalducktape/openride/pull/96))
- Anonymous usage metrics, off unless you agree to share them. See [exactly what's sent](docs/TELEMETRY.md). ([#91](https://github.com/digitalducktape/openride/pull/91))

### Fixed

- Lean steering is steadier around the center. ([#96](https://github.com/digitalducktape/openride/pull/96))
- OpenRide handles it more clearly when the bike's sensors don't answer. ([#97](https://github.com/digitalducktape/openride/pull/97))
- Games no longer pause by surprise while you're setting one up. ([#98](https://github.com/digitalducktape/openride/pull/98))

## 1.2.0 (2026-11-12)

### Added

- Seven games: Watt Lane, Balloon Pump, Keepy Uppy, Power Grid, Ready for Launch, The Pull and Gate Crasher. Their main goals take about a third of your FTP, and pushing harder earns more stars. ([#87](https://github.com/digitalducktape/openride/pull/87))
- **Mute class**, so you can ride to your own music. A class you open while music is playing starts muted. ([#89](https://github.com/digitalducktape/openride/pull/89))
- Import your Peloton workout history from its CSV export, and delete a ride from its details screen. Thanks to coyotemojo and Drewmiller1 for asking for these. ([#89](https://github.com/digitalducktape/openride/pull/89))
- **About & support** shows what's new in your version, where to send feedback, and how to help fund the app.

### Changed

- Circuits pick from a pool of games for each part, so the same circuit plays differently each time. ([#87](https://github.com/digitalducktape/openride/pull/87))

### Fixed

- Classes ask YouTube for a video format the bike plays smoothly, so the picture no longer drops to 480p. ([#89](https://github.com/digitalducktape/openride/pull/89))

## 1.1.0 (2026-10-28)

### Added

- A music player in the top bar and on Just Ride that shows and controls what your music app is playing. Tried with Spotify, Apple Music, Pandora, SiriusXM and Plexamp. ([#65](https://github.com/digitalducktape/openride/pull/65))
- In the games, a **♪** button opens the player, and the game's own music stops while yours plays. ([#65](https://github.com/digitalducktape/openride/pull/65))
- A setting that makes OpenRide the bike's home screen, with no computer or `adb` needed. ([#64](https://github.com/digitalducktape/openride/pull/64))
- Your heart rate shows in the games. ([#65](https://github.com/digitalducktape/openride/pull/65))

### Fixed

- Heart rate straps connect reliably and reconnect when the link drops. ([#65](https://github.com/digitalducktape/openride/pull/65))
- Games fill the bike's screen, with no side bars. ([#66](https://github.com/digitalducktape/openride/pull/66))
- One sensor warning appears and clears on every screen, including when the bike's sensor board goes quiet. ([#67](https://github.com/digitalducktape/openride/pull/67))
- Pressing Home no longer opens a second copy of the app. ([#64](https://github.com/digitalducktape/openride/pull/64))
- Bigger readings on the ride screens, and form labels that no longer overlap their boxes.

## 1.0.0 (2026-10-22)

### Added

- The Games hub (BETA). Pick games and circuits, build your own circuits, and play as many as you like. The whole visit is saved as one ride. ([#58](https://github.com/digitalducktape/openride/pull/58))
- Kart Race, with four tracks and seven rivals. ([#58](https://github.com/digitalducktape/openride/pull/58))
- OpenRide is in [OpenPelo](https://github.com/doudar/Openpelo)'s app catalog.

### Changed

- A new look for the whole app: bigger controls, sensor and heart rate status always in view, tabs along the bottom, and a color for each rider. ([#59](https://github.com/digitalducktape/openride/pull/59))
- New graphics, music and sound effects in every game, and faster loading. ([#58](https://github.com/digitalducktape/openride/pull/58))

## 0.5.1 (2026-10-04)

### Fixed

- Long release notes no longer push the update button off the screen. ([#54](https://github.com/digitalducktape/openride/pull/54))
- The Games card on Home no longer collapses while an update notice is showing. ([#54](https://github.com/digitalducktape/openride/pull/54))

## 0.5.0 (2026-10-04)

### Added

- Mini-games (BETA): Dodge Ball, Tug of War, Safe Cracker and Cadence Karaoke, plus 20, 30 and 45-minute circuits. ([#48](https://github.com/digitalducktape/openride/pull/48), [#51](https://github.com/digitalducktape/openride/pull/51))

### Fixed

- The sensor connection recovers by itself if the bike's sensor service stops. ([#46](https://github.com/digitalducktape/openride/pull/46))

### Changed

- The download grew from about 28 MB to about 70 MB, because the games run on the [Godot](https://godotengine.org/) engine.

## 0.4.0 (2026-08-21)

### Added

- Bike+ support, in the same APK. Thanks to eggdev. ([#30](https://github.com/digitalducktape/openride/pull/30))
- Android 10 support, for the Bike+ and for bikes on older firmware.

### Fixed

- If the bike's sensors don't respond, the ride screen says so and doesn't show zeros as if they were real.

## 0.3.0 (2026-07-22)

The first release on GitHub.

### Added

- Just Ride with live cadence, resistance, output, speed and distance from a Peloton Bike (Gen 2).
- Time and output goals, FTP power zones, and auto-pause when you stop pedaling.
- A Classes tab with free YouTube cycling videos, filters, creator pages, and your own channels and playlists.
- A profile, picture and ride history for each rider, with personal records and a calendar.
- Ride export as TCX or CSV, automatic backups, and restore from a file.
- Bluetooth heart rate straps, and GPX routes you can follow during a ride.
- In-app updates from GitHub Releases.
