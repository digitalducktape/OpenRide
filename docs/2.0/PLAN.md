# OpenRide 2.0 Implementation Plan

> **For agentic workers:** use superpowers:subagent-driven-development (or superpowers:executing-plans) to implement this plan task by task. Steps use checkbox (`- [ ]`) syntax. Each task is one GitHub issue and one pull request.

**Goal:** Give every screen outside the games the new glass-over-photo look, and add the new ride data, without losing a ride, a setting or a feature.

**Architecture:** A new package, `ui/look`, holds photos, colors, glass and shared controls. Each existing stateless screen keeps its name, its parameters and its view model, and gets a new body drawn with `ui/look`. The old `ui/designsystem` stays until the last screen has moved, then goes.

**Tech stack:** Kotlin 2.2, Jetpack Compose (BOM 2024.09.03, Material 3 1.3.0), Room, Robolectric with native graphics, JDK 21.

**Design:** [`DESIGN.md`](DESIGN.md). Read it with your task. Pictures are in [`screens/`](screens/). [`reference/`](reference/) holds the throwaway mockup code: take sizes, colors and glass maths from it, never its structure.

## Global constraints

- Window: 1280 x 672 dp (1920 x 1008 px). `minSdk` 29: no live blur (`RenderEffect` needs 31), no Android color engine.
- Only the packages in `gradle/libs.versions.toml` today. No new dependency, permission or network address.
- Glass only over a still photo. Never on class video, the floating card, pop-ups or games.
- White text on glass: at least 4.5:1 at the brightest spot behind it, on every photo.
- Smallest text 18 sp, except 16 sp for "Hold" and "Beta". Buttons at least 56 dp high. Main actions 64 to 72.
- One main-action button (the rider's color) per screen.
- Sentence case, American spelling, no em dashes, no all-caps labels.
- Power-zone colors stay `OrZoneColors`. On screen the seven zones are named Recovery, Endurance, Tempo, Threshold, VO2 max, Anaerobic, Sprint.
- Sensors down or strap lost: show `--`, never a zero.
- Nothing is drawn over YouTube's player, and its size doesn't change.
- Keep every stateless screen's existing parameters. Add new ones with defaults. Keep content descriptions.
- Kept from today: what each screen does. Only the items in DESIGN.md section 7 go away.
- Every new or changed usage metric goes in `docs/TELEMETRY.md` in the same change.
- Use only original or permissively licensed art. No other brand's names, colors, icons or layouts.

### Every task also does this
- Runs `./gradlew :app:testDebugUnitTest :app:lintDebug` and gets `BUILD SUCCESSFUL`.
- Changes tests that look for old words or sizes instead of deleting them, and says which in the pull request.
- Draws its screens with `-Popenride.snapshots=<dir>` in each state it lists, looks at them next to `screens/`, and attaches them to the pull request.
- Ends with a commit per step group and a pull request into `main`. Nobody merges without the maintainer's OK.

## Review focus

The five things most likely to bite a rider that the design doesn't spell out. Each has a test in the task named.

1. A ride over an hour: `1:02:40` must fit where `10:15` does, in Just Ride, paused and class video (tasks 5, 6, 10).
2. A sprint of 1,000 watts or more must fit inside the dial (task 5).
3. Android's font size turned up to 1.3 must not cut off numbers or buttons (task 4).
4. A photo that can't be read, or too little memory for glass, leaves a working screen with flat panels (task 3).
5. Very long names from outside: riders, songs, class titles and creators (tasks 4, 5, 14, 15).

## Order

The work is tracked in [#159](https://github.com/digitalducktape/OpenRide/issues/159). Task N is issue 159 + N, so task 1 is #160 and task 26 is #185.

| Stage | Tasks | Can run side by side |
|---|---|---|
| 1. Ride data | 1 | 1 beside 2 |
| 2. Look and Just Ride | 2, 3, 4, 5, 6, **7 (bike check)** | 2 then 3 then 4 then 5 then 6 |
| 3. Guided rides and class | 8, 9, 10, 11, 12, **13 (bike check)** | 8 then 9. 10, 11 and 12 beside them |
| 4. Around the ride | 14 first, then 15, 16, 17, 18, 19, **20 (bike check)** | 15 to 19 in any order |
| 5. The rest | 21, 22, 23, 24, **25 (bike check)** | 21, 22 and 23 in any order, then 24 |
| 6. Release | 26 | Maintainer only |

**Nothing in stages 3 to 5 starts until task 7 passes.** At most two tasks at once.

## Files

```
app/src/main/java/dev/digitalducktape/openride/ui/look/
  LookRoles.kt      the photo's colors
  Scene.kt          six photos and the automatic choice
  ScenerySettings.kt the rider's choice
  Backdrop.kt       a photo plus its blurred copies; makes one glass panel
  GlassCache.kt     finished panels, 24 MB
  Glass.kt          LookStage and Modifier.glass
  LookText.kt       text, sizes, zone names
  LookButtons.kt    buttons, choices, switch
  LookPanels.kt     GlassPanel, SolidPanel, LookDialog, Notice, heading row
  RideParts.kt      Dial, SideNumber, EffortBars, RaceLine, RidePanelMusic, RideStats
app/src/main/res/drawable-nodpi/scene_<name>_menu.jpg, scene_<name>_ride.jpg
app/src/test/java/dev/digitalducktape/openride/ui/look/
```

---

## Stage 1

### Task 1: Ride data

**Files:**
- Create: `core/ride/PowerZoneSummary.kt`, `app/schemas/.../17.json` (written by the build)
- Modify: `core/data/Ride.kt`, `core/data/OpenRideDatabase.kt`, `core/backup/BackupSnapshot.kt`, `core/ride/LiveAggregates.kt`, `core/ride/RideSessionManager.kt`, `AppContainer.kt`, `ui/ride/RideSummaryUiState.kt`, `ui/ride/RideSummaryViewModel.kt`, `ui/ride/VideoRideHud.kt` (labels only)
- Test: the matching files in PR #156

**Interfaces produced:**
- `Ride.ftpWatts: Int?`, `MIGRATION_16_17`, database version 17
- `PowerZoneSummary(ftpWatts: Int, secondsByZone: Map<PowerZone, Int>, totalSec: Int)`, `BestEffort(label: String, windowSec: Int, avgWatts: Int)`, `PowerZones.summarize(samples: List<RideSample>, ftpWatts: Int?): PowerZoneSummary?`, `PowerZones.bestEfforts(samples: List<RideSample>): List<BestEffort>`
- `LiveAggregates.maxResistance: Int`, `internal const val KCAL_PER_KJ = 0.96`
- `RideSummaryUiState.powerZoneSummary`, `.bestEfforts`, `.effectiveFtp: Int?`
- `VideoHudLabels.percentOfFtp(...)` and `VideoHudLabels.calories(outputKj: Double): Int`, as in the PR

Take these from [PR #156](https://github.com/digitalducktape/OpenRide/pull/156) at `35cce67b`. Take **none** of its layout, gauge, color, floating card or graph changes, and leave `RideSummaryUiState.hasSideColumn` as it is. Every commit carries the PR author's `Co-authored-by` line, copied from their commits.

- [ ] **Step 1:** Bring over the PR's tests for `PowerZoneSummary`, the 16 to 17 migration, backup round trip and old backups, the FTP snapshot, `maxResistance`, and the two label helpers. Run them. Expected: they don't compile.
- [ ] **Step 2:** Add one test the PR lacks, in `DatabaseMigrationTest`: `migration 10 to 17 keeps every ride`. Insert one profile and three rides at version 10, open at 17, and assert three rides with the same `durationSec`, `outputKj` and `startEpochMs`, and `ftpWatts == null`.
- [ ] **Step 3:** Bring over the code. Run `./gradlew :app:testDebugUnitTest --tests '*PowerZoneSummaryTest' --tests '*DatabaseMigrationTest' --tests '*BackupSnapshotTest' --tests '*RideSessionManagerTest'`. Expected: PASS.
- [ ] **Step 4:** Draw Just Ride, a class and a summary before and after. They must match exactly.

---

## Stage 2

### Task 2: Photos, colors and the automatic choice

**Files:** Create `LookRoles.kt`, `Scene.kt`, `ScenerySettings.kt`, `SceneTest.kt`, `ScenerySettingsTest.kt`, `LookRolesTest.kt`, and 12 photos moved with `git mv` from `docs/2.0/reference/photos/`. Modify `AppContainer.kt`, `THIRD_PARTY_NOTICES.md` ("Bundled images": six CC0 photos, links in `reference/photos/SOURCES.txt`).

**Interfaces produced:**
```kotlin
data class LookRoles(
    val chosen: Color, val onChosen: Color, val quiet: Color, val onQuiet: Color,
    val badge: Color, val onBadge: Color, val badgeText: Color,
    val tint: Color, val text: Color, val textSoft: Color,
)
enum class Scene(val wire: String, @DrawableRes val menu: Int, @DrawableRes val ride: Int, val roles: LookRoles) {
    Forest, Coast, City, Pines, Autumn, Winter
}
fun autoScene(now: ZonedDateTime): Scene
fun isSouthern(zone: ZoneId): Boolean
interface ScenerySettings { val choice: StateFlow<Scene?>; fun set(scene: Scene?) }   // null = automatic
fun ScenerySettings.sceneAt(now: ZonedDateTime): Scene
```
Colors: `reference/roles.txt`, in the order primary, onPrimary, secondary (`chosen`), onSecondary (`onChosen`), secondaryContainer (`quiet`), onSecondaryContainer (`onQuiet`), tertiary (`badgeText`), tertiaryContainer (`badge`), onTertiaryContainer (`onBadge`), surfaceContainer (`tint`), onSurface (`text`), onSurfaceVariant (`textSoft`). Primary isn't used: the main action stays `LocalOrAccent` with `OrColors.OnAccent`.

- [ ] **Step 1:** Write `SceneTest`. Morning is 05:00 to 10:59, afternoon 11:00 to 16:59, evening 17:00 to 20:59, night the rest. Spring is March to May in the north.
```kotlin
private fun at(iso: String, zone: String) = LocalDateTime.parse(iso).atZone(ZoneId.of(zone))
@Test fun `the table in the design`() {
    val la = "America/Los_Angeles"
    val months = mapOf("04" to listOf(Coast, Forest, Forest, City), "07" to listOf(Forest, Coast, Forest, City),
        "10" to listOf(Autumn, Autumn, Forest, City), "01" to listOf(Pines, Winter, City, City))
    months.forEach { (m, want) -> assertEquals(want, listOf("08", "13", "18", "23").map { autoScene(at("2027-$m-15T$it:00", la)) }) }
}
@Test fun `the south has the other season`() = assertEquals(Scene.Coast, autoScene(at("2027-01-15T13:00", "Australia/Sydney")))
@Test fun `edges of the day`() = assertEquals(listOf(City, Pines, Pines, Winter, Winter, City, City, City),
    listOf("04:59", "05:00", "10:59", "11:00", "16:59", "17:00", "20:59", "00:00").map { autoScene(at("2027-01-15T$it", "America/New_York")) })
```
- [ ] **Step 2:** Run it, see it fail, then implement. `isSouthern` is a fixed list: everything under `Australia/` and `Antarctica/`, `America/Argentina/`, and Auckland, Chatham, Sao_Paulo, Buenos_Aires, Santiago, Punta_Arenas, Montevideo, Asuncion, La_Paz, Lima, Johannesburg, Harare, Maputo, Windhoek, Gaborone, Lusaka, Mauritius, Antananarivo. Anything else is north.
- [ ] **Step 3:** `ScenerySettingsTest`: starts automatic; `set(Scene.Coast)` survives a new instance; `set(null)` goes back; a stored value that isn't a scene reads as automatic. Implement in-memory and SharedPreferences versions like `ClassCaptionsSettings` (file `look`, key `scene`, value `wire`), and add `scenerySettings` to `AppContainer`.
- [ ] **Step 4:** `LookRolesTest`: for every scene, `contrastRatio(onChosen, chosen) >= 4.5`, `contrastRatio(onBadge, badge) >= 4.5`, and `contrastRatio(onQuiet, quiet over tint) >= 4.5`. Commit.

### Task 3: Glass

**Files:** Create `Backdrop.kt`, `GlassCache.kt`, `Glass.kt`, `BackdropTest.kt`, `GlassCacheTest.kt`, `GlassModifierTest.kt`. Modify the two places that open the games activity (`launchGames`) to call `GlassCache.clear()`.

**Interfaces consumed:** `Scene`, `LookRoles`.

**Interfaces produced:**
```kotlin
enum class GlassStyle(val amount: Float, val target: Float) { Panel(.30f, .235f), Gauge(.10f, .17f), Dial(.10f, .16f) }
class Backdrop { companion object { fun from(photo: Bitmap): Backdrop }
    fun pane(left: Int, top: Int, width: Int, height: Int, corners: FloatArray, tint: Int, style: GlassStyle): Bitmap }
object GlassCache { const val MAX_BYTES = 24 * 1024 * 1024; fun clear() }
class Look(val scene: Scene, val roles: LookRoles, val backdrop: Backdrop?)
val LocalLook: ProvidableCompositionLocal<Look>
@Composable fun LookStage(scene: Scene, ride: Boolean, modifier: Modifier = Modifier, dim: Float = 0f, content: @Composable BoxScope.() -> Unit)
fun Modifier.glass(start: Dp = 28.dp, end: Dp = start, style: GlassStyle = GlassStyle.Panel, over: (() -> Color)? = null): Modifier
```
`corners` is in pixels: top left, top right, bottom right, bottom left. `over` is read while drawing, so a color change redraws and never makes new glass.

Port the maths from `reference/Glass.kt`, constants unchanged. Changes from the reference: panels go in `GlassCache`, keyed by scene, ride or menu, position, size, corners, tint and style; the photo is cropped to the window's real size first, so nothing assumes 1920 x 1008; the same panel asked for twice is made once.

- [ ] **Step 1:** `BackdropTest`, on each of the 12 real photos: make a 1232 x 128 dp panel at the top, middle and bottom, and a 392 dp dial in the middle. Assert white text on the brightest pixel more than 14 px inside the edge is at least 4.5:1. Also: a pure white photo and a pure black photo both pass; pixels outside the rounded corners are transparent apart from the shadow.
- [ ] **Step 2:** `GlassCacheTest`: over 24 MB drops the least recently used; `clear()` empties it; the same key twice makes one picture.
- [ ] **Step 3:** `GlassModifierTest`, with a test dispatcher: the flat tint (`tint` at .72) shows before glass is ready; when `pane` throws `OutOfMemoryError` the tint stays and the content still shows and takes a tap; when the photo can't be read, `LookStage` shows `tint` and its content; changing `over`'s color makes no new glass.
- [ ] **Step 4:** Implement. Work on `Dispatchers.Default`. Draw one picture of `LookStage` per scene with three panels. Commit.

### Task 4: Shared controls

**Files:** Create `LookText.kt`, `LookButtons.kt`, `LookPanels.kt`, `LookControlsTest.kt`, `LookSnapshots.kt`.

**Interfaces produced:**
```kotlin
@Composable fun LookText(text: String, size: Int, modifier: Modifier = Modifier, weight: FontWeight = FontWeight.Normal, color: Color = LocalLook.current.roles.text, lines: Int = 1)
@Composable fun LookNumber(text: String, size: Int, modifier: Modifier = Modifier, color: Color = LocalLook.current.roles.text)
@Composable fun ValueUnit(value: String, unit: String, size: Int = 32, modifier: Modifier = Modifier, color: Color = LocalLook.current.roles.text)
val PowerZone.shortLabel: String          // Recovery, Endurance, Tempo, Threshold, VO2 max, Anaerobic, Sprint
fun zoneBright(zone: PowerZone): Color    // B4C2D2 7FB2FF 7DEBE0 6BE398 FFCB57 FFA25C FF7C66
@Composable fun MainButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true)
@Composable fun QuietButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true)
@Composable fun ChosenButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true)
@Composable fun RoundButton(icon: ImageVector, description: String, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 56.dp, chosen: Boolean = false)
@Composable fun <T> ChoiceTrack(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier, fill: Boolean = false)
@Composable fun <T> ChoicePills(options: List<Pair<T, String>>, onPick: (T) -> Unit, modifier: Modifier = Modifier)
@Composable fun LookSwitch(checked: Boolean, onChange: (Boolean) -> Unit, description: String)
@Composable fun GlassPanel(modifier: Modifier = Modifier, start: Dp = 28.dp, end: Dp = start, padding: PaddingValues = PaddingValues(16.dp), content: @Composable BoxScope.() -> Unit)
@Composable fun SolidPanel(modifier: Modifier = Modifier, padding: PaddingValues = PaddingValues(24.dp), content: @Composable ColumnScope.() -> Unit)   // 141A17 at 94%, 28 dp
@Composable fun LookHeading(title: String, modifier: Modifier = Modifier, subtitle: String? = null, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {})   // 64 dp, 24 dp sides, 16 dp top
enum class NoticeTone { Warning, Info }
@Composable fun Notice(tone: NoticeTone, title: String, lines: List<String>, modifier: Modifier = Modifier, working: String? = null, actions: (@Composable RowScope.() -> Unit)? = null)
@Composable fun LookDialog(title: String, onDismiss: () -> Unit, actions: @Composable RowScope.() -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit)
```
`ChoiceTrack`: one `quiet` track, 56 dp high, 4 dp inside, the chosen one a whole `chosen` pill. `LookNumber` ignores Android's font size. `LookText` follows it up to 1.15 and no further.

- [ ] **Step 1:** `LookControlsTest`: each button at least 56 dp high and clickable with its description; `ChoiceTrack` calls back with the value tapped and marks only the chosen one selected; at font size 1.3 `Start 30 min ride` in a 300 dp `MainButton` and `242` at size 146 in 340 dp aren't cut off (`hasVisualOverflow == false`); a 60-character name in 200 dp ends in an ellipsis on one line.
- [ ] **Step 2:** Implement, draw `LookSnapshots` (every control on all six scenes), compare with the pictures. Commit.

### Task 5: Just Ride

**Files:** Create `RideParts.kt`, `RidePartsTest.kt`. Modify `ui/ride/InRideScreen.kt` (the plain riding state only), `ui/music/MiniPlayer.kt` (`NowPlayingPanel`), `InRideScreenTest.kt`, `InRideSnapshots.kt`, `NowPlayingPanelTest.kt`.

**Picture:** `H-ride-city`, `H-ride-forest`. **Keep:** `InRideContent`'s parameters, hold to pause, `RaceSettings` hide and show, graph metric selection.

**Interfaces produced:**
```kotlin
@Composable fun Dial(watts: Int?, ftp: Int?, avg: Int, best: Int, modifier: Modifier = Modifier)   // 392 dp
@Composable fun SideNumber(value: Int?, label: String, modifier: Modifier = Modifier, zone: PowerZone? = null, footer: @Composable ColumnScope.() -> Unit)
@Composable fun RaceLine(race: RaceStandings, lengthLabel: String, onHide: () -> Unit, modifier: Modifier = Modifier)
@Composable fun EffortBars(samples: List<RideSample>, metric: EffortGraphMetric, ftp: Int?, modifier: Modifier = Modifier)
@Composable fun RideStats(uiState: InRideUiState, modifier: Modifier = Modifier)
@Composable fun RideScreenFrame(scene: Scene, zone: PowerZone?, topLeft: ..., topCenter: ..., topRight: ..., left: ..., center: ..., right: ..., bottom: ...)   // the fixed places; slots are @Composable () -> Unit
fun numberSize(text: String, base: Int): Int   // base up to 3 characters, 112 for 4 at base 146
```
Sizes (dp): top row 72 high at y 16. Side panels 288 x 232 at x 80, y 184, and mirrored. Dial at y 104. Bottom row 128 high, 24 from the edges, 8 apart, weights 1.05, .95, 1.5. The zone's glow and the dial's tint use `over`, never new glass. The scene is chosen once when the ride screen first shows and kept in `rememberSaveable`.

- [ ] **Step 1:** Write the tests. In `RidePartsTest`:
```kotlin
@Test fun `dial says the zone in words`()            // watts 179, ftp 215 -> "179", "watts, 83% of FTP", "Zone 3 Tempo"
@Test fun `no ftp asks for one`()                    // ftp null -> "watts" and "Set your FTP to see zones", no "Zone"
@Test fun `sensors down shows dashes`()              // watts null -> "--", never "0"
@Test fun `a thousand watts fits`()                  // "1040": hasVisualOverflow == false
@Test fun `race line names both records`()           // "Just Ride PR  +2 kJ" and "30 min PR  4 kJ to catch"
@Test fun `tapping the bars goes round the metrics`()// Output, Cadence, Resistance, Heart rate, Output
```
In `InRideScreenTest`: `1:02:40` with `12:20 left` isn't cut off; no record leaves no race panel; no strap leaves no "bpm"; strap lost shows `--` and `Reconnecting`; a route shows its name, grade and distance to go in the bars' place, and a tap swaps them; a 60-character song title doesn't push the buttons; the scene doesn't change when the clock passes 17:00.
- [ ] **Step 2:** Run, see them fail, build `RideParts` and the new riding state. Today's race panel, music panel and dock leave this screen. Intervals, FTP and the other states keep their old look until their own tasks.
- [ ] **Step 3:** Draw: each zone, no FTP, no strap, no music, no race, route, km, over an hour. Commit.

### Task 6: Paused, auto-paused, lost sensors, goal reached

**Files:** Modify `ui/ride/InRideScreen.kt` (`PausedStage`, `SensorConnectionLostStage`), `ui/ride/ClassCompletePanel.kt` (`GoalCompletePanel`), their tests and snapshots. Create `RideCard` in `RideParts.kt`.

**Pictures:** `J4-paused`, `J5-auto-paused`, `K04-sensors-lost`.

**Interface produced:** `@Composable fun RideCard(title: String, time: String, lines: List<String>, modifier: Modifier = Modifier, tone: NoticeTone = NoticeTone.Warning, actions: @Composable RowScope.() -> Unit)`: 620 x 392 dp at y 104, corners 40.

- [ ] **Step 1:** Tests with the exact words. Paused: `Paused`, `19:45 left. Your time and numbers are safe.`, `Resume`, and while pedaling `You're pedaling, but this isn't being recorded`. Auto-paused: `Auto-paused`, `Pedal to resume`, `Stay paused`, `Resume`. Sensors: `Lost the bike's sensors`, `Your ride so far is safe.`, `Reconnecting`, `It carries on by itself once they're back.` Goal reached: today's title and sentences, `Keep riding`, `Finish and save`. End stays top right in all of them. `1:02:40` fits. Keep riding never replays the fireworks.
- [ ] **Step 2:** Build, draw each state with and without a record, commit.

### Task 7: Bike check for stage 2 (needs the bike)

**Files:** Modify `app/build.gradle.kts`. Create `docs/2.0/bike-check.sh`, `docs/2.0/BIKE-CHECKS.md`.

- [ ] **Step 1:** Add `-Popenride.idSuffix=<suffix>`: appended to the application id, and to the app's name as ` (<suffix>)`. It can't be combined with `-Popenride.release=true` (fail the build with that sentence). Default: no change.
- [ ] **Step 2:** `bike-check.sh <serial> <package> <seconds>` resets and reads `dumpsys gfxinfo`, reads `dumpsys meminfo`, and prints late frames %, 95th percentile and total memory. Read-only apart from the reset.
- [ ] **Step 3, with the maintainer:** install beside the real app with a **copy** of the rides. Never open the copy and the real app together. Measure `1.7.0-rc3` and this build the same day, with real sensors and a music app playing.
- [ ] **Step 4, the maintainer:** ride 30 minutes. Record every row of DESIGN.md section 8 in `BIKE-CHECKS.md`, pass or fail.
- [ ] **Step 5:** All pass: stage 3 opens. Any miss: follow section 8's order and measure again. Don't change a limit.

---

## Stage 3

### Task 8: Intervals

**Files:** Modify `InRideScreen.kt` (guided states), `IntervalPanel.kt`, `CountdownOverlay.kt`, `IntervalBlocks.kt`, `TargetFrame.kt`, and their tests and snapshots.

**Pictures:** `J1-intervals-hard`, `J2-intervals-countdown`. **Consumes:** `RideScreenFrame`, `Dial`, `SideNumber`.

**Interface produced:** `@Composable fun AimBar(now: Int, aim: IntRange, modifier: Modifier = Modifier)` and `fun aimWord(now: Int, aim: IntRange, gentle: Boolean): String`.

Sizes: left and right columns 396 wide at x 24 and 860; upper panels 244 high at y 104, lower 140 at y 356; blocks panel 128 high, full width. Warm-up and cooldown `7FB2FF`, hard `FFCB57`, recovery `7DEBE0`, test the rider's color. Ridden parts at 18%, coming parts 34%, the part being ridden filled from the marker on.

- [ ] **Step 1:** Tests: `aimWord(94, 90..105, false) == "On target"`, `aimWord(76, 80..90, false) == "A little faster"`, `aimWord(110, 90..105, false) == "A little slower"`, and a gentle part never says faster. `Previous interval` and `Next interval` are at least 64 dp high, at least 200 dp from End, and work as today. In the last 3 seconds the top panel reads `3`, `Hard 2 of 4`, `Effort 8 to 9 of 10`. It reads `Go` for the first 2 seconds of a part. A quiet transition counts nothing. A route shows as one line above the numbers bottom right.
- [ ] **Step 2:** Build. Edge flashes and beeps keep their timing. Draw warm-up, hard, recovery, countdown, go, cooldown, done, no FTP, route. Commit.

### Task 9: FTP test

**Files:** Modify `FtpTestHud.kt`, `FtpFinishCelebration.kt`, `InRideScreen.kt`, `NowPlayingDocked` in `MiniPlayer.kt`, and their tests and snapshots.

**Picture:** `J3-ftp-test`. **Produces:** `@Composable fun PaceDial(now: Int, target: Int?, modifier: Modifier = Modifier)`.

- [ ] **Step 1:** Tests: now 232, target 226 reads `On pace` and `target 226`; 210 reads `Below pace`; 240 reads `Above pace` (today's 4% band, `FtpTestHudLabels.bandStatus`). No target: `Steady, 8 out of 10` and no band. Before 5 minutes the right panel reads `After 5 minutes`. Then `218`, `Estimated FTP`, `3 W up on your 215`. Left: `229`, `Test average`, `This is what gets scored`. Pause and End show `Hold`, and a tap does nothing. Today's warnings keep their words in sentence case. Music keeps its full panel.
- [ ] **Step 2:** Build. The flag, the result card and the four-step cooldown keep their timing. Draw opening, halfway, final minute, too hot, paused over 15 seconds, result, cooldown. Commit.

### Task 10: Class video

**Files:** Modify `VideoRideScreen.kt`, `VideoRideHud.kt`, `ClassRaceStrip.kt`, `ClassCompletePanel.kt`, `GutterMiniPlayer*` and `FullscreenRailMusicControls` in `MiniPlayer.kt`, and their tests and snapshots.

**Pictures:** `J6-class`, `J7-class-full`, `L07-class-sensors-offline`.

Behind everything: the ride photo shrunk to 24 x 13 and stretched back, so it is only soft color. Rails 128 dp, strip 84 high with 8 below and 12 each side. Player stays 1024 x 576 dp, or 1152 x 648 full screen. The bottom strip is the only glass.

- [ ] **Step 1:** Tests: the player's bounds are the same as before this task, in both sizes, and no other node overlaps them. A tap on the time hides it. The race shows dots and says `3 to catch` and `4 ahead`. Sensors offline replaces cadence, watts and resistance with `Bike sensors offline` and `Your ride so far is safe. Check the tablet cable.` `1:02:40` fits the left rail. Race, mute, music, full screen, pause and end all keep their descriptions.
- [ ] **Step 2:** Build. "Class complete" and cooldown take the video's place using `RideCard`. Draw each state. Commit.

### Task 11: Floating card

**Files:** Modify `FloatingMetricsCard.kt`, `FloatingMetricsPanel.kt`, and their tests and snapshots.

**Picture:** `K10-floating`. No `LookStage` here: it floats over other apps. Use `SolidPanel`'s color, the see-through setting as today, `Scene.Forest.roles` for button colors. **Produces:** `@Composable fun ZoneMeter(watts: Int?, ftp: Int?, modifier: Modifier = Modifier, height: Dp = 16.dp)`.

- [ ] **Step 1:** Tests: every mode keeps its content and actions (bubble, small, open, settings, "More stats", "End and save?", "Ride saved"). Open shows `Zone 3 Tempo` and `83% of FTP`. Pause and expand are at least 8 dp apart, Pause and End at least 16. At the smallest and largest pinch sizes nothing is cut off.
- [ ] **Step 2:** Build, draw every mode solid and see-through over a light and a dark picture, commit.

### Task 12: Pop-ups

**Files:** Modify `OrConfirmDialog.kt` (now drawn with `LookDialog`, same parameters, so its callers don't change), `LeaveRideDialog.kt`, `EndRideDialog.kt`, `GoalDialog.kt`, `IntervalDialog.kt`, the FTP test start dialog, `RideEntryNavigation.kt` (ride conflict), `MusicSetup.kt`, `MusicAppPicker`, `OverlayInfoDialog.kt`, `OverlayAsk`, the usage metrics question, and their tests.

- [ ] **Step 1:** Tests: every pop-up keeps its words and choices. The main action is bottom right and the safe choice left of it. A delete, restore or reset is never the rider's color. Back closes it as today. The keyboard doesn't cover the goal and FTP fields.
- [ ] **Step 2:** Build, draw each one, commit.

### Task 13: Bike check for stage 3 (needs the bike)

- [ ] Repeat task 7's steps 3 to 5 with one interval ride and one class. For the class, compare dropped frames with `1.7.0-rc3` on the same video and quality. Record in `BIKE-CHECKS.md`. Stage 4 opens when it passes.

---

## Stage 4

### Task 14: The frame around the tabs, and Home

**Files:** Modify `MainScaffold.kt`, `ReturnToRideStrip.kt`, `AppNotices.kt`, `StatusIndicators.kt`, `HomeScreen.kt`, `HomeUiState.kt`, `core/telemetry/TelemetryProps.kt`, `docs/TELEMETRY.md`, and their tests and snapshots. Create `ui/main/LookNavBar.kt`.

**Pictures:** `H-home-*`, `L01-home-sensors-offline`, `L02-home-update`.

**Interfaces produced:** `@Composable fun LookNavBar(items: List<OrNavBarItem>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier)`; `@Composable fun BesideTheBar(bikeOffline: Boolean, ride: ActiveSessionInfo?, state: RideSessionState, elapsedSec: Int, onBike: () -> Unit, onRide: () -> Unit)`; a `LocalBarVisible: MutableState<Boolean>` that Classes uses to hide both.

The shared top bar goes. Each tab draws its own `LookHeading`. Until tasks 15 to 21 land, the old tabs get a `LookHeading` with their title and today's actions.

- [ ] **Step 1:** Tests for the frame: `Bike offline` shows left of the bar on Classes, History and Settings when sensors are offline, never on Home. `Return to ride`, `Resume ride` and `Ride summary` follow today's `ReturnToRideStrip` rules, with the time. Tapping the rider's circle during a ride warns as today.
- [ ] **Step 2:** Tests for Home: goal `30` gives `Start 30 min ride` and no goal `Start ride`; `Other` opens the goal pop-up; the play button starts the last class and the rest of the tile opens its page; no class yet reads `Pick your first class`; a ride in progress hides the goals and uses `rideActionLabel`; sensors and update notices both fit beside Just ride without moving it; a 40-character rider name ends in an ellipsis. `Not now` sends `update_prompt` with `dismissed`.
- [ ] **Step 3:** Build, draw every state on two scenes, commit.

### Task 15: Classes

**Files:** Modify `ClassesScreen.kt`, `ClassesScreenState.kt`, `ClassesViewModel.kt`, `ClassFilters.kt`, `VideoCard.kt`, `OpenRideNavHost.kt`, `Destinations.kt`, `TelemetryEvent.kt`, `TelemetryProps.kt`, `docs/TELEMETRY.md`. Delete `ui/creator/CreatorScreen.kt` and `PlaylistShelf.kt`; move `CreatorViewModel`'s playlist loading to the Classes view model. Tests beside each.

**Pictures:** `L04-classes`, `L05-classes-scrolled`, `L06-classes-offline`.

**Interfaces produced:**
```kotlin
data class CreatorChoice(val sourceId: Long?, val name: String, val count: Int, val stale: Boolean)   // null id = All creators
fun ClassFiltering.creators(sections: List<ChannelSection>, filters: ClassFilters, taken: Set<String>): List<CreatorChoice>
ClassesViewModel.setCreator(sourceId: Long?); ClassesViewModel.setPlaylist(playlistId: String?)   // null = Latest
data class ClassBrowse(val creator: CreatorPick, val playlist: Boolean, val length: LengthPick, val type: CategoryPick) : TelemetryEvent   // class_browse
ClassSource.RANDOM("random")
```
Sizes: left panel 240 x 472 at y 96, right panel 984 x 472, four columns 227 wide, pictures 227 x 128. Hidden filters: both panels y 24, height 624, made once at that size.

- [ ] **Step 1:** Tests in `ClassFiltersTest` with 12 creators and 400 classes: counts add up to All and follow type, length and Hide done; a class with no known length never matches a length. View model: choosing a creator loads its playlists once; a playlist that fails shows `Try again` and keeps Latest; changing creator goes back to Latest; Random ride picks only startable classes the filters allow, and opens the class page.
- [ ] **Step 2:** Screen tests: no class picture is loaded for rows more than one screen away; scrolling 200 classes makes no new glass; scrolling down hides filters, bar and side chips, and scrolling up brings them back; a 120-character title takes two lines; stale creators show the mark and the strip; nothing matches and nothing loaded show DESIGN.md's words.
- [ ] **Step 3:** Build, draw top, scrolled, one creator with playlists, offline, empty, filtered. Commit.

### Task 16: Class page

**Files:** Modify `ClassPage.kt`, `ClassPageTest.kt`, `HomeSnapshots.kt`. **Picture:** `K06-class-page`.
- [ ] Tests: no rides reads `You haven't taken this class yet` and has no race line; best ride is crowned; a 120-character title takes at most three lines and Start stays on screen; a missing picture leaves a plain panel. Build, draw, commit.

### Task 17: History

**Files:** Modify `HistoryScreen.kt`, `RideCalendar.kt`, `HistoryLabels.kt`, tests. **Picture:** `J8-history`.
- [ ] Tests: five rows fit; the list scrolls inside its panel and makes no new glass; no play button when `redo == null`; six-week months fit; Reset PRs asks first; Export CSV only with rides; empty shows `Your rides will show here` and `Start a ride`; a game row shows its badge text; an interval row shows its blocks. Build, draw a full month, a six-week month, empty, km. Commit.

### Task 18: Ride summary and FTP result

**Files:** Modify `RideSummaryScreen.kt`, `MetricGraph.kt`, `RideSummaryUiState.kt`, tests and snapshots. **Pictures:** `K01-summary`, `K02-summary-intervals`, `K03-ftp-result`. **Consumes:** task 1.

**Interface produced:** `enum class SummaryPanel { FtpResult, FtpSuggestion, Games, PowerZones, HardParts, BestEfforts, HeartRate }` and `fun RideSummaryUiState.panels(): List<SummaryPanel>` in that order, only those with something to show.

- [ ] **Step 1:** `panels()` tests: a plain ride gives PowerZones, BestEfforts, HeartRate; intervals give PowerZones, HardParts, BestEfforts, HeartRate; a valid FTP test starts with FtpResult; an invalid one keeps today's reason; no FTP keeps PowerZones' place with `Set your FTP to see your zones`; a 3-second ride has no best efforts.
- [ ] **Step 2:** Screen tests: zone names and times for a made ride; more than three panels scroll on the right; delete asks first; the graph's line is colored by zone for output only; a 2-hour ride's time labels don't overlap. Record and crown as today.
- [ ] **Step 3:** Build, draw each kind, no FTP, no heart rate, a circuit. Commit.

### Task 19: Who's riding

**Files:** Modify `ProfileSelectScreen.kt`, `ProfileAvatar.kt` if needed, tests. **Picture:** `K07-whos-riding`.
- [ ] Tests: 0, 1, 3 and 8 riders; eight scroll sideways without new glass; photo, emoji and plain avatars; a long name ends in an ellipsis; the first-run metrics question still shows over it. Build, draw, commit.

### Task 20: Bike check for stage 4 (needs the bike)
- [ ] Repeat task 7's steps 3 to 5 for Home, Classes (scroll 100 classes), History and a summary, then a week of normal use. Record in `BIKE-CHECKS.md`.

---

## Stage 5

### Task 21: Settings, Advanced and Scenery

**Files:** Modify `ProfileTabScreen.kt`, `AdvancedSettingsScreen.kt`, `TelemetryEvent.kt`, `docs/TELEMETRY.md`, `SettingsFitsTest.kt`, `SettingsNavigationTest.kt`. Create `SettingsRows.kt` in `ui/look`. **Picture:** `J9-settings`.

**Interface produced:** `@Composable fun LookSettingsRow(title: String, modifier: Modifier = Modifier, value: String? = null, valueColor: Color? = null, onClick: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null)`, 76 dp high.

- [ ] Tests: every row of both pages today is still there except Reset PRs. Scenery opens a pop-up with Automatic and the six scenes as pictures, changes the photo at once, and sends `scenery_set` with `scene`. Units is one track, `Miles` and `Kilometers`. Everything on the main page fits without scrolling. Build, draw both pages and every error text, commit.

### Task 22: Edit profile and FTP page

**Files:** Modify `ProfileEditorScreen.kt`, `FtpHistoryScreen.kt`, tests. **Pictures:** `K08-edit-profile`, `K09-ftp-page`.
- [ ] Tests: the keyboard never covers the field being typed in (`ProfileEditorKeyboardTest`); errors show by their field; Save uses the color being picked; photo, remove photo and camera errors as today; FTP page with no history, one entry and 20 entries; ranges from `PowerZone.rangesFor`. Build, draw, commit.

### Task 23: The remaining pages

**Files:** Modify `UpdateScreen.kt`, `HrPairingScreen.kt`, `ContentSourcesScreen.kt`, `WebhookScreen.kt`, `AboutScreen.kt`, the "what's collected" page, `GamesLauncherScreen.kt`, tests. **Picture:** `L03-update`.
- [ ] Tests: each page keeps its words, steps and errors. Update shows available, downloading, ready to install, up to date and failed; nothing installs without a tap. Release notes scroll inside their panel. Games page has one button and today's saving notice. Build, draw every state, commit.

### Task 24: Remove the old look

**Files:** Delete what nothing uses in `ui/designsystem` (keep `OrIcons`, `OrZoneColors`, `riderAccent`, `contrastRatio`, moving them if that reads better), `docs/2.0/reference/`. Modify `docs/MAIN_UI_REFRESH.md` (say it is replaced and by what), `OrColorsTest.kt`.
- [ ] Every test and lint passes. No screen imports `OrColors.Surface`, `OrTile`, `OrTopBar` or `RideMetricsDock`. Draw every screen once more and compare with the last set: no change. Record the APK's size beside `1.7.0-rc3`'s. Commit.

### Task 25: Bike check for stage 5 (needs the bike)
- [ ] Every screen once on the bike, then all of DESIGN.md section 8 again on this build. Record in `BIKE-CHECKS.md`.

---

## Stage 6

### Task 26: Release (maintainer)
- [ ] `CHANGELOG.md`: 1.7.0's unreleased entry becomes 2.0.0, with the new look, the new data, what went away, credits and "Before you update".
- [ ] New README pictures.
- [ ] Beta: `2.0.0-beta.1`, version code 13, pre-release. Check that a 1.6 install isn't offered it.
- [ ] Update a copy of a real 1.6 install (database 10) and check every ride, record and setting.
- [ ] Final: `2.0.0`, version code 14, only with the maintainer's OK.
