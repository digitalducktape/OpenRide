# Installing OpenRide on the Peloton Bike (Gen 2 / Bike+) tablet

This covers sideloading OpenRide onto the bike's stock tablet (Android 11 on the
Gen 2, Android 10 on the Bike+) via
[OpenPelo](https://github.com/doudar/Openpelo), enabling it as the tablet's home-screen
launcher, blocking OTA updates (so a firmware push can't undo any of this), and reverting
back to stock if you ever need to.

**Read this fully before starting**, especially the OTA section — the sequencing matters
(block updates *before* you're relying on anything here staying in place).

## 0. Prerequisites

- The bike's tablet, with USB debugging accessible per OpenPelo's own setup instructions.
- A computer with OpenPelo. Section 1 needs nothing else; the later sections use `adb`
  (part of the Android SDK platform-tools).
- OpenPelo itself set up per [its own docs](https://github.com/doudar/Openpelo) — this guide
  picks up *after* OpenPelo has ADB access working, it doesn't replace OpenPelo's setup.
- This repo built to a debug APK (`./gradlew assembleDebug`), or a release APK if you've set
  up signing — the output lands at `app/build/outputs/apk/debug/app-debug.apk` (or
  `.../release/app-release.apk`).

## 1. Install the app

**The easy way:** OpenRide is in [OpenPelo](https://github.com/doudar/Openpelo)'s app catalog.
In OpenPelo, select the bike under **Target Device**, tick **OpenRide** under **Compatible
applications** (the **Fitness** category), and click **Install selected**. It installs the
latest release's `openride-real-*.apk`; skip to the launch check at the end of this section.

**By hand,** with a downloaded or self-built APK: with the tablet connected (USB or wireless ADB per OpenPelo's instructions) and reachable as
an `adb devices` target:

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

`-r` allows reinstalling over a previous build without uninstalling first (keeps your Room
database — profiles/ride history — intact across updates, since app data isn't touched by a
reinstall over the same package, only by `adb uninstall`).

Launch it once manually to confirm it installed cleanly (app drawer icon, or):

```sh
adb shell am start -n dev.digitalducktape.openride.real/dev.digitalducktape.openride.MainActivity
```

The released bike build's package is `dev.digitalducktape.openride.real`; a self-built
mock-sensor debug APK is `dev.digitalducktape.openride` instead. The commands below use the
released package, so swap it if yours is the other one.

You should land on profile select. If it crashes or won't launch, check `adb logcat` before
going further — no point enabling the launcher alias (next section) against a broken build.

## 2. Make OpenRide the home screen (opt-in, off by default)

The app ships with an **opt-in** launcher alias (`.HomeLauncherAlias`, an
`<activity-alias>` targeting `MainActivity` with `HOME`/`DEFAULT` intent-filter categories)
that is **disabled by default** — installing the app never hijacks the tablet's home screen
on its own. You turn it on from inside the app:

1. Turn on **Settings → Advanced → Use OpenRide as home**.
2. Android asks *"Set OpenRide as your default home app?"* — pick **OpenRide** and tap
   **Set as default**. If you cancel, the switch stays off. Where the prompt isn't
   available, Android's own Home settings page opens instead.

Once enabled, OpenRide is what boots after the tablet powers on, landing on profile select —
there's no separate "boot receiver" needed for this, since being launched as HOME already
starts `MainActivity`, whose nav graph always starts at profile select (PRD P0-8).

**To revert**, tap **Turn off** on the same row. The next time you press Home, Android asks
which home app to use. OpenRide won't turn itself off if no other home app is installed,
since the tablet would then have nothing to start into.

**Why not `adb shell pm enable`?** Earlier versions of this guide used
`adb shell pm enable …/.HomeLauncherAlias`. Since Android 10 that fails on every bike with
`SecurityException: Shell cannot change component state` (#47): the shell may not switch
components of an app that isn't `testOnly`, but an app may always switch its own. If you are
on a build older than this setting, run it as the app instead (this works only while the
release APK is debuggable, as v1.0.0 is):

```sh
adb shell run-as dev.digitalducktape.openride.real cmd package enable --user 0 \
  dev.digitalducktape.openride.real/dev.digitalducktape.openride.HomeLauncherAlias
adb shell cmd package set-home-activity \
  dev.digitalducktape.openride.real/dev.digitalducktape.openride.HomeLauncherAlias
```

**Newer Peloton software draws over OpenRide.** On some bikes (seen on a `g700` /
`PLTN-RTR01` tablet, Android 13, #63) the stock Peloton app puts a full-screen overlay on top
of whatever is home a few minutes after boot — for example a "subscription cancelled" banner.
It isn't a launcher, so the setting above can't stop it. Disabling the Peloton app does:
`adb shell pm disable-user --user 0 com.peloton.activity` (undo with
`adb shell pm enable com.peloton.activity`).

## 3. Block OTA updates

**Do this before you start relying on any of the above** — a Peloton OTA update could
reinstate the stock launcher, re-enable the stock "Device Management" app, or (in the worst
case for this whole project) patch away whatever internal system service P0-2's live sensor
reading depends on. Per OpenPelo's own setup guidance:

- Disable auto-update checks/downloads for the stock Peloton app and system update
  component, following whatever specific steps OpenPelo's current documentation lists for
  the tablet's Android 11 build (this varies slightly by firmware version, so defer to
  OpenPelo's own up-to-date instructions rather than a copy pasted here that could go stale).
- Never accept an update prompt if one appears despite the above.
- Record the exact firmware/build number you've verified everything against
  (`Settings > About tablet`, or `adb shell getprop ro.build.display.id`) so you have a
  reference point if something changes unexpectedly later.
- Consider keeping the tablet off Wi-Fi (or on a network without internet access) except
  when you specifically want the YouTube RSS content (T9) to refresh, if you want to be
  extra conservative about update checks reaching the device at all. Not required — just an
  option if you'd rather not rely solely on in-OS update toggles.

## If the bike's numbers stop after a Peloton update

In November 2026 Peloton started rolling out an update to the bike's own sensor service
(`com.onepeloton.affernetservice`, seen as version 3.6.2) that refuses apps other than Peloton's.
On it, OpenRide 1.4 and older close as soon as they open. OpenRide 1.5 opens normally, and when
that service refuses it, OpenRide reads cadence, resistance and output from the bike itself.

1. Install OpenRide 1.5 or newer from a computer (section 1). An older version that closes on
   opening can't update itself.
2. Open OpenRide. On a Bike+, the tablet asks whether OpenRide may use a USB device: that is the
   bike's own controller, so tap OK. It may ask again after the tablet restarts. The original Bike
   doesn't ask.
3. Wait about ten seconds for the green Sensors dot, then pedal. There's nothing to set.

To see which service version a bike has:
`adb shell dumpsys package com.onepeloton.affernetservice | grep versionName`

If the numbers don't show, restart the tablet (hold the power button) and open OpenRide first.
Only one app at a time can read the bike, so OpenRide lets go of it when you leave the app without
a ride running, and Peloton's own app can use it again.

This reader is new. It has shown live numbers on an original Bike (`PLTN-RB1VQ`, Android 11) with the
update itself (3.6.2). That bike showed none at first, and neither did Peloton's own sensor service,
until the tablet was restarted. On a Bike+ it lost readings while Grupetto was also reading the
bike, so OpenRide now shares Grupetto's or AfferFree's connection when one of them is running. A
tester has since ridden a Bike+ with 1.6 both ways, with Grupetto and with neither app, and the numbers
stayed steady. It only reads: OpenRide has no way to move the Bike+
resistance motor. It is based on [AfferFree](https://github.com/doudar/AfferFree), an independent
open-source app that does the same job for any app. If you have AfferFree 0.3.0 or newer installed, OpenRide uses it first.

On a regular Bike, if the board stops answering while you have a ride open in Peloton's own app, OpenRide uses
that ride's numbers instead, so both keep working. This part hasn't been tried on a bike yet.

**Regular Bike with the newer tablet** (`g700`, Android 13): OpenRide uses the numbers Peloton's own
workout service publishes. We don't have that tablet, so please
[tell us](https://github.com/digitalducktape/openride/issues) how it goes. If the numbers don't show,
start a ride in Peloton's own app, then go back to OpenRide. If that doesn't help, install Grupetto
0.0.84 or newer, then install OpenRide again over itself.

**If you add AfferFree or Grupetto after OpenRide**, install OpenRide again over itself (don't
uninstall it). Android only lets OpenRide share the sensors with an app that was there when
OpenRide was installed. OpenRide shows a notice if it runs into this.

## 4. In-app settings shortcuts

Once OpenRide is the launcher, the stock Settings app icon may not be one tap away anymore.
OpenRide's Settings tab covers this (T12, PRD P1-5):

- **Android settings** — opens Android's top-level Settings screen (Wi-Fi, Bluetooth, volume, display).
- **Advanced → Use OpenRide as home** — makes OpenRide the tablet's home screen, or stops it (see section 2).

Both just fire a standard `Settings.ACTION_*` intent at whatever Settings app is installed —
no special permission or Peloton-specific hook involved.

## Riding with another app in front (#100)

A Just Ride or class ride keeps recording when you switch to another app (a video app, a
browser): OpenRide runs a foreground service for the whole ride, and the ride is saved to
History as usual. Ending it from the floating card, or back in OpenRide, both save it.

To see your live metrics over the other app, allow **Display over other apps** for OpenRide. It asks
once after you pick a rider; later, use **Settings → Advanced → Display OpenRide in other apps**. Allow it on
the Android page that opens (choose OpenRide first if you see a list of apps). If the tablet's
settings don't offer that page, the same permission can be granted over ADB (use `dev.digitalducktape.openride.real` for
the sensor build):

```bash
adb shell appops set dev.digitalducktape.openride SYSTEM_ALERT_WINDOW allow
```

The card floats only while OpenRide is in the background. Drag it anywhere; tap it to switch
between one row and the full card (averages, bests, distance, zone, the last minute of output,
pause and end); minimise it to a bubble; or hide it until you next leave OpenRide. Its size
(S/M/L), mode and position are remembered. Games hub visits don't use it.

## 5. Reverting to stock

To fully back out of everything above, roughly in reverse order:

1. Turn off **Settings → Advanced → Use OpenRide as home** (or skip straight to step 2, which removes it
   entirely anyway).
2. Uninstall OpenRide: `adb uninstall dev.digitalducktape.openride.real` — this also removes its
   local database (profiles/ride history), so back up first if you want to keep that (see
   the PRD's P1-8 local backup/restore, once that Phase 2 item exists — until then, the Room
   database itself lives under the app's data directory and could be pulled via `adb backup`/
   `run-as` if you're comfortable with that route).
3. Re-enable/reinstall whatever OpenPelo disabled or removed (stock launcher, "Device
   Management" app) per OpenPelo's own restore instructions.
4. Re-allow OTA updates if you'd disabled them, understanding that doing so re-introduces the
   risk that a firmware update could change or remove the on-device sensor service this app
   depends on.

Reverting network-level OTA blocks and any OpenPelo-side launcher/app removal is outside this
app's scope — those are OpenPelo setup steps, not something OpenRide's own APK controls.

## In-app updates (T22 / #22)

Once OpenRide is on the tablet, it updates itself from this repository's **GitHub Releases**
instead of you re-running `adb install` every time. There is nothing to configure — the app
checks the latest release on launch, and you can also check manually from **Settings → About & support →
Check for updates**. (Because the check hits GitHub's public API unauthenticated, the repository must stay
**public**.)

### Publishing a release

1. Bump `versionCode` (and `versionName`) in `app/build.gradle.kts`, write the release notes into
   `app/src/main/res/raw/release_notes.txt` (starting `OpenRide <major.minor>`), commit, and tag.
   **Settings → About & support** shows that file as the installed version's notes, offline;
   `AboutLabelsTest` fails if it names another version.
   List every change under the version in [CHANGELOG.md](../CHANGELOG.md) too; the in-app notes and
   the release body stay short.
2. Build the bike APK: `./gradlew :app:assembleDebugReal`.
3. Create a GitHub release for the tag and attach the APK **named exactly**
   `openride-real-<versionCode>.apk` — e.g. `openride-real-2.apk`. Put the changelog in the
   release body; it's shown to the rider before they update.

That filename is the whole contract: the trailing integer is the version the app compares
against, so there's no separate manifest to maintain.

### What the rider sees

On the next launch, if the latest release's `versionCode` is higher than what's installed, Home
shows a dismissible **"OpenRide `<version>` is available"** banner. Tapping **Update** (or going
to **Settings → About & support → Check for updates**) reveals a **Download** button, and once that
finishes an **Install** button that hands the APK to Android's own package installer.

Notes:

- The `<versionCode>` in the asset filename is the only thing compared — the release tag/name is
  display-only and never used for ordering.
- The asset's download URL **must** be `https://` (GitHub's are); a non-https URL is rejected
  rather than downloaded, since the payload is something you're about to be asked to install.
- Nothing installs itself. Check, Download and Install are three separate taps, and the last one
  just opens the platform installer's own confirmation screen.
- The first install this way will prompt you to allow OpenRide to "install unknown apps"
  (Android's `REQUEST_INSTALL_PACKAGES` gate) — a one-time per-app system setting.
- The published APK must be signed with the **same key** as the installed build or Android will
  refuse the update; if you're sideloading debug builds, keep using the same debug keystore.
- The dev (mock-sensor) build looks for an `openride-mock-<versionCode>.apk` asset, which normal
  releases don't carry, so it simply never finds an update — the updater targets the bike build.

## Bluetooth headphones (T19 / P1-9)

Class content plays through the YouTube app (OpenRide launches it via an intent) and OpenRide
never overrides audio routing, so Bluetooth-headphone audio "just works" through Android's own
routing: pair the headphones once in **Android Settings → Connected devices → Bluetooth** (you
can reach Android settings from OpenRide's Settings tab), and audio follows them automatically
whenever they're connected, falling back to the bike's speakers when they're not. There is no
OpenRide-side setting for this by design — the OS owns it.
