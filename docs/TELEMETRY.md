# Usage metrics in OpenRide

OpenRide can send anonymous usage metrics. Sharing is **off until you say yes**. The app asks once, and you can change your answer at any time.

We use it to see which screens and features get used, and where things fail, so we know what to fix. That is all it is for.

## Turning it on or off

Go to **Settings, then Advanced, then Bike & privacy, then Share app usage metrics**. Sending stops right away when you turn it off. Events already handed to the sender are held in memory only and may still be sent until the app closes. Nothing is stored on the tablet.

The choice is **per tablet**. It covers every rider who uses that tablet. The in-app **What's collected** screen shows a short version of this page.

## Who processes it

Usage metrics go to [Aptabase](https://aptabase.com), an analytics service, using its US region. Aptabase says in its [privacy policy](https://aptabase.com/privacy) that US-region data is processed and stored in the United States. It says the IP address and user agent are "only processed in memory and are never stored". They are used to make a daily pseudonymous ID. Aptabase may also derive an approximate location, such as country, from the connection. Its policy does not say. OpenRide has no access to IP addresses.

Events from one visit to the app share a session ID that is not tied to a rider.

**Retention** (checked 2026-11-12): Aptabase's privacy policy says analytics data is stored "for up to 5 years". Its pricing page does not state a retention period. OpenRide does not add any retention of its own.

**Volume** (checked 2026-11-12): Aptabase's pricing page lists a free tier of 20,000 events a month, and paid plans from $10 a month for 200,000 events.

## What is collected

Each event carries the time it happened. Every value below comes from a fixed list or a rough bucket. Nothing is free text, except the channel name described under Classes. Each event also carries what Aptabase adds to every event: the app version and build number, the Android version, the device model, the language setting, the SDK version, and whether it is a debug or release event.

Length values use buckets, not exact numbers. Ride, class and visit lengths: `<5m`, `5–15m`, `15–30m`, `30–45m`, `45–60m`, `60m+`. A single game's play time: `<1m`, `1–3m`, `3–5m`, `5–10m`, `10m+`.

### App

| Event | Properties | Why |
| --- | --- | --- |
| `app_open` | `tablet`: bike, bike_plus, other. `firmware`: RQ.250113.A, QT.250804.A, other. `profiles`: 1, 2, 3+. `flavor`: real, mock | Which tablets and software versions to support |
| `screen_view` | `screen`: profile_select, profile_create, profile_edit, home, classes, games, history, profile, hr_pairing, app_update, about, content_sources, creator, telemetry_info, ride_webhook, class_page, advanced_settings, ftp_history | Which screens get used. Sent when the screen shown changes; the same screen twice in a row (for example after the app redraws) counts once |
| `telemetry_enabled` | `source`: first_run, settings | Your answer to the prompt, sent when you say yes |
| `profile_created` | `has_photo`: true, false | Whether the photo step is worth keeping |
| `ftp_set` | `source`: test, estimate, manual | Whether riders set an FTP, and whether the guided test is how they do it. Never the number |

### Rides

| Event | Properties | Why |
| --- | --- | --- |
| `ride_start` | `type`: just_ride, class, games. `entry`: home_quick_start, home_ride_again, history_ride_again, classes, creator, games, ftp_page. `route`: true, false. `goal`: none, 20m, 30m, 45m, 60m, other_time, output, intervals, ftp_test (Just Ride and classes only) | How rides are started, and which goals are worth a button |
| `ride_end` | `type`: just_ride, class, games. `duration`: bucket. `outcome`: saved, discarded. `discard_reason`: none, too_short, no_pedalling, not_recording. `hr`: none, connected, dropped, never_connected. `hr_drops`: 0, 1, 2–5, 6+. `sensor`: ok, dropped, never. `music`: own_music, none (Just Ride and classes only; games report music on `games_visit_end`). `music_controls_used`: true, false. `overlay`: off, no_permission, not_shown, shown, used. `overlay_view`: bubble, row, full, none. `ended_from`: app, overlay (saved rides only). `back`: not_used, stayed, paused, end. These last four are Just Ride and classes only. `class_finish`: kept_riding, finished, auto_saved (classes only; left out when the ride ended before the class did, or some other way). `race`: none, shown, hidden (Just Ride and classes only). `goal_finish`: not_reached, kept_riding, finished, auto_saved (a Just Ride with a goal only). `ftp_test`: valid, paused_too_long, ended_early, sensor_dropout (saved FTP tests only). `cues`: on, muted. `interval_skipped`: true, false. These last two are for intervals and FTP tests only | Whether rides are saved, whether the heart-rate strap and bike sensors hold up, whether the floating metrics card is used, and whether Back and the end of a class or goal offer the right choices, whether riders like racing their best, and whether workouts and FTP tests work out |
| `ride_conflict` | `choice`: returned, replaced, cancelled | What riders want when they start something while a ride is still going |

### Floating metrics

| Event | Properties | Why |
| --- | --- | --- |
| `overlay_setting` | `value`: on, off | Whether riders turn the floating metrics card off |
| `overlay_permission` | `result`: granted, denied | Whether Android's "display over other apps" permission gets granted. Sent the first time you come back from that settings page |

On `ride_end`, `overlay` says what the floating card did during the ride. `off`: it is turned off in Settings → Advanced. `no_permission`: Android's permission isn't granted. `not_shown`: OpenRide stayed in front the whole ride. `shown`: it floated over another app. `used`: you also tapped it. `overlay_view` is the view it was on screen in longest, and `ended_from` says whether you ended the ride in OpenRide or from the card. Nothing on the card's screen, or the app it was over, is sent.

`back` is your last answer when Back asked whether to leave the ride screen. `class_finish` is what happened when a class ended: you kept riding, you finished, or the ride saved itself because you were off the pedals.

`goal` is which kind of goal was set when the ride started. A time that isn't one of Home's buttons is sent only as `other_time`, and an output goal only as `output`, never the number. An interval workout is sent only as `intervals` and a guided FTP test only as `ftp_test`, never how it was set up or how you rode it. `race` says whether your past rides were there to race and whether you left the race showing. How the race went, and your records, are never sent.

`goal_finish` is what happened to that goal. `not_reached`: the ride ended first. `kept_riding`: you chose to carry on. `finished`: you ended the ride once the goal was done. `auto_saved`: the ride saved itself because you were off the pedals. `ftp_test` says whether the test gave a score or why it didn't, never the score. `cues` is whether the workout's beeps were on when the ride ended, and `interval_skipped` whether you used Previous or Next interval.

`ride_conflict` is your answer to "You have a ride in progress": back to that ride, end it and start the new one, or cancel.

### Classes

| Event | Properties | Why |
| --- | --- | --- |
| `class_start` | `channel`, `channel_source`: curated, custom. `category`: scenic, workout. `source`: home, history, classes, creator | Which kinds of classes are used. Sent only when a class starts a new ride |
| `class_end` | `channel`, `channel_source`, `video_length`: bucket, `watched`: bucket, `finished`: true, false. `muted`: never, from_start, during. `captions`: hidden, youtube | Whether classes get finished, and whether hiding captions is the right default |
| `class_player_error` | `code`: the YouTube player error number, `channel` | Which playback errors happen |
| `content_source_added` | `channel`, `kind`: channel, playlist | Whether adding sources is used |

`channel` is the YouTube handle for a curated channel, such as `@biketheworld`. For a channel you add yourself, it is the channel's title as YouTube lists it, cut to 64 characters. For a playlist, only the word `playlist` is sent.

### Games

| Event | Properties | Why |
| --- | --- | --- |
| `games_open` | `from`: home, tab | Whether the Games tile on Home helps riders find the games |
| `games_plan_start` | `mode`: single, circuit, custom_circuit. `difficulty`: easy, standard, hard. `music`: game_music, own_music, off | Which ways of playing are used |
| `game_finish` | `game`: the game's catalogue id. `difficulty`. `game_difficulty`: game and difficulty together. `outcome`: completed, quit, skipped, no_result. `won`: yes, no, n/a. `stars`: 0, 1, 2, 3. `played`: bucket. `music`: game_music, own_music, off | Which games are fun, and whether the difficulty is right |
| `games_visit_end` | `played`: bucket. `games`: 0, 1, 2, 3, 4, 5+. `reason`: exit, idle, app_resumed. `music`: game_music, own_music, mixed, off. `music_controls_used`: true, false | How long a visit to Games lasts |
| `game_music_switch` | `value`: on, off | Whether Game music is wanted |
| `head_calibration` | `result`: success, cancelled, failed. `mode`: lean_x, lean_2d | Whether head-lean setup works. `failed` means setup ended with no face or camera |

### Music

| Event | Properties | Why |
| --- | --- | --- |
| `music_player_open` | `surface`: top_bar, just_ride, video_ride, games | Where the music player is used. `games` is the first in-game music control in an app run |
| `music_app_chosen` | `app`: spotify, apple_music, pandora, siriusxm, plexamp, other | Which music apps to support |
| `music_setup` | `choice`: controls, app_only | Whether riders want the music controls when setup offers them. Closing the question sends nothing |
| `notification_access` | `result`: granted, denied | Whether the music player can be set up |

### Sensors and camera

| Event | Properties | Why |
| --- | --- | --- |
| `hr_strap_selected` | `result`: selected, bt_off, scan_failed | Why strap pairing fails |
| `bike_sensor` | `state`: connected, unavailable. `path`: iv1_interface, bike_interface, polling, afferfree, direct (OpenRide's own reader; not sent when unavailable) | Whether the bike's data arrives, and by which route |
| `camera_permission` | `result`: granted, denied | Whether the camera is allowed |

`bike_sensor` can be sent twice in one app run: `unavailable` after 30 seconds without data, then `connected` if data arrives later. `path` may read `polling` for a late connection.

### Your data

| Event | Properties | Why |
| --- | --- | --- |
| `backup_export` | `result`: success, failed | Whether backups work |
| `backup_restore` | `result`: success, failed, bad_file | Whether restores work |
| `auto_backup_failed` | none | Whether automatic backups fail |
| `history_import` | `result`: success, failed, wrong_file, no_rider. `imported`: 0, 1–10, 11–50, 51–200, 200+. `duplicates`: true, false | Whether importing old rides works |
| `prs_reset` | none | Whether riders start their records over |
| `ride_deleted` | `type`: just_ride, class, games | Whether people delete rides. Imported rides count as just_ride |
| `ride_export` | `format`: tcx, csv_ride, csv_history | Which export formats are used |
| `gpx_import` | `result`: success, failed. `points`: <500, 500–2k, 2k–10k, 10k+ | Whether route loading works |
| `gpx_route_cleared` | none | Whether routes are cleared |
| `webhook_setting` | `value`: on, off. `signed`: true, false. `scheme`: https, http | Whether the ride webhook is used, and whether riders sign it and use plain HTTP at home. Sent when it's turned on or off |
| `webhook_test` | `result`: delivered, http_4xx, http_5xx, timeout, unknown_host, tls, connection, refused | Whether Send test works. `http_4xx` covers any status that stops delivery, redirects included. `refused` means the address wasn't on the home network |
| `webhook_delivery` | `result`: delivered, rejected, gave_up. `reason`: same values as `webhook_test`'s `result`, only when not delivered | Whether rides reach the webhook. Sent once per ride when its delivery is finished, never per retry |

Results and rough counts only, never the contents. The webhook events never carry the address, its host, the server's answer or anything from the ride. Failures to open a file before a GPX or history file is read are not reported.

### Updates

| Event | Properties | Why |
| --- | --- | --- |
| `update_prompt` | `action`: shown, install_tapped | Whether the update prompt is seen and used |
| `update_failed` | `stage`: check, download | Whether updates fail. `check` also covers the quiet check at launch |

## What is never sent

Heart rate, power, cadence, speed, resistance, your FTP or your weight. Scores other than 0 to 3 stars. Rider names or photos. Video IDs or titles. Playlist names. Song, artist or app-playback details. Bluetooth names or addresses. File names or route coordinates. Exact ride or class lengths, or clock times, in event properties. Error messages or stack traces. Advertising IDs or any account details.

## Good to know

- A ride that is abandoned, or that the system closes, shows up only as `ride_start` with no `ride_end`.
- Debug and mock builds send nothing unless a developer turns it on locally. Mock builds report `flavor` as mock.
- The code is open. The list above is built from `TelemetryEvent.kt` and `TelemetryProps.kt` in `app/src/main/java/dev/digitalducktape/openride/core/telemetry/`, and each value can only be one of those fixed options.

Questions or concerns? [Open an issue](https://github.com/digitalducktape/openride/issues/new).
