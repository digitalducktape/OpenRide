# OpenRide 2.0 design

Status: approved 2027-01-02. The build plan is [`PLAN.md`](PLAN.md).
Games have their own document and are not part of this build: [`GAMES.md`](GAMES.md).

Tags used below: **[Maintainer]** is the maintainer's decision. **[Call]** is the writer's, and the maintainer can change it. Anything untagged follows from one of those or describes how the app works today.

## 1. What and why

OpenRide gets a new look on every screen except the games: glass panels over real road photos taken from above, large numbers, one clear action per screen. 2.0 also carries everything planned for 1.7 and the ride data from PR #156. **[Maintainer]**

Why: The maintainer wants OpenRide to be "modern and sleek" and "easy to use", look better than it does today, and not look like the other bike apps. 1.7 had grown enough that it makes one large release rather than two. **[Maintainer]**

Who it's for: a rider on a Peloton Bike or Bike+, pedaling, sweating, about 1 m from a fixed 1280 x 672 dp landscape window, tapping with one finger.

### It worked if
- The maintainer rides with it and prefers it to 1.6 for every kind of ride.
- Every number used while riding reads at a glance from the saddle.
- It is as smooth as today's app, including beside a class video (limits in section 8).
- No ride, record, setting or feature is lost by updating, except the items in section 7.

### Goals
1. The new look on every screen outside the games.
2. 1.7's features, unchanged in what they do.
3. New ride data: time in power zones, best efforts, percent of FTP, live calories, live best resistance.
4. Classes that stays easy to browse with about 350 classes.
5. Warnings that say what is wrong and what to do.

### Not goals
- Any change to the games or their hub (separate document). **[Maintainer]**
- New workout types, leaderboards against other riders, rider PINs, other brands' bikes.
- A light theme, or phone and tablet layouts for other devices.
- Changing how rides are recorded, or how the bike is read. PR #155 (reading the bike through Grupetto) is a separate decision.

### It failed if, even though it works
- It looks good in a screenshot but is harder to read while riding.
- It stutters, or a class video drops more frames than before.
- It looks like another company's app, or uses their names, art or layouts.
- It feels busy. Flat or distraction-free versions were offered and turned down; the answer is the same look with less on it. **[Maintainer]**

## 2. The pictures

The mockups are the design. They are in [`screens/`](screens/). When a picture and this document disagree, this document wins.

| Screen | Picture |
|---|---|
| Who's riding | [`K07-whos-riding`](screens/K07-whos-riding.jpg) |
| Home | [`H-home-forest`](screens/H-home-forest.jpg) and the five other `H-home-` pictures |
| Home with warnings | [`L01-home-sensors-offline`](screens/L01-home-sensors-offline.jpg), [`L02-home-update`](screens/L02-home-update.jpg) |
| Classes | [`L04-classes`](screens/L04-classes.jpg), [`L05-classes-scrolled`](screens/L05-classes-scrolled.jpg), [`L06-classes-offline`](screens/L06-classes-offline.jpg) |
| Class page | [`K06-class-page`](screens/K06-class-page.jpg) |
| History | [`J8-history`](screens/J8-history.jpg) |
| Settings | [`J9-settings`](screens/J9-settings.jpg) |
| Edit profile, FTP and zones | [`K08-edit-profile`](screens/K08-edit-profile.jpg), [`K09-ftp-page`](screens/K09-ftp-page.jpg) |
| App updates | [`L03-update`](screens/L03-update.jpg) |
| Just Ride | [`H-ride-city`](screens/H-ride-city.jpg), [`H-ride-forest`](screens/H-ride-forest.jpg) |
| Intervals | [`J1-intervals-hard`](screens/J1-intervals-hard.jpg), [`J2-intervals-countdown`](screens/J2-intervals-countdown.jpg) |
| FTP test | [`J3-ftp-test`](screens/J3-ftp-test.jpg) |
| Paused, auto-paused, lost sensors | [`J4-paused`](screens/J4-paused.jpg), [`J5-auto-paused`](screens/J5-auto-paused.jpg), [`K04-sensors-lost`](screens/K04-sensors-lost.jpg) |
| Class video | [`J6-class`](screens/J6-class.jpg), [`J7-class-full`](screens/J7-class-full.jpg), [`L07-class-sensors-offline`](screens/L07-class-sensors-offline.jpg) |
| Summaries, FTP result | [`K01-summary`](screens/K01-summary.jpg), [`K02-summary-intervals`](screens/K02-summary-intervals.jpg), [`K03-ftp-result`](screens/K03-ftp-result.jpg) |
| Floating card | [`K10-floating`](screens/K10-floating.jpg) |

The code in [`reference/`](reference/) is throwaway. Read it for exact sizes, colors and the glass maths, then write the real thing properly.

## 3. The look

### Glass
- Glass sits only on a still photo. It is worked out once per panel, off the main thread, kept as a picture, and drawn like any image. There is no live blur: the bike's tablet runs Android 11 and live blur needs 12.
- Only what is inside a panel scrolls. Panels never move or change size while scrolling, so glass is never worked out during a scroll. Classes' taller panel (filters hidden) is worked out once in its tall size and shown cropped.
- A panel first shows as a flat tint, then the glass replaces it. No spinner.
- A change of zone color is a thin color laid over finished glass. It never causes new glass.
- No glass over anything that moves or that we can't see: class video, the floating card, pop-ups. Those use a solid dark panel in the same shape. Pop-ups also dim the screen behind them.
- If glass can't be made (out of memory, an error), the flat tint stays and the screen works as normal.
- Finished glass is kept so returning to a tab is instant, up to 24 MB, oldest out first. It is all released when Games opens, because the games need the memory. **[Call]**

The recipe (edge bend, highlight limit, tint, rim) is in [`reference/Glass.kt`](reference/Glass.kt). The maintainer approved its brightness on the bike: "It reads well". Keep those values. **[Maintainer]**

### Color
- **The rider's color** is the main action on each screen (Start, Resume, Save, Done) and marks that belong to them: ridden days, their place in a race. It still comes from `riderAccent`.
- **The photo's colors** cover everything else. Each photo ships with a ready-made set (chosen item, other buttons, Games badge, panel tint, text), because Android 11 can't work them out. The six sets are in [`reference/roles.txt`](reference/roles.txt). A small developer tool regenerates them when a photo changes.
- **Zone colors** stay as they are today. PR #156's purple and yellow set is not used.
- **Green** means good, **amber** means attention, and each always comes with a word.
- One main-action button per screen.

### Text and touch
- The system font. Ride numbers 146 and 115 sp, screen titles 32, panel titles 22 to 24, everything else at least 18. 16 is allowed only for "Hold" and "Beta".
- Sentence case. No all-caps labels. No em dashes. American spelling.
- White text on glass at least 4.5:1 at the brightest spot behind it, on every photo.
- Buttons at least 56 dp high, main actions 64 to 72. Icon buttons inside the class video rails may be 52 wide.
- Choices sit in one track and the chosen one is a whole pill. Never one round button beside cut-off ones. **[Maintainer]**

### Photos
- Six scenes ship: forest, coast, city, pines, autumn, winter. All are CC0 and recorded in [`SOURCES.txt`](reference/photos/SOURCES.txt). Each is saved twice at 1920 x 1008, one for menus and one darker for riding. Together they add about 9 MB.
- **Automatic** picks by season and time of day, using only the tablet's clock and time zone. The time zone tells us north or south of the equator, for the season. OpenRide asks for no location permission and looks nothing up. **[Call]**

| Season | Morning 5 to 11 | Afternoon 11 to 17 | Evening 17 to 21 | Night 21 to 5 |
|---|---|---|---|---|
| Spring | coast | forest | forest | city |
| Summer | forest | coast | forest | city |
| Autumn | autumn | autumn | forest | city |
| Winter | pines | winter | city | city |

- **Scenery** in Settings offers Automatic or one fixed scene, for a rider who lives by the sea and wants the sea. It applies to the whole app, like Units. **[Call]**
- The photo is chosen when a menu screen opens and when a ride starts. It never changes during a ride.
- The winter photo is the weakest of the six. It can be swapped later without touching code, but finding another needs the maintainer's OK to download it.

## 4. Screens

Every screen keeps what it does today unless section 7 says otherwise. `docs/MAIN_UI_REFRESH.md` section 1 lists what must survive for the older screens; 1.7's additions are in `CHANGELOG.md`.

### Shared
- The bottom bar has Home, Classes, Games, History, Settings. **[Maintainer]** There is no shared top bar any more. Each screen has its own heading row at the same height.
- The music control and the "Bike / heart rate" chip are on Home only. With nothing playing, the music control is today's one button (set up music, or open the rider's app). Music is also on every ride screen. **[Call]**
- On Classes, History and Settings, the space either side of the bottom bar (about 250 dp each) holds what the rider shouldn't miss: **"Bike offline"** on the left when the sensors are silent, and the ongoing ride on the right: **"Return to ride"**, **"Resume ride"** or **"Ride summary"** with its time, using today's rules. Neither takes room from the screen. They hide and return with the bar while scrolling Classes. A tap on "Bike offline" shows Home's sensor card as a pop-up. **[Call]**
- The rider's circle is on Home, History and Settings. A tap switches rider, with today's warning if a ride is going.

### Who's riding
Always shown first when OpenRide opens from its own icon. **[Maintainer]** One to three riders sit in a centered row. With four or more, the row scrolls sideways. With none, one panel says "Welcome to OpenRide" with "Add your first rider".

### Home
- **Just ride:** None, 20, 30, 45, 60, Other. "Other" opens the goal pop-up (minutes or kJ). Start reads "Start 30 min ride", or "Start ride" with no goal. The line under the title names the PR to race, or says "Set a time, or just go".
- **Ride again:** the last class. The play button starts it. A tap anywhere else opens its class page. Before the first class it reads "Pick your first class" and opens Classes.
- **Intervals:** both the button and the tile open the interval pop-up. The tile shows the rider's last workout as square blocks.
- **Find a class:** 20, 30, 45, 60+ open Classes with that length set.
- **Games:** its own tile, marked Beta. **[Maintainer]**
- **A ride in progress:** the big panel's title becomes "Ride in progress" with its time, and the main button becomes "Resume ride", "Return to ride" or "Resume class", using today's rules. Goal choices are hidden. "Start new ride" stays as the second button.
- **Warnings** sit to the right of Just ride, over the photo: sensors first, update second. Both fit at once. They never cover or move anything else.

### Classes
Two fixed panels. **[Maintainer: must hold hundreds of classes]**
- **Left:** All creators, then each creator with a count. It scrolls.
- **Right:** four across, newest first. Each class has its picture, length, a tick and date if done, two lines of title, and its creator. It scrolls.
- Choosing a creator shows their playlists as choices at the top of the right panel: Latest, then each playlist. This replaces the separate creator page. **[Call]**
- Filters: All, Workout, Scenic; Any, 15, 20, 30, 45, 60+; Newest, Oldest, Random order; Hide done. They apply to whatever creator is chosen. Counts follow the filters.
- **Random ride** picks from what the filters allow and opens that class's page, as today. It is greyed out when nothing matches.
- Scrolling down hides the filters and the bottom bar, and scrolling up brings them back. Pulling down at the top refreshes.
- Nothing matches: "No classes match these filters" and "Clear filters". Nothing loaded: "No classes right now. Check the bike's Wi-Fi." and "Try again".
- Pictures load at the size shown, and only for classes on screen or about to be.

### Class page
Picture, title, creator and length, the rider's past rides with the best crowned, and Start class. The race line appears only when there is a best to race.

### History
- The heading line has lifetime rides, time, distance and kJ.
- Five rides show at once and the list scrolls. A tap opens the summary. The play button rides it again and is absent when it can't be.
- Personal records, with Reset PRs (asks first). The month calendar follows today's rules.
- No rides yet: one panel, "Your rides will show here", with "Start a ride".

### Settings
- As pictured, with **Scenery** added under Auto-pause. The two left panels become equal height, three rows each.
- Advanced keeps all its rows and groups: route, floating card, Peloton import, webhook, backup and restore, use as home, usage metrics. Same row style, two columns.

### Ride screens
Positions don't move between kinds of ride: time top left, Pause and End top right, watts in the middle, cadence left, resistance right, music bottom left.

- **Just Ride:** the race is one line with a small dot for each record and a larger one for the rider. **[Maintainer]** No record to race: that panel is absent and the space stays empty.
- **The effort bars** show watts. A tap switches to cadence, resistance, then heart rate, as today.
- **Intervals:** time left in this part, what comes next, effort, cadence target, the whole workout as square blocks **[Maintainer]**, and "Previous interval" and "Next interval" in words. In the last 3 seconds the top panel turns solid in the next part's color and counts 3, 2, 1, then shows "Go" for 2 seconds.
- **FTP test, scored 20 minutes:** the dial shows pace against the target, with the test average on the left and the estimated FTP on the right. Before minute 5 the right side says "After 5 minutes". Without a target the dial has no band and reads "Steady, 8 out of 10". Pause and End need a 1.2 second hold.
- **FTP warm-up, openers and cooldown** use the intervals screen.
- **Edge flashes, beeps, fireworks, the crown and the checkered flag** stay as they are, drawn above the panels.
- **Class video:** nothing is ever drawn over YouTube's player, and it keeps its size. **The rails and the bottom strip are the only places for anything.** A tap on the time hides it, as today.
- **No FTP set:** the dial is one plain ring and the line under the number reads "Set your FTP to see zones".
- **No heart-rate strap:** heart rate is absent and the other numbers spread out. Strap lost: "--" and "Reconnecting".
- **Nothing playing:** the music panel keeps its size and shows the one helpful button it has today.
- **A GPX route:** it takes the effort bars' place in Just Ride (name, grade, distance to go, a progress line), and a tap swaps between route and bars. In guided workouts it is one line across the top of the bottom-right panel. **[Call]**
- **Goal reached and class complete:** the same card as Paused, with "Keep riding" and "Finish and save". In a class it takes the video's place, never covering it. A new record adds the crown and fireworks.

### Summary
- Left: the four graphs, with the line colored by zone for output. Interval and test parts are bands behind it.
- Right, in order, as many as fit: FTP result or FTP suggestion, game results, time in power zones, hard parts, best efforts, heart rate. Three fit. Anything beyond that is reached by scrolling the right side.
- No FTP: power zones are replaced by "Set your FTP to see your zones".

### Floating card
Small and open forms as pictured, in solid dark panels. The bubble, resizing, see-through setting, "More stats", "End and save?" and "Ride saved" stay, in the new style.

### Smaller screens and pop-ups, not pictured
Goal, intervals setup, FTP test start, floating card permission, end ride, leave ride, ride conflict, delete ride, restore, reset PRs, music access, music app picker, usage metrics question, heart-rate pairing, class channels, webhook, about, what's collected. All keep their words and choices. Each is a solid dark panel, 28 dp corners, one main action at the bottom right and the safe choice to its left. Full pages use the Settings row style on glass. **[Call]**

The app's own Games tab page (one button, "Enter games") gets the new look. What opens behind it does not change.

### Warnings

| What happened | Where it shows | What it says |
|---|---|---|
| Bike sensors silent | Home card; amber "Bike offline" beside the bottom bar on other tabs; the ride's own card; the class strip | What to do: power off for 30 seconds, then the tablet cable |
| Android blocks shared sensors | Same places | Today's reinstall advice |
| Strap out of reach | Home chip "Away"; "--" while riding | "Reconnecting" while riding |
| Update ready | Home card, and the Settings page | "Not now" or "See what's new". Nothing installs by itself |
| Some creators won't load | Strip at the top of the class grid; a mark by the creator | "Try again" |
| A class can't be started | Dimmed, "Needs a refresh" | |
| Saving the last games ride | Home card, lowest priority | |

Today these banners appear on every tab. **[Call]**

## 5. New ride data

Brought over from PR #156 at 35cce67b, without its screen changes:
- FTP saved with each ride (`rides.ftpWatts`, database 16 to 17) and in backups. Rides from before use the rider's current FTP, and the summary does not pretend otherwise: it shows "FTP 215 W", the value used.
- Time in each of the seven power zones, and best 5 second, 1, 5 and 20 minute averages.
- Live best resistance. It is not saved.
- Calories worked out the same way live and saved.

jimbasilio is credited as co-author on those commits and in the changelog, as the posted comment promised.

A rider on 1.6 goes from database 10 to 17 in one update. That path must be tested with a copy of real rides. It can't be undone, so "Before you update" stays in the release notes.

## 6. Usage metrics

The maintainer wants new features measured. Same rules as today: opt-in, fixed lists, nothing personal.

| Event | Values | Answers |
|---|---|---|
| `scenery_set` (new) | `scene`: automatic, forest, coast, city, pines, autumn, winter | Is automatic enough? |
| `class_browse` (new) | `creator`: all, one. `playlist`: true, false. `length`: any, set. `type`: all, workout, scenic. Sent when a class page opens from Classes | Does the new browsing help? |
| `class_start` `source` | gains `random` (today it counts as `classes`) | Is Random ride used? |
| `update_prompt` `action` | gains `dismissed` | Is the card useful or ignored? |

`docs/TELEMETRY.md` and the in-app page are updated in the same change, and the existing test that compares them keeps passing.

## 7. What goes away

All approved with this document.

1. The green "Recording" light. The paused card says when you're not recording.
2. The effort graph during intervals and FTP tests. The workout blocks take its place.
3. "Best" numbers under a class video. Averages stay.
4. Reset PRs in Settings. It stays in History.
5. Warning banners on every tab (see Warnings).
6. Older classes in Home's Ride again list. They are in History.
7. The separate creator page, folded into Classes.

## 8. Limits it must meet

Measured on the test bike, each on the build that would ship, against 1.7.0-rc3 measured the same way on the same day.

| What | Limit |
|---|---|
| Just Ride, 60 seconds, real sensors and a music app playing | At most 5% of frames late; 95% of frames within 16 ms |
| Class video, same class and quality | No more dropped frames than rc3, plus 1 percentage point |
| Memory, riding | At most 60 MB more than rc3 |
| A tab opened for the first time | Readable at once; glass in place within 1 second |
| Scrolling 100 classes | At most 5% of frames late |
| A full 30 minute ride | No crash, no lost seconds, saved correctly |

The look test reached 2.6% late and 142 to 183 MB, but on its own, without video, sensors or music.

If a screen misses a limit, in this order: work glass out at half size; use flat panels on that screen only; bring it to the maintainer. Don't quietly loosen the limit. **[Call]**

## 9. Ways considered

1. **Screen by screen (chosen by the maintainer).** Shared pieces once, then one group of screens at a time. Each stage is tested on the bike. Test builds mix old and new until the end.
2. **Restyle everything first, then fix layouts.** New look early, but every screen is worked on twice, and the dial, Classes and summary need rebuilding anyway.
3. **Both looks with a switch.** A way back for riders, but every fix is done twice and the old look must be removed later.

## 10. Order of work

Each stage is one or more pull requests into `main`, ends with a working app, and goes in only with the maintainer's OK. `main` can take them because 1.7 will not ship separately. An urgent fix for 1.6 would be cut from the v1.6.0 tag.

| Stage | Contains | Checked on the bike |
|---|---|---|
| 1. Ride data | Section 5. Nothing changes on screen | The upgrade works on a copy of his rides, and they all still open |
| 2. Look and Just Ride | Glass, photos, colors, shared buttons and panels; Just Ride, paused, auto-paused, lost sensors, goal reached | A real 30 minute ride with music. **Nothing later starts until this passes section 8** |
| 3. Guided rides and class | Intervals, FTP test, class video, full screen, class complete, floating card, ride pop-ups | An interval ride and a class |
| 4. Around the ride | Who's riding, Home and its warnings, Classes, class page, History, summary, FTP result | A normal week of use |
| 5. The rest | Settings, Advanced, Scenery, profile, FTP page, updates, pairing, channels, other pop-ups, Games tab page. Old look deleted | Every screen once |
| 6. Release | Notes, README pictures, `docs/`, beta for testers, then 2.0.0 | His OK to publish each |

Stage 2 also answers the open question from 1.7: nobody has reported a full real ride on that code.

Testing on the bike uses a separate app beside the real one, with a copy of the maintainer's rides, until the maintainer says to replace it.

### Releases
- Betas are `2.0.0-beta.N`, published as pre-releases so nobody is offered them automatically. They keep version code 13. The final is 2.0.0 with code 14, so it updates 1.6 and every 1.7 candidate.
- `CHANGELOG.md`: the unreleased 1.7.0 entry becomes 2.0.0.
- Issue #147 (testing 1.7 rc3) and the "(1.7)" in #150 need an update. Posting needs the maintainer's OK.

### While it's being built
Other people's pull requests that change screens should wait for the stage that rebuilds that screen, or be made against it. Say so when they come in.

## 11. Checks
- All existing tests pass at each stage. Tests that look for old words or sizes are changed with the screen, not deleted.
- New tests: every text and background pair on every photo; glass contrast for each photo and panel; the photo table, including both hemispheres and midnight; zones and best efforts; database 10 to 17 and 16 to 17; Classes filters with 400 classes and very long titles.
- Every screen in every state above is drawn as a picture in a test at 1280 x 672 and looked at before review: long names, km, no FTP, no strap, no music, a warning showing.
- Lint clean. No new permission. No new network address.

## 12. Left to the builder
How the code is split and named; how glass is stored and keyed; the order inside a stage; exact spacing where the pictures don't show it; animation timing, within "only when something changed"; how the separate test app is set up.

## 13. Things to know
- The bike's window is 1920 x 1008 pixels. The bottom 72 are never available.
- The Bike+ runs Android 10 and the newest tablet Android 13. Both report 1920 x 1080. Neither is here to test on, so glass must not depend on the exact window size.
- Text drawn over a photo without a panel (headings) relies on the darkened top of each photo. New photos need the same treatment.
- Code comments explain themselves. They don't point here.
