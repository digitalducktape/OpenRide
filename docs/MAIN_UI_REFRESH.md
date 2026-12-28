# Main UI refresh

The plan for rebuilding OpenRide's main Compose UI: everything except the mini-games in `games/`
(Godot), which keep their own look. Branch `main-ui-refresh`, cut from `games-hub` at 710296f.

Guidance came from the third-party Android skill
[dpconde/claude-android-skill](https://github.com/dpconde/claude-android-skill) (MIT, © 2025
David Perez), which condenses Google's architecture guide and the Now in Android sample. It was
read as reference, not followed blindly; section 2 says what was taken and what was not. No code
was copied from it.

## 0. The bike, in numbers

| Fact | Value | Where it comes from |
| --- | --- | --- |
| Panel | 1920 × 1080 px, landscape | Peloton Gen 2 tablet |
| Density | 1.5 (240 dpi) | measured from `docs/screenshots` (a 56 dp button is 84 px) |
| App window | **1920 × 1008 px = 1280 × 672 dp** | issue #57: Android 11 keeps the hidden nav bar's 72 px (48 dp) strip out of every window, and the tablet refuses every workaround |
| System bars | hidden, immersive sticky | `MainActivity.hideSystemBars()` |
| GPU / RAM | PowerVR GX6250, ~2 GB | shared with Godot, CameraX and MediaPipe when games run |
| Viewing distance | about 1 m, while pedalling | the rider |

Rules that follow from these:

1. **Design for 1280 × 672 dp.** Never assume 720 dp of height. Nothing important goes in the
   bottom 48 dp of the *panel*, and the window already excludes it, so layouts simply fill the
   window and keep a bottom margin of at least `Spacing.lg`.
2. **Touch targets.** 44 dp minimum (66 px, about 7 mm: a thumb), 48 dp for buttons, 56 dp for
   a screen's primary action. (The first pass used 64 / 80 dp; on the bike they read as
   oversized, rider review 2026-10-21.) Labels are one line and never cut: controls grow.
3. **Text at 1 m.** 18 sp minimum for anything read while riding; 16 sp minimum anywhere; tracked
   caps labels no smaller than 14 sp; live metrics 48 sp and up.
4. **Cheap pixels.** Flat tonal surfaces, no elevation shadows, no blur, no full-screen gradients
   that redraw every frame, no infinite animations outside a ride, system font only (no bundled
   font files, no `material-icons-extended`), images through Coil at their display size.

## 1. Inventory: every screen and flow today

Navigation is two `NavHost`s with string routes (`ui/navigation/Destinations.kt`). The outer one
owns full-screen flows; `Main` hosts the tabbed section with an inner `NavHost` and a Material
`NavigationBar` along the bottom (`ui/main/MainScaffold.kt`). DI is manual: `AppContainer` plus a
`viewModelFactory { }` helper. Screens take the ViewModel itself and use `collectAsState`.

| # | Screen / flow | File(s) | What it does, all of which must survive |
| --- | --- | --- | --- |
| 1 | **Rider select** (start destination) | `ui/profile/ProfileSelectScreen.kt`, `ProfileSelectViewModel` | Wordmark, a row of 180 dp avatars (photo or emoji on colour), tap to pick → Main; "Add rider" → Profile create |
| 2 | **Profile create / edit** | `ui/profile/ProfileEditorScreen.kt`, `ProfileEditorViewModel`, `AvatarOptions.kt` | Name, weight (lb), FTP; avatar colour/emoji pickers; camera photo with the CAMERA-permission dance; Save/Cancel. Create → Main; edit → back. Also the target of the games' FTP nudge (`VisitDestination.EditProfile`) |
| 3 | **Main shell** | `ui/main/MainScaffold.kt` | Five tabs: Home, Classes, Games (🎮), History, Profile; state saved per tab |
| 4 | **Home** tab | `ui/home/HomeScreen.kt`, `HomeViewModel`, `GoalDialog.kt` | Update banner (Update / Dismiss); greeting + avatar chip → Profile tab; Quick Start hero → `RideSessionManager.start` → In-ride; goal summary + goal dialog (none / minutes / kJ); Games BETA card → `launchGames` |
| 5 | **Classes** tab | `ui/classes/*` | Per-creator shelves or a filtered grid; category chips, sort and length dropdowns, "Hide completed"; loading / empty / refresh-failed states; Taken / Unavailable / duration badges; tap a class → Video ride; tap a creator → Creator page |
| 6 | **Creator page** | `ui/creator/*` | LATEST shelf plus one shelf per playlist; back |
| 7 | **Games** tab | `ui/games/GamesLauncherScreen.kt` | One "Enter Games" launcher (from games-hub); "saving your last games ride" notice. The hub itself is Godot and out of scope |
| 8 | **History** tab | `ui/history/*` | Lifetime stats band, records band, month calendar with ride dots, ride list (game badge for game rides), Export CSV of all rides, tap → Ride summary |
| 9 | **Profile** tab (settings) | `ui/profile/ProfileTabScreen.kt`, `AdvancedSettingsScreen.kt`, `SettingsShortcuts.kt` | Edit profile; HR strap; units; auto-pause; Content sources; captions; music app and controls; Android settings; About & support. **Advanced**: GPX route load/change/clear; other-apps display; Peloton import; webhook; Back up / Restore (confirm, then back to rider select); home launcher; usage metrics |
| 10 | **HR strap pairing** | `ui/profile/HrPairingScreen.kt`, `HrPairingViewModel` | BLE permission flow, scan list, pick, forget, open settings |
| 11 | **App updates** | `ui/update/*` | Check → Download → Install, each an explicit tap |
| 12 | **Content sources** | `ui/sources/*` | Look up a creator or playlist, classify Workout / Scenic, hide built-ins |
| 13 | **In-ride** (Just Ride) | `ui/ride/InRideScreen.kt`, `VideoRideHud.kt` (`RideMetricsDock`), `InRideViewModel` | Timer, goal hairline + label, zone-coloured output hero + zone chip + power-zone gauge, GPX route progress, Pause/Resume, End (confirm) → Ride summary; keep-screen-on lives in `MainActivity` |
| 14 | **The in-ride metrics dock** | `ui/ride/VideoRideHud.kt` (`RideMetricsDock`), `LiveEffortGraph.kt` | One 96 dp row shared by Just Ride and classes: cadence / output / resistance with AVG (trend arrow) and BEST, a 2.5-minute effort graph (tap a metric to plot it), heart rate when paired, speed / distance / total kJ; power and heart-rate zone gauges; sensor-failure and auto-pause notices; "--" when sensors are down, never a fake zero |
| 15 | **Video ride** | `ui/ride/VideoRideScreen.kt`, `YouTubeEmbed.kt` | YouTube embed in a WebView, top scrim with timer and controls, metrics bar overlay that can be tucked away (ToS: YouTube's controls stay reachable), video pauses with the ride, ends the ride at video end |
| 16 | **Ride summary** (post-ride and history detail) | `ui/ride/RideSummaryScreen.kt`, `MetricGraph.kt`, `RideSummaryViewModel` | Metric tabs, graph, TOTAL/AVG/MAX band, game results list, Export TCX / CSV, FTP suggestion ("Update my FTP"), Done |
| 17 | **Cross-cutting** | `MainActivity`, `OpenRideNavHost` | Kiosk mode re-hide on inset changes; games visit end on resume; `VisitNavigator` routes a finished games visit to its summary or to Edit profile |

Today's design language: near-black background, `#E8442D` red-orange accent, white text, Material
3 defaults for most controls, sizes chosen per screen (17 raw `fontSize` literals, 22 default
`OutlinedButton`s at 40 dp tall, tracked-caps labels at 11–13 sp).

## 2. What the skill recommends, and what we take

| Recommendation | Verdict | Why |
| --- | --- | --- |
| Three layers (UI → optional domain → data), unidirectional data flow, `Flow` everywhere | **Already true; keep** | Repositories expose `Flow`s; screens only render state and send events |
| Route / Screen split: a `…Route` composable owns the ViewModel, a stateless `…Screen` takes `uiState` and lambdas | **Adopt, screen by screen** | Makes every screen previewable and testable without `AppContainer` |
| One `UiState` per screen (sealed interface or data class) built with `stateIn(WhileSubscribed(5_000))` | **Adopt** | Replaces several `collectAsState(initial = …)` calls per screen with one value; `WhileSubscribed` stops upstream work when a screen is off-screen, which helps the 2 GB tablet |
| `collectAsStateWithLifecycle` | **Adopt** | `lifecycle-runtime-compose` is already a dependency; stops collection while the Godot activity is in front |
| `core:designsystem`: theme, tokens, icons object, stateless prefixed components | **Adopt as a package now** (`ui/designsystem`), module later if wanted | This is the heart of the refresh |
| Previews with shared annotations | **Adopt** | One `@BikePreview` at 1280 × 672 dp, density 1.5; `ui-tooling-preview` is already on the classpath |
| Multi-module `feature:*:api/impl` + `core:*` + `build-logic` convention plugins | **Reject for now** | One app, one maintainer, ~19 k lines; the skill itself warns against over-modularising. The app module carries the Godot export task and AIDL. A split costs build time and disk we don't have tonight. Package boundaries mirror the modules so a later split is mechanical |
| Hilt | **Reject** | `AppContainer` is small, explicit and shared with `GameHostActivity`. Hilt adds an annotation processor, generated code and APK size for no rider-visible gain |
| Dynamic colour, light/dark themes | **Reject** | Android 11 has no dynamic colour; the bike is always dark |
| Type-safe navigation (`@Serializable` routes, Navigation 2.8) | **Adopt late (phase 8)** | `navigation-compose` 2.8.2 and the serialization plugin are already here, but the string routes work and `VisitNavigator` depends on them; low value per risk until the screens settle |
| Adaptive layout: navigation rail on wide screens | **Adopted, then reversed** | A left rail saved height, but the rider chose a bottom bar like the stock bike software (2026-10-21) |
| Test doubles, no mocking library | **Already true; keep** | `FakeBikeDataSource`, in-memory Room under Robolectric |
| Roborazzi screenshot tests | **Defer** | Worth it once the design settles, if disk allows; not tonight |
| Offline-first sync with WorkManager | **Not applicable** | The only remote data is the classes feed, already cached |
| `scripts/generate_feature.py` | **Not run** | It only generates files, but they assume Hilt and the module layout we rejected |

## 3. Target design

**Name and voice.** "OpenRide" in a plain tracked wordmark, no logo marks borrowed from anyone.
No other brand's names, colours used as trade dress, icons, sounds or imagery.

**Palette ("Night Road").** Blue-black instead of pure black, and a lime "signal" accent instead
of red, so the app no longer reads as red-on-black. All pairs meet WCAG AA (≥ 4.5 : 1) for body
text, checked by a unit test.

| Token | Hex | Use |
| --- | --- | --- |
| `Background` | `#0F1216` | screen |
| `Surface` | `#181C22` | cards, the bars |
| `SurfaceRaised` | `#222831` | selected tab, chips, inputs |
| `Outline` | `#343C48` | hairlines, secondary-button border |
| `OnBackground` | `#F2F5F8` | text |
| `OnSurfaceMuted` | `#A7B0BC` | secondary text |
| `Accent` | `#C6F24E` | primary actions, selected state; dark text on it |
| `OnAccent` | `#0F1216` | text on accent |
| `Info` | `#6CC6FF` | links, informational banners |
| `Warning` | `#FFB648` | BETA badge, auto-pause, saving |
| `Danger` | `#CC3A2D` | destructive confirms only (Restore), as a fill with white text; End ride uses the accent |
| `Success` | `#4CD68E` | done, paired |

Power-zone colours stay as they are: a standard training-zone ramp, not a brand palette.

**Type.** The system sans (Roboto on the tablet). A bike scale on top of Material's: display
numerals 56–112 sp, `title` 28 sp, `body` 20 sp, `label` 18 sp, tracked-caps `eyebrow` 14 sp.

**Shape and space.** Corner radii 12 / 20 / 28 dp. Spacing on a 4 dp grid with named steps
(`xs 4`, `sm 8`, `md 16`, `lg 24`, `xl 32`, `xxl 48`). Screen gutters 32 dp.

**Shell** (revised 2026-10-21, after the rider's mockup review; the stock bike software's
layout). One 72 dp top bar on every tab: the tab's title, that tab's own actions (Random ride,
Export CSV), the sensor and heart-rate status, and the rider chip (a tap switches rider). Under
it, the app-wide notices (sensors offline, update available). Along the bottom, a 72 dp
navigation bar: five tabs, icon beside an 18 sp label, the selected one on `SurfaceRaised` with
an accent bar on top. Content gets the 528 dp between; screens fit it without scrolling and
leave room for a notice. No transitions between screens.

**Components** (`ui/designsystem/component`): `OrPrimaryButton` (56 dp), `OrAccentButton` and
`OrSecondaryButton` (48 dp), `OrDangerButton`, `OrChip` (44 dp, with a dropdown form), `OrLabel`
(the one-line label every control uses), `OrTile`, `OrEyebrow`, `OrBetaBadge`, `OrBanner`
(info / warning, one line), `OrTopBar`, `OrNavBar`, `OrSettingsRow`, `OrConfirmDialog`. Every
component is stateless.

**Colour per rider.** The accent is the active rider's avatar colour (`riderAccent`), lightened
just enough to stay at 4.5 : 1 both ways; lime (`DefaultAccent`) before a rider is picked.

**Screens.**
- *Rider select*: wordmark top-left, avatars centred in a row (they already work well), an
  `OrSecondaryButton` "Add rider". Every fresh launch starts here, even with one rider.
- *Home*: this week so far, then two columns. Left, the last class to ride again, with the result
  to beat. Right, the Just Ride tile: a full-width **Start ride** and the time goals, with a
  Games (BETA) tile under it. Along the bottom, classes by length. The tiles take the height
  left after any notice.
- *Class page*: a picked class before it starts, with its length and the rider's results on it.
  Nothing records until **Start class**.
- *Profile → Settings*: grouped `OrSettingsRow` lists in two columns on one page (Your profile, Ride
  preferences, Classes, Music), with what a rider sets once on a second page, **Advanced**.
- *History, Classes, Creator, Sources, Summary, Updates, HR*: same structure, re-skinned with the
  components and the bike type scale.
- *Ride summary*: one screen (header with Export and Done; graph left; games and FTP right).
- *In-ride and video ride*: same layout (it tested well on the bike); Pause and End ride are the
  design-system buttons, End ride in the rider's colour, with `OrConfirmDialog`. The metrics bar
  keeps its two tiers on the bike's ride sizes (`OrType.Metric*`, phase 7).

## 4. Phased migration

Every phase is a few small commits; each commit compiles, passes all unit tests, and leaves the
app usable. No Room schema, migration, BLE or sensor code changes in any phase.

| Phase | Scope | Risk | Status |
| --- | --- | --- | --- |
| 0 | This document | none | **done** |
| 1 | Design system: tokens (colour, type, spacing, sizes, shapes), contrast and touch-size tests, `OpenRideTheme` on the new palette, `OrIcons`, core components, `@BikePreview` | low: theme colours change app-wide, layouts don't | **done** |
| 2 | Shell: `TopLevelDestination` model, `OrTopBar` and `OrNavBar` (a rail first, then the bottom bar the rider chose) | low–medium | **done** |
| 3 | Home: `HomeUiState`, `HomeRoute`/`HomeScreen` split, `collectAsStateWithLifecycle`, new two-column layout on the components | low | **done** |
| 4 | Rider select and Games launcher on the components; Route/Screen split for rider select | low | **done** |
| 5 | Profile tab as grouped settings; Profile editor, HR pairing, App updates, Content sources | medium (many actions to keep) | **done** (5a Profile tab; 5b the other four, branch `ui-settings-screens`) |
| 6 | History, Classes, Creator, Ride summary; the goal dialog, `GameBadge`, `ProfileAvatar`; shared browse components in `OrBrowse.kt` | medium | **done** (branch `ui-browse-screens`) |
| 7 | In-ride, metrics bar, video ride: sizes and buttons only, tested on the bike before merge | **high** (the core screen) | **built** (issue #60, branch `in-ride-restyle`); Just Ride and a video ride run on the bike with mock sensors 2026-10-27; the rider's read at 1 m is still to do |
| 8 | Type-safe navigation routes; optionally `:core:designsystem` as a module; Roborazzi screenshots | medium | |

**Parity checklist per screen** (from section 1): every action, dialog, banner, empty / loading /
error state and navigation edge above still exists after the screen moves.

**How each phase is verified:** `./gradlew :app:compileDebugKotlin :app:testDebugUnitTest`
(baseline 789 tests); new logic gets unit tests (UiState mapping, tokens, destinations). Visual
checks are Compose previews on the dev machine and, for phases 2, 3 and 7, a ride on the bike.

## 5. Implementation notes

Decisions taken while building phases 1–5, for whoever picks up phase 6:

- **One type system.** Every screen uses `OrType`. Since phase 7, `MaterialTheme.typography`
  (`OpenRideTypography`) is built from it too, so text Material draws with its own defaults
  keeps the same floors.
- **No more facade.** The `OpenRideColors` and `MetricTextStyles` facades were deleted in phase 7;
  the power-zone ramp moved to `designsystem/OrZoneColors.kt`.
- **The accent is the rider's avatar colour** (`riderAccent`), End ride included (rider,
  2026-10-21). `Danger` is kept for destructive confirms like Restore; it is a fill with white
  text only (red text fails contrast on the dark ground), so Material's `error` colour, used
  for error *text*, stays amber.
- **Colours checked by test.** `OrColorPairs` lists every foreground/background pair;
  `OrColorsTest` fails if one drops below WCAG AA. Add new pairs there.
- **Home fills the window.** The two tiles take a minimum height worked out from the 672 dp
  window, so Start ride sits low near the rider's hand; the column still scrolls if a large font
  scale needs it.
- **Rider select waits for the database** (`null` while loading) so "Add your first rider" never
  flashes past a rider who exists.
- **Not touched:** the games host's XML window colours (`res/values/themes.xml`) and its native
  loading screen belong to the games and keep the old near-black; the Godot hub is out of scope.
  Room, BLE and sensor code are untouched.
- **Settings flows (phase 5b).** Profile editor, HR pairing, App updates and Content sources are
  full-screen outer destinations, so each draws its own `OrTopBar` (title, then Cancel/Save or
  Done as its actions) over two tiles that fit 1280 × 672 dp without scrolling; only the release
  notes and the source and strap lists scroll. Each is a `…Route` (ViewModel, launchers,
  permissions, coroutines) and a stateless `…Screen` with a `@BikePreview`; `OpenRideNavHost`
  calls the Routes. View models are untouched; the derived text and button visibility live in
  `ProfileEditorLabels`, `HrPairingLabels` (with the permission prompt per `BlePermissionState`),
  `UpdateLabels` and `ContentSourcesUiState` / `ContentSourceLabels`, all unit-tested.
- **Form controls** are in `component/OrForm.kt`: `OrTextField` (Material's outlined field on
  `SurfaceRaised`, accent focus, errors in `Warning` on a line that is always reserved),
  `OrSwitch`, `OrSwatch` (44 dp round picker, ring inside) and `OrSpinner`. The spinner only
  shows while a look-up, scan or download is in flight, so it is never an idle animation. The
  text selection highlight is the accent at 30 %: at 40 % white text on it fell to 4.4 : 1.
- **The profile editor previews the rider's colour.** It provides `riderAccent` of the colour
  being picked, so Save and the focused field change with the swatch, as the app will once that
  rider is active. Save and Cancel stay in the top bar, above the on-screen keyboard.
- **Phase 6 (History, Classes, Creator, Ride summary).** Each screen has a `…Route` that owns
  the view model and a stateless `…Screen(uiState, …)` with a `@BikePreview`. `MainScaffold`
  and `OpenRideNavHost` call the Routes.
  Pure state mapping is tested: `ClassesScreenState` (loading / shelves / grid / empty, filtered
  or not, refresh-failed banner), `PlaylistShelf` (a creator's lazy playlist shelves),
  `HistoryLabels` and `CalendarGrid`, `RideSummaryUiState`, and `GoalForm` (the goal dialog).
- **Browse components** live in `designsystem/component/OrBrowse.kt`: `OrScreenHeader` (Back +
  title, for flows outside the tabs), `OrShelfHeader`, `OrStat` / `OrStatBand`, `OrListRow`,
  `OrLoading` / `OrSpinner`, `OrEmptyState`, `OrStarRating`, `OrOverlayBadge`, `OrDropdownChip`
  (a Material `DropdownMenu` on Or tokens), `OrFormDialog`, `OrRadioRow` and `OrIconButton` (text fields and the spinner are
  `OrForm.kt`'s).
- **History fits without scrolling:** the lifetime and personal-records bands share one row
  across the top, so the calendar (32 dp days, 44 dp month buttons) fits beside the ride list,
  and the ride list is the only thing that scrolls.
- **Stars are icons.** `OrStarRating` draws `OrIcons.Games` (Material's filled star), because
  `OrIcons` has no `Star` yet; the tablet's font has no ★/☆. Unearned stars are `Outline` on
  `Surface`: decorative, since the count is also in the content description.
- **Thumbnail badges are solid `Surface` pills,** not translucent, so their text uses pairs that
  are already checked (text and success on surface) and never depends on the picture under it.
- **The graph's axis labels** are 16 sp (`OrType.Caption`), up from 11 dp.
- **Compose UI tests** need `ui-test-junit4` and `ui-test-manifest`; they were left out tonight
  to keep the build small. New logic was pulled into pure functions (`HomeUiState`,
  `ProfileTabLabels`, `TopLevelDestination`, the token and contrast checks) and tested there.

## 6. Decisions from the rider (2026-10-21)

1. **Accent:** each rider's avatar colour (lime only before a rider is chosen).
2. **Navigation:** a bottom bar, as on the stock bike software, with one shared top bar.
3. **Density:** 240 dpi (1.5x), confirmed on the tablet; the window is 1920 × 1008 px because
   the tablet reserves the bottom strip (issue #57).
4. **In-ride type sizes:** built in phase 7 (below), still to try on the bike.

## 7. Phase 7: the ride screens (issue #60)

- **Ride sizes** are `OrType.Metric*`: output hero 112 sp, the three primary readings 72 sp (up
  from 64), Just Ride's timer 56 sp, the video ride's timer 48 sp (up from 34), the second strip
  32 sp (up from 24), AVG / BEST 28 sp (up from 22). Every label and unit is an `OrEyebrow`
  (14 sp, up from 11–12). `OrTokensTest` holds the floors: live readings 48 sp, supporting ones
  28 sp.
- **The below-average arrow is muted, not red.** `Danger` is a fill only; the arrow's direction
  carries the meaning. Above average stays `Success`.
- **The zone chip names the zone in text colour beside a zone-coloured dot.** Zones 1, 2 and 7
  are under 4.5 : 1 as text on the dark ground, so zone colours are only numerals (checked as
  large text in `OrColorPairs`) or a swatch.
- **Sensor-down and auto-pause notices are `OrBanner`s** (warning tone) inset by the gutter,
  instead of full-bleed strips. Over video they stay a line of text in the top strip, so the
  video isn't pushed down.
- **The goal hairline is 4 dp in the rider's colour** on both screens (`GoalHairline`); route
  progress is `Info` blue, so the two never read as the same bar.
- **The video ride's Metrics pill is an `OrSecondaryButton`** on a raised fill, like Pause, so it
  meets the 48 dp button height. Tapping the video still tucks the overlay away, so YouTube's
  controls stay reachable.
- **From the bike test (2026-10-27, mock sensors):** the AVG and BEST flanks share a fixed
  label-row height and AVG keeps the arrow's place, so the numbers line up and don't jump as
  the trend comes and goes. Over video, both scrims now go dark within the first fifth of the
  metrics bar and hold dark down past ELAPSED: with plain fades, the muted labels vanished over
  bright sky and water.

## 8. The music mini player

The rider's music, inside OpenRide, from whatever app plays it: no Spotify, Apple or Pandora
integration (rider's call, 2026-10-26; it replaces PR #62's open-the-app button, whose idea is
kept for when nothing plays).

- **Built on Android's media sessions** (`NowPlayingMonitor`), the data the system's own media
  controls use. Reading another app's session needs Notification access; the do-nothing
  `NowPlayingListenerService` exists only so the rider can grant it.
- **Two settings, in Settings → Music** (rider's ask, 2026-10-27): *Music app*, the app the
  player opens, picked from icon tiles; and *Show music controls*, which opens OpenRide's
  Notification access switch and says what it reads before Android's own warning ("all
  notifications") does.
- **One button to set it up** (bike walkthrough as a new rider, 2026-12-23): two buttons, *Enable
  music* and *Music*, gave no hint that both were needed. *Set up music* now picks the app, says
  what to do on Android's Notification access page, then opens it. A rider who chooses *Just open*
  isn't asked again; **Settings → Music** has both choices. With no music app installed, the
  picker opens the tablet's app store (bikes have Aurora Store, not the Play Store). It also says
  to finish an app's own setup if it isn't listed: Metrolist can't be found until then.
- **Controls are media-button events**, the way a headset sends them: SiriusXM ignored another
  app's direct play/pause, and Spotify doesn't offer a plain "play".
- **Where:** a compact card in the top bar of every tab, and a larger panel in Just Ride, left
  of the output, where the screen was empty (128 dp art, 64 dp controls). Not over a class
  video: the class's own sound is the point. A scenic-ride "mute the video" option would need a
  bike test of frame rate and audio focus first.
- **Fixed sizes** (the card 440 dp, the panel 392 dp), so the controls don't move as titles
  change; a title or artist too long for its space scrolls sideways. Previous and next stay in
  place, dimmed, when an app doesn't offer them (Pandora has no previous and limits skips).
  Tapping the song opens the app.
- **With nothing playing** the button reads "Open Spotify" (the rider's music app) and opens it
  in one tap; before that it is *Set up music*, or *Choose music app* if only the app is missing. Just Ride's panel keeps its
  size then, so nothing shifts when a song starts. Every app drops its session a while after a
  pause (Spotify at once, SiriusXM in minutes), so this is the usual state before a ride.
- **No playlist picking in OpenRide.** On the bike (2026-10-27) only SiriusXM let OpenRide browse
  its library; Spotify, Apple Music, Pandora and Plexamp refuse anyone but Android Auto and the
  like. The
  rider changes playlist in the app, one tap away.
- **Tested on the bike** with Apple Music, Spotify, Pandora, SiriusXM and Plexamp (art, title,
  artist, play / pause / next / previous; Plexamp also seeks and offers repeat, shuffle, speed,
  play-from-search and a "Love this track" action, but no queue or rating), and in Just Ride with mock sensors: the ride keeps recording
  while the music app is in front.
