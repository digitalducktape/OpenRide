# Games in the OpenRide 2.0 look: design

Status: specification only, written 2027-01-02. **Not part of 2.0.** The maintainer: "Keep Games out of scope, but spec them." Nothing here is built until the maintainer schedules it. Approving the 2.0 design does not approve this one.

Tags: **[Maintainer]** is the maintainer's decision. **[Call]** is the writer's, and the maintainer can change it.

Pictures: [`L08-games`](screens/L08-games.jpg) (hub), [`L09-kart-setup`](screens/L09-kart-setup.jpg) (setting up), [`L10-kart-play`](screens/L10-kart-play.jpg) (playing), [`L11-dodge-sensors`](screens/L11-dodge-sensors.jpg) (sensors lost), [`L12-kart-result`](screens/L12-kart-result.jpg) (result). They show the direction. **Section 3 lists where they break the games' own rules; the rules win.**

## 1. What and why

After 2.0, tapping "Enter games" goes from glass and photos to deep indigo with cartoon lettering. This brings the hub, setup, results and the numbers shown in play into the app's look, so it feels like one product.

It worked if a rider can't tell where the app ends and the games begin until a game starts, and each game still feels like itself.

**Keeps:** every game's world, characters, art, sounds, music, rules, scoring and difficulty. Lilita One for game titles, countdowns and results. One visit is one ride. The builder's rules. The bridge's existing messages.

**Not goals:** new games, retuning, better 3D, new music (issue #157), the open game work in #49 and #99.

**Failed if:** frame rate drops in any game; a game loses its character; a control becomes smaller or sits closer to End than today.

## 2. What changes

### Hub
- The same photo and photo colors the app is using, handed over by the app.
- All 12 games on one screen, six across and two down, with no paging. More than 12 makes the panel scroll.
- Each game: picture, name, best and stars, or "Not played yet". A camera game is dimmed when the camera can't be used and says why when tapped.
- Circuits along the bottom: 20, 30 and 45 minutes, My circuits, Build your own. Each shows its lineup as blocks.
- Heading: what the ride is doing, live rpm and watts, camera state, music, settings, Leave games.
- The FTP reminder becomes a card like the app's warnings, in the row above the games, and the games panel gets shorter to fit it.

### Setting up
Options on the left; length, difficulty, best and Start on the right. Start and Leave games are never on the same screen, as today. Circuit page, builder, My circuits and hub settings use the same panels and keep their layouts.

### Playing
- The picture moves, so there is no glass. Panels are solid dark (`#141A17` at 94%) with a hairline edge.
- Same places as the ride screens: time top left, Pause and End top right.
- The ride numbers keep today's place, top left under the time, in every game except Kart Race, which keeps its strip at the bottom. Moving them to the bottom everywhere was considered, but several games put controls or the action there (Cadence Karaoke's rpm buttons, Dodge Ball's shield). **[Call]**
- Each game's own status stays at top center, in its accent color.
- Green, amber, red and gold keep their meanings. The effort multiplier is the amber chip.

### Before, between and after
Get-ready card, camera setup, pause, music panel and the results use glass over a still of the game or the app's photo, since nothing moves behind them. Results show place or score, stars, a new best, and how long the whole ride has been, with "Back to games".

### Sensors lost in a game
An amber bar at top center: "Lost the bike's sensors. Scoring is paused. Your ride so far is safe." Numbers show "--". Scoring stops, as today.

## 3. Where the mockups break the games' rules

The games draw on a canvas 1080 high, so 1 dp in the mockups is about 1.6 of the games' pixels.

| Rule today | Mockup | Do this |
|---|---|---|
| No text under 34 px | 18 sp is about 29 px | Smallest text 22 sp (35 px) |
| Hub touch targets at least 120 px, 24 apart; cards at least 180 | Heading buttons are 56 dp (90 px) | 76 dp buttons. The heading needs fewer items or shorter words |
| In-play buttons at least 110 px high | Pause and End are 64 dp (103 px) | 70 dp |
| Status widget at most 850 x 120 px at top center | The time panel takes some of that room | Re-measure with `hud_layout_test` before drawing |
| The road and the center third stay clear | Dodge Ball's numbers sit on the shield | Numbers stay top left |
| One font, so text draws in one batch | Adds Roboto beside Lilita One | Allowed only inside solid or glass panels. Count draw calls before and after |

The mockups also leave out Kart Race's Recalibrate button, its race number and its drift meter. All three stay.

## 4. How it could be built

The maintainer hasn't chosen yet. Recommended: option 1.

1. **Restyle the games' shared kit (recommended).** The hub and every game already draw through `GameTheme`, `HudTheme`, `HubTheme` and `Hud`. Give those the new panels, type and colors, rebuild the hub home and setup layouts, then fix each game's own status widget. One place to change, no change to who owns what. The risk is that the 12 status widgets were sized for Lilita One and each needs looking at.
2. **Rebuild the hub in the app.** The hub would match exactly and share the app's code. But every return from a game would mean switching between the app and the games engine, which today stays inside the engine, and about 4,500 lines of working hub, with its music and camera setup, would be thrown away.
3. **Match colors only.** Cheap, but the lettering and shapes are what make it feel like a different app.

### Glass inside the games engine
Each panel is drawn once by a small shader into its own picture, using blurred copies of the photo, and then shown as a plain image. The kit's `BakedView` and `BakeQueue` already draw things once and keep the result.

Rejected: working it out in GDScript (over a million pixels a screen, far too slow on the bike), and blurring the live screen every frame (too heavy for this tablet, and pointless over a still photo).

### What the app hands over
`hub_state` gains one optional part, `look`: the path of the photo, the path of its blurred copy, and the photo's colors. It follows `rider.avatar_png`, which already passes a file path. An older app leaves it out and the games keep today's look. The bridge version doesn't change, because unknown and missing parts are already allowed.

## 5. Limits
- In play, no more draw calls than today in any game, and never over 120.
- The hub stays within 30 draw calls at rest, and setup pages within today's counts.
- Frame rate on the test bike in each game no worse than the release before it.
- Coming back from a game to the hub takes no longer than today.

## 6. Order, when scheduled
1. Look handed over, kit restyled, glass shader. Hub home only. Measure on the bike.
2. Setup, circuits, builder, hub settings, camera setup.
3. Get-ready, pause, music, results.
4. In play: the shared numbers and clock, then each game in turn. Kart Race last, because it has its own theme.
5. `docs/GAMES.md` and `games/framework/ui/UI_STYLE.md` rewritten to match, hub pictures checked, README pictures retaken.

Each step is a pull request and a bike check. The existing layout, touch and theme tests are the safety net: change their expected sizes only where section 3 says to. New tests cover the hub with 12 and with 20 games, long names, and a missing `look`.

Anyone implementing this must follow `CLAUDE.md`: load the matching `godot-prompter` skill first, and report the pattern picked and the one rejected before building.

## 7. To settle when it's scheduled
1. Option 1, 2 or 3 above.
2. Whether games adopt American spelling. They use British today ("pedalling") and the app is American.
3. Whether the lettering in play also changes, or only the panels around it.
