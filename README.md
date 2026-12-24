# OpenRide

<p align="center">
  <img src="docs/screenshots/header.png" width="100%" alt="OpenRide: the open source bike app for your workout" />
</p>

OpenRide is a free workout app for the Peloton Bike (Gen 2) and Bike+. It shows your live numbers, plays free cycling classes from YouTube, has 12 mini-games you control by pedaling, and keeps a history of every ride. You don't need a Peloton subscription.

You install it on the bike's own tablet with [OpenPelo](https://github.com/doudar/Openpelo), a free tool for your computer. There's no rooting, and you can uninstall it at any time.

<p align="center">
  <img src="docs/screenshots/class.png" width="49%" alt="A class: the video, with time elapsed and remaining on the left, buttons on the right, and cadence, output, a live graph, resistance and heart rate below" />
  <img src="docs/screenshots/live_ride.png" width="49%" alt="Just Ride: large cadence, output and resistance numbers with the power zone, above the same metrics bar" />
</p>

[Install](#getting-the-app) · [What's new](CHANGELOG.md) · [Features](#what-it-does) · [Mini-games](#mini-games-beta) · [Get help](#help-and-feedback) · [Support the project](#support-openride)

## What it does

### Ride

**Just Ride** starts straight away, or you can set a time or output goal first. Classes and Just Ride share one bar with your cadence, output, resistance, speed, distance and total output. It also graphs the last two and a half minutes, and you tap a number to choose what it shows.

- Set your FTP to see which of seven power zones you're in.
- Pair a Bluetooth heart rate strap to see your heart rate. Add your birth year or max heart rate and it shows your heart rate zone too. A watch paired through [Grupetto](https://github.com/doudar/grupetto) also works.
- The ride pauses when you stop pedaling. You can turn that off in Settings.
- Load a GPX route and follow your progress along it.

<p align="center">
  <img src="docs/screenshots/home.png" width="49%" alt="The Home tab: start a ride, set a goal or enter the games" />
  <img src="docs/screenshots/edit_profile.png" width="49%" alt="Edit profile: weight, FTP, birth year and max heart rate, with the five heart rate zones they give" />
</p>

### Take a class

The **Classes** tab collects free cycling videos from YouTube, both coached workouts and scenic rides. Filter them by type or length, hide the ones you've finished, or tap **Random ride**. You can add your own channels and playlists in **Settings → Content sources**.

Your numbers and the buttons sit around the video and never cover it. The screen shows the time left in the class, and tapping the timers hides them. Fullscreen gives the video the room the numbers used, and keeps your music controls beside it. You can also mute the class and ride to your own music.

<p align="center">
  <img src="docs/screenshots/classes.png" width="49%" alt="The Classes tab: rows of cycling videos with filters for type and length" />
  <img src="docs/screenshots/class_fullscreen.png" width="49%" alt="A fullscreen class, with buttons for music and leaving fullscreen beside the video" />
</p>

### Look back at your rides

**History** has your totals, personal records and a calendar of past rides. Back after a break? Reset your PRs and start fresh; your rides stay. Open a ride to see its graphs, and your time in each heart rate zone if you've set one up. Everyone in the house gets their own profile, picture and history.

- Export a ride as TCX or CSV.
- Import your past rides from Peloton's workout-history CSV in **Settings → Advanced → Import Peloton history**. That file only has a summary of each ride, so imported rides have no graphs.
- Send each ride to Home Assistant or your own server with a [ride webhook](docs/WEBHOOK.md).
- OpenRide saves a backup on the bike after every ride. **Settings → Advanced → Back up** makes a copy to keep somewhere else.

<p align="center">
  <img src="docs/screenshots/history.png" width="49%" alt="The History tab: lifetime totals, personal records, past rides and a calendar" />
  <img src="docs/screenshots/ride_summary.png" width="49%" alt="A ride summary: heart rate over the ride, and the time spent in each zone" />
</p>

### Use other apps while you ride

Start a ride, then switch to Netflix, Zoom, a browser or any other app. OpenRide keeps recording, and your numbers float on top as a bubble, a single row or a full card with a graph. Drag it anywhere and pinch to resize it. OpenRide asks once if you want this. You can change it later with **Settings → Advanced → Display OpenRide in other apps**.

<p align="center">
  <img src="docs/screenshots/overlay_bubble.png" width="32%" alt="The bubble: output, cadence and resistance in a small circle over a video of a dirt road" />
  <img src="docs/screenshots/overlay_compact.png" width="32%" alt="The row: time, output, cadence, resistance, heart rate and distance in one line over the video" />
  <img src="docs/screenshots/overlay_expanded.png" width="32%" alt="The full card: output, cadence and resistance with a live graph, averages, bests, heart rate zone, and Pause and End buttons" />
</p>

### Play your own music

OpenRide shows the song playing in your music app, with its cover and buttons for previous, play/pause and next. The player is in the top bar, on Just Ride, beside a class and in the games. It has been tried on the bike with Spotify, Apple Music, Pandora, SiriusXM and Plexamp.

To set it up, tap **Set up music** at the top of the screen, pick your app, and follow the steps to turn on OpenRide in Android's settings. Android calls this notification access, because that's how it shares what's playing. OpenRide doesn't read or store your notifications, and none of it leaves the bike.

You can change either choice later in **Settings**, under **Music**.

You still pick songs and playlists in the music app itself. If the player disappears after a long pause, press play in the music app to bring it back.

### Set it up your way

Everything is in **Settings**: miles or kilometers, auto-pause, class captions, backups and what OpenRide is allowed to do on the tablet.

<p align="center">
  <img src="docs/screenshots/settings.png" width="70%" alt="The Settings tab: your profile, ride preferences, classes and music, with everything else under Advanced" />
</p>

## Mini-games (BETA)

Open the **Games** tab and tap **Enter Games**. Your cadence, resistance and power are the controller. Play one game, ride a circuit or build your own, and the whole visit is saved as one ride.

<p align="center">
  <img src="docs/screenshots/game_kart_race.png" width="49%" alt="Kart Race: racing along a harbour at sunset, fourth of eight" />
  <img src="docs/screenshots/game_dodge_ball.png" width="49%" alt="Dodge Ball: a ball rolling toward you down an open road" />
</p>
<p align="center">
  <img src="docs/screenshots/game_power_grid.png" width="49%" alt="Power Grid: a generator shed lighting up a valley town at night" />
  <img src="docs/screenshots/game_gate_crasher.png" width="49%" alt="Gate Crasher: cantering toward a fence, seen between the horse's ears" />
</p>

| Game | How it plays |
| --- | --- |
| **Dodge Ball** | A first-person ride down an open road. **Lean your head** to dodge balls coming at you, or switch to *Catch* mode and lean into the gold ones. Keep your cadence above the floor so your points count. Uses the camera. |
| **Tug of War** | A rope across a river and a robot on the other bank. Your watts against its watts: out-pedal the bot to win the round, and brace through its surges. Best-of-rounds matches. |
| **Safe Cracker** | A vault dial that you turn with the **resistance knob**. Hit each number and hold it to crack the safe, then move to the next, but keep your power under the cap or the alarm trips. |
| **Cadence Karaoke** | A neon tunnel with a target rpm set to the beat. Pedal at the target to keep the ball in the box; the **−** and **+** buttons set the pace you're comfortable with. |
| **Kart Race** | A Grand Prix of 3-lap races against seven rivals on four tracks. Pedal to drive, **lean your head** to steer, add resistance to drift and charge a boost, and tap to use the items you pick up. Pick your kart and starting track in the hub. Uses the camera. |
| **Watt Lane** | A glowing lane across the screen, and your watts set the arrow's height. Stay in the lane as it rises and falls, and catch the jumps it announces. A gentle warm-up. |
| **Balloon Pump** | Your pedaling drives an air pump. Push past the line to fill each balloon, which gets harder to fill near the end, then tie it off. Race to fill a set number, or fill as many as you can. |
| **Keepy Uppy** | Keep a balloon in the air over a fan your pedaling drives, while gusts, rain and birds push it down. Turn on *Steer* to **lean** and slide the fan under it. |
| **Power Grid** | Your bike turns a valley town's generator. Keep up with the evening's demand to light the houses, the street lamps, the funfair and the stadium, and push through storm repairs. |
| **Ready for Launch** | Fill the rocket's tank, then push hard at liftoff to climb through the clouds to orbit and on toward the Moon. One launch a round. |
| **The Pull** | A sled pull at a county fair. The sled gets heavier the further you drag it, so see how far you can get. Just Ride only. |
| **Gate Crasher** | Show jumping, seen from the saddle. Pedal to canter round the course and **stand up** on the bike at each fence's take-off line to clear it. Uses the camera. |

<details>
<summary>More game screenshots</summary>

<p align="center">
  <img src="docs/screenshots/game_tug_of_war.png" width="49%" alt="Tug of War: a rope across a river, pulling against a robot" />
  <img src="docs/screenshots/game_safe_cracker.png" width="49%" alt="Safe Cracker: a dial to turn with the resistance knob" />
</p>
<p align="center">
  <img src="docs/screenshots/game_cadence_karaoke.png" width="49%" alt="Cadence Karaoke: keep the ball in the box by holding a target cadence" />
  <img src="docs/screenshots/game_kart_race_options.png" width="49%" alt="Kart Race in the hub: pick your kart and starting track" />
</p>
<p align="center">
  <img src="docs/screenshots/game_watt_lane.png" width="49%" alt="Watt Lane: a glowing lane to follow, with a jump coming up" />
  <img src="docs/screenshots/game_balloon_pump.png" width="49%" alt="Balloon Pump: a brass pump filling a gold balloon on a pier at night" />
</p>
<p align="center">
  <img src="docs/screenshots/game_keepy_uppy.png" width="49%" alt="Keepy Uppy: a red balloon over a fan in a meadow, with a rain cloud and a bird" />
  <img src="docs/screenshots/game_ready_for_launch.png" width="49%" alt="Ready for Launch: a rocket in orbit above the Earth, the Moon ahead" />
</p>
<p align="center">
  <img src="docs/screenshots/game_the_pull.png" width="49%" alt="The Pull: hauling a sled down a dirt track past a cheering crowd" />
</p>

</details>

You can play a game for a set time or for as long as you like, on Easy, Standard or Hard. Dodge Ball, Tug of War and Safe Cracker can also run for a set number of rounds.

### Circuits

A circuit is an interval workout made of games, with a warm-up, work and recovery. Choose 20, 30 or 45 minutes, and you'll get a new mix of games each time. You can also build and save three of your own, with up to 12 games and 90 minutes each.

<p align="center">
  <img src="docs/screenshots/games_hub.png" width="49%" alt="The Games hub: games and circuits to pick from" />
  <img src="docs/screenshots/circuit_progress.png" width="49%" alt="A 30-minute circuit: its warm-up, work and recovery segments, ready to start" />
</p>

### Good to know

- **Set your FTP** in **Settings → Edit profile**. Games base their power targets on it, and use 150 W until you do.
- **The camera is optional.** Dodge Ball, Kart Race and Gate Crasher use it to see where your head is, and so do the lean modes in Tug of War and Keepy Uppy. Nothing is recorded or saved. Without it, circuits skip the games that need it. A well-lit room helps.
- **Resistance earns points.** In Dodge Ball and Tug of War, more resistance multiplies your score by up to 1.5, as long as you're pedaling at 60 rpm or more.
- **Game music** turns off while your own music plays. You can change that in the hub's settings.

The games are still being tuned. If one was too hard, too easy or lost track of you, [tell us](https://github.com/digitalducktape/openride/issues/new).

## Getting the app

### Install with OpenPelo

1. Set up OpenPelo on your computer and [connect it to the bike](https://github.com/doudar/Openpelo#connect-a-device).
2. Choose the bike under **Target Device**. Under **Compatible applications**, open **Fitness** and tick **OpenRide**.
3. Click **Install selected**.
4. Open OpenRide on the bike and add a rider.

On a Bike+, tap **OK** if the tablet asks about USB access. That's how OpenRide reads the bike.

### Install with adb

If you already use `adb`, download the latest `openride-real-*.apk` from the [Releases page](https://github.com/digitalducktape/openride/releases/latest) and run:

```sh
adb install -r openride-real-*.apk
```

### Make it the bike's home screen

Turn on **Settings → Advanced → Use OpenRide as home** and choose OpenRide when Android asks. Turning it off brings back the bike's own home screen. Before you rely on it, read the [install guide](docs/INSTALL.md). It covers how to stop a Peloton software update from undoing this, and what to do if Peloton's screen still appears on top.

### Update

OpenRide checks for a new version each time it starts and shows a notice when there is one. You can also check in **Settings → About & support**. The [changelog](CHANGELOG.md) lists what changed in every release.

If OpenRide closes as soon as you open it, you probably have 1.4 or older and a newer Peloton update. [Install the latest version from a computer](docs/INSTALL.md#if-the-bikes-numbers-stop-after-a-peloton-update) to fix it.

## Privacy

Your rides stay on the bike unless you export them, make a backup elsewhere or set up a ride webhook.

OpenRide asks once if you'd like to share anonymous counts of which screens and features you use, and sends nothing unless you agree. The counts never include names, heart rate, power, or song or artist info. [docs/TELEMETRY.md](docs/TELEMETRY.md) lists exactly what's sent, and you can change your mind in **Settings → Advanced → Share app usage metrics**.

## Help and feedback

[Open an issue](https://github.com/digitalducktape/openride/issues/new) for bugs, questions and ideas. Tell us which bike you have (Gen 2 or Bike+) and what you were doing when it happened. A screenshot helps.

## Support OpenRide

OpenRide is free and always will be. If you enjoy it and want to help keep it going, you can buy the developer a coffee. The same page is a QR code on the bike, under **Settings → About & support**.

<a href="https://buymeacoffee.com/digitalducktape"><img src="https://img.buymeacoffee.com/button-api/?text=Support%20OpenRide%20Development&emoji=&slug=digitalducktape&button_colour=5F7FFF&font_colour=ffffff&font_family=Bree&outline_colour=000000&coffee_colour=FFDD00" alt="Support OpenRide Development on Buy Me a Coffee" /></a>

## For developers

Pull requests are welcome, from typo fixes to new games. Small ones are easiest to review, and it's worth opening an issue before you start something big. New games need original names, art, audio and code, or ones under a permissive license.

The app is written in Kotlin with Jetpack Compose and runs on Android 10 or newer. The games are a [Godot 4.7.2](https://godotengine.org/download/archive/) project in `games/`, built into the same APK. To build it, you need Java 21 and the Godot editor:

```sh
export GODOT_BIN=/Applications/Godot.app/Contents/MacOS/Godot   # wherever Godot 4.7.2 is
./gradlew :app:assembleDebugReal     # the bike build
./gradlew :app:testDebugUnitTest     # the Kotlin tests, which don't need Godot
```

The bike build is saved to `app/build/outputs/apk/debugReal/app-debugReal.apk`. `:app:assembleDebug` builds a version with simulated sensors that also runs in an emulator, so you can work on most of the app without a bike. GitHub Actions runs the Kotlin and Godot tests on every pull request.

| Document | What it covers |
| --- | --- |
| [GAMES.md](docs/GAMES.md) | How the games work and how to add one |
| [SENSOR_PROTOCOL.md](docs/SENSOR_PROTOCOL.md) | How OpenRide reads the bike |
| [DEVICE.md](docs/DEVICE.md) | The bikes and tablets it's been tested on |
| [MAIN_UI_REFRESH.md](docs/MAIN_UI_REFRESH.md) | The app's screens and design rules |
| [DECISIONS.md](docs/DECISIONS.md) | Why things are built the way they are |
| [INSTALL.md](docs/INSTALL.md) | Detailed setup, updates, and publishing a release |

## License

OpenRide is released under the [Apache License 2.0](LICENSE). Attributions for
prior community work and bundled dependencies are in
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

OpenRide's built-in bike reader is based on [AfferFree](https://github.com/doudar/AfferFree) by
[doudar](https://github.com/doudar) (MIT License).

The dirt road in the class and floating card pictures is from [Dirt Road Drive](https://dareful.com/dirt-road-drive/), courtesy of [Dareful](https://dareful.com), [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).

## Independent project, not affiliated with Peloton

OpenRide is an independent, non-commercial project. It is **not affiliated with,
authorized, sponsored, or endorsed by Peloton Interactive, Inc.** "Peloton" and
"Peloton Bike" are trademarks of their owner, used here only to describe the
hardware OpenRide runs on.

OpenRide ships **no Peloton source code, artwork, branding, audio, video, or
class content**. It reads the bike's own sensor values through an existing,
unprotected on-device service (no root, no firmware modification) purely for
interoperability, and streams third-party workout videos through YouTube's
official player. Any UI resemblance is limited to common layout and interaction
patterns. For the reverse-engineering and trademark basis, see
[docs/INTEROP.md](docs/INTEROP.md).
