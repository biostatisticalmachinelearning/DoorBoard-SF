# DoorBoard specification

DoorBoard turns a spare Android phone into a by-the-door board. When you press the power button it shows, at a glance:

1. The next buses, trains or ferries at the stops you chose, from any Bay Area agency that 511.org covers, with each time marked as **live** (from a tracked vehicle) or **scheduled**.
2. The next BART trains at your station.
3. Today's hourly weather: an icon, the temperature, wind and chance of rain for each hour, plus a "Rain starting in ~20 min" nowcast.
4. A banner only when something matters: transit service alerts for your lines, National Weather Service alerts, bad air quality, high UV, the last bus or train of the night, street sweeping.

It works **only while the screen is on**. With the screen off nothing runs, so a phone lasts days on battery.

> **Privacy rule for this repository.** The code ships with *no* stops, station or location. Each person configures their own on the phone after installing. Never commit real personal stop IDs, home coordinates, API keys or exported settings. Test fixtures use public downtown stops (e.g. Market St, Embarcadero BART), never a contributor's own.

---

## Design principle: quiet by default

The board gets about three seconds of attention. Transit and the hourly weather strip are always shown. Everything else appears **only when it is relevant**, the way a dashboard warning light does: no air quality number on a clear day, no sweeping line except the evening before.

## Reference device

Developed against a Samsung Galaxy A20e (Android 11 / API 30, 720 × 1560, 5.8", 3 GB RAM, 2.4 GHz Wi-Fi, no Google account or Play Services). Any phone running Android 8.0+ (API 26) should work.

- `minSdk` 26, `compileSdk`/`targetSdk` 35. Must run on API 30.
- No Google Play Services, Firebase or Google sign-in.

## Workouts (hidden screen)

- **Opening it:** hold ⚙ about 3 seconds (a ring fills around it; it opens with a buzz). A shorter hold (½–3 s, on release) still opens Settings; a tap does nothing. The board stays the app's main screen: a large **◀ DoorBoard** button is always at the top, and the choice of screen is remembered, so the phone wakes back into whichever was showing.
- **Logging:** the first page lists every exercise as a large row with today's sets ("Today: 3×12" or "Not yet today"); tap one for its page: big −/+ counters (starting from the last set), **Save set**, today's sets (tap one to change or delete it) and last time's. Exercises with an easier form log both in one set (push-ups: **Full** and **Knee**).
- **Workout settings** (⚙ at the top right): add an exercise; tap one to change its name, colour, or easier form and its colour; reorder with ↑ ↓ (the list order is also the chart's top-to-bottom order); remove (an exercise with sets is hidden, keeping its history in the CSV, and can be restored; one never logged is deleted); export the CSV.
- **Progress:** stacked daily bars of total reps over 2 weeks, a month or 3 months, every day shown so rest days are gaps. All exercises stacked in list order, the first on top (by default bicycle crunches (yellow) at the bottom, squats (red), pull-ups (green), push-ups (blue) with knee push-ups (light blue) on top); or one exercise at a time with each day's sets listed ("3×12", "14, 12+2, 10+4"). "Worked out on N of M days", totals and best day per exercise.
- **CSV export** (Storage Access Framework, no permissions): `date,time,exercise,set,reps,variant,variant_reps`, one row per set, numbered per exercise and day.
- **Privacy:** the log is a JSON file in the app's private storage, never sent anywhere, and not part of settings export.

## Tech stack

- Kotlin, Jetpack Compose (Material 3), a single Activity.
- OkHttp for networking, kotlinx.serialization for JSON (`ignoreUnknownKeys = true`).
- Kotlin coroutines, `lifecycle-runtime-compose`, `lifecycle-viewmodel-compose`.
- DataStore (Preferences) for settings and the data cache.
- Testing: JUnit 4, `kotlinx-coroutines-test`, OkHttp `MockWebServer`.
- **Not allowed:** background services, foreground services, WorkManager, alarms, wake locks, `FLAG_KEEP_SCREEN_ON`, analytics or crash-reporting SDKs, location permissions.
- Ask before adding any other dependency.

### Module layout

| Module | Kind | Contains |
| --- | --- | --- |
| `:core` | Pure Kotlin/JVM | Domain models, API parsers, rate limiter, weather summary and chip rules, last-service logic, reminder rules, coordinate parsing. No Android imports, so it is fast to unit-test. |
| `:app` | Android application | Compose UI, ViewModels, DataStore, OkHttp sources, lifecycle refresh loops, settings and setup wizard, demo data. |

## Core behaviour: fetch only on demand

The phone sits with DoorBoard on screen, no screen lock, system screen timeout of about a minute. The power button returns straight to the resumed Activity.

- **On resume:** show cached data and its age within one frame, then refresh every source, staggered by about 200 ms.
- **While resumed:** refresh transit every 60 s, weather every 30 min, alerts every 15 min, air quality every 60 min, schedules once per service day. Loops run under `repeatOnLifecycle(Lifecycle.State.RESUMED)`.
- **On pause/stop:** all loops are cancelled. Nothing runs.
- **Countdown:** every 15 s, recompute minutes from stored arrival times with no network request.
- **Wi-Fi reconnecting after wake:** retry failures after 1, 2, 4 and 8 s, giving up after about 20 s. Keep cached data and mark it stale.
- All network calls log under the logcat tag `DoorBoard.Net` with the source name and time only, never the URL query string, so we can confirm nothing is fetched while the screen is off. Never log settings, keys, stop IDs or coordinates.

### 511 rate limit

511 documents **60 requests per 3600 seconds per key**. Measured on 1 Dec 2026:

- Every response carries `RateLimit-Limit: 60` and `RateLimit-Remaining: N`.
- The limit is enforced **per load-balanced server**: consecutive responses report different, interleaved counts, and about 240 requests in an hour (≈ 4 servers × 60) went through before the first refusal. Stop predictions and other endpoints share the same counters.
- After draining the counters with `operators` requests, `operators` stayed refused for 30+ minutes while stop predictions still got 200s with 44–59 remaining, so counters may also be kept per endpoint. Either way the header-driven pacing below applies.
- A refusal is `HTTP 429 Too Many Requests.` with the text body "The allowed number of requests 60 per 3600 seconds has been exceeded." and `RateLimit-Remaining: 0`; **no `Retry-After` header**. After the first 429, some requests still succeed (other servers).

DoorBoard paces itself from that header (`Sf511Throttle`), with no local hourly count:

- Refresh stops every **1 minute** while the screen is on; slower when the **lowest `RateLimit-Remaining` of the last 5 responses** is low: under 30 → 2 min, under 20 → 3 min, under 10 → 5 min. It speeds back up as higher counts come in.
- On a **429**: send nothing to 511 for **5 minutes**, then try once; a **second 429 in a row** pauses **10 minutes**. Any success clears the strikes. During a pause, cards keep the last times (counting down) and put "Next update in N min" behind their ⓘ.
- Never request the same stop more often than every 30 s, however often the phone is woken.
- Settings shows the counts from the last 5 responses, the current refresh interval, and any pause.
- BART, Open-Meteo, NWS, Census and GBFS requests don't touch 511's limit.

## Data sources

**Write parsers against real responses:** before writing each parser, fetch one live sample, save it as a test fixture (under `core/src/test/resources/fixtures/`) with any key replaced by `REDACTED`. `LiveApiTest` calls the real APIs only when `DOORBOARD_LIVE_TESTS=1` (and, for 511, `SF511_API_KEY`) are set, since every run spends 511 quota.

### 1. 511 Stop Monitoring (any agency)

```
GET https://api.511.org/transit/StopMonitoring?api_key={KEY}&agency={AGENCY}&stopcode={STOP}&format=json
```

- Try `https` first; if it fails, allow cleartext for `api.511.org` only, through a network security config.
- **The body starts with a UTF-8 byte-order mark.** Strip it before parsing.
- Path: `ServiceDelivery.StopMonitoringDelivery.MonitoredStopVisit[]` → `MonitoredVehicleJourney` with `LineRef`, `DirectionRef`, `PublishedLineName`, `DestinationName`, `Monitored`, `VehicleLocation`, `MonitoredCall.ExpectedArrivalTime` / `AimedArrivalTime` / `DestinationDisplay` / `StopPointName`. `StopMonitoringDelivery` may be an object or an array.
- **Verified against live responses (Nov 2026):** the route *number* for the badge is `LineRef` ("9", "N"); `PublishedLineName` is the route *name* ("SAN BRUNO"). Prefer `MonitoredCall.DestinationDisplay` ("Ferry Plaza") over `DestinationName` (a stop name). Destinations may contain a backtick for an apostrophe ("Fisherman`s Wharf"). Current responses had no byte-order mark, but strip one if present. Predictions reach up to ~3 hours ahead on infrequent lines.
- **Live vs scheduled:** an arrival is *live* when `Monitored` is true and `ExpectedArrivalTime` is present; otherwise it is *scheduled* (use `AimedArrivalTime`).
- Minutes = floor((arrival − now) / 60 s). "Now" for 0; drop arrivals more than a minute in the past. Keep up to 3 per line per stop, filtered to the lines chosen for that stop.

### 2. Last trip and end of service (inferred, no extra requests)

511's timetable endpoints proved unreliable in testing: `stoptimetable` returns `Status: false` with no visits for Muni, and the per-line `timetable` (≈700 KB) only listed Saturday/Sunday patterns and sometimes timed out (HTTP 504). So last service is inferred from StopMonitoring itself:

- If a line's next arrival is ≥ 90 minutes away: "Ended · resumes {time}".
- If an arrival is followed by a gap of at least three of the line's typical intervals (and ≥ 90 minutes): it gets the LAST tag and later trips are hidden.
- A lone arrival with nothing after it is not tagged (the prediction horizon may simply end).
- Verified late at night: after a line's last trip 511 returns *nothing* for it, so the gap rule rarely fires. The board works out each line's last and first trips from evidence, strongest first (`ServiceHoursLearner`):
  1. **The deep feed, every refresh.** After the stop, BART and weather requests, the board fetches 511's full trip-updates feed (one request, ~300 KB compressed, 2–3 hours of predictions), alongside the refresh loop so it never delays it, and skipped while 511 reports few requests left. When a line's latest bus is followed by nothing for over two headways (+15 min) within the feed's typical reach (lower median of each line's furthest time), and the timetable doesn't expect more, that bus is tonight's confirmed last trip. A later bus clears it. A feed that doesn't list the line confirms nothing.
  2. **The timetable, as a starting point.** About weekly (or when the stops change or it ends) the agency's GTFS timetable is downloaded through 511 `transit/datafeeds` (~9 MB for Muni) and cut to the user's stops (~14 KB), kept in a file on the phone; 511 often publishes the next timetable early, so the current and an upcoming one are kept, and an expired one is never used. A line's last trip is the one before its next **break**, three of its typical intervals (median gap) and at least an hour, so a line every 70 minutes isn't mistaken for one that has stopped; this also fits owl lines and lines that skip a stop for part of the day. During a break the line shows when it resumes.
     - **Checked against what ran:** each day keeps the timetable's last trip (and version) next to the confirmed one. When the two most recent checked days disagree by more than 10 minutes, that line sets this timetable version aside and uses the trend; a newly downloaded version starts with a clean slate. The timetable can only make the deep feed wait for a bus beyond the feed's reach.
     - **Not missing updates:** 511 offers no cheap "has it changed" signal (no ETag/Last-Modified; its operator list's `LastGenerated` doesn't match the files), so the feed is downloaded again weekly, daily while no timetable covers today, and daily while any line disagrees with it. Settings → Schedules shows the version, dates, when it was checked, "matched N of M nights", lines set aside, and a **Check now** button.
     - **BART:** today's station schedule (`sched.aspx?cmd=stnsched`, with line colours from `route.aspx?cmd=routes`) is fetched once per service day; BART retired its schedule-version list in 2019, and the day's schedule is always the one in effect. A live BART row (destination + colour) is matched to its scheduled trains by platform and colour, narrowed by destination words ("SF Airport" ~ "San Francisco Int'l Airport/Millbrae"); its last train gets LAST. BART's live departures (~1 h ahead) play the deep feed's part for confirmation and the same agreement check.
  3. **The trend.** Each service day (3 am–3 am) records its confirmed last trip and its first trip (first bus after the line was seen empty); the learned value is the lower **median** of up to 10 recent days of the same kind (weekday / Saturday / Sunday, last 60 days, at least 2 days), so one odd day doesn't move it.
  - A bus seen today later than an expected last trip cancels it for today. The expanded card's extra times count too (they can only show buses running).
  - LAST: the final predicted arrival within 10 minutes of the expected last trip, dropped whenever a later time for the line is listed. After it: "No more tonight · first ~6:02a"; before the first trip: "First ~6:02a".
- The setup wizard lists a stop's lines from a live StopMonitoring call.

### 3. 511 service alerts

```
GET https://api.511.org/transit/servicealerts?api_key={KEY}&agency={AGENCY}&format=json
```

- One request per configured agency, at most every 15 minutes while awake.
- Keep alerts whose informed entities match a configured stop, or a configured line at that agency, and that are active now.
- Verified: `format=json` returns JSON (GTFS-RT shape), so no protobuf dependency is needed.

### 4. 511 operators (setup only)

`GET https://api.511.org/transit/operators?api_key={KEY}&format=json`, which supplies the agency picker in setup. Cached for 30 days. The response is an array of `{Id, Name, ShortName, Monitored, PrimaryMode}`; list only operators with `Monitored: true`, and hide internal ones (ids starting with `5`, and `RG`).

### 5. BART legacy API (no 511 quota)

- Departures: `https://api.bart.gov/api/etd.aspx?cmd=etd&orig={STN}&key={BART_KEY}&json=y`. Path `root.station[0].etd[]`, with `destination`, `abbreviation`, `estimate[]` having `minutes` (number-as-string or `"Leaving"`), `direction`, `platform`, `length`, `hexcolor`, `cancelflag`, `delay`. Group by direction then destination, up to 3 times each, colour dot from the first train's `hexcolor` (one destination can mix line colours). Drop trains with `cancelflag` "1". All BART estimates are live; arrival time = fetch time + minutes.
- Stations: `cmd=stns` (setup picker, cached 30 days).
- Advisories: `https://api.bart.gov/api/bsa.aspx?cmd=bsa&key={KEY}&json=y`. These are system-wide, every 15 min. Ignore "No delays reported".
- Schedule: `sched.aspx?cmd=stnsched&orig={STN}` once per service day, used for last train per destination and first train when closed.
- Public key `MW9S-E7SL-26DU-VV8V` is the default in settings (it is public; it may appear in code).
- Terms: credit BART; no BART logo or system map.

### 6. Weather (Open-Meteo, no key)

```
GET https://api.open-meteo.com/v1/forecast?latitude={LAT}&longitude={LON}
    &current=temperature_2m,apparent_temperature,weather_code,wind_speed_10m,wind_gusts_10m,is_day
    &hourly=temperature_2m,precipitation_probability,precipitation,weather_code,wind_speed_10m,wind_gusts_10m,is_day
    &minutely_15=precipitation
    &daily=sunrise,sunset,temperature_2m_max,temperature_2m_min,uv_index_max
    &temperature_unit={fahrenheit|celsius}&wind_speed_unit={mph|kmh}&precipitation_unit={inch|mm}
    &timezone=auto&forecast_days=2&forecast_minutely_15=8
```

- Cached 30 min. Terms: free for non-commercial use under CC BY 4.0. Footer credit "Weather: Open-Meteo.com".

### 7. Air quality (Open-Meteo, no key)

`https://air-quality-api.open-meteo.com/v1/air-quality?latitude=..&longitude=..&current=us_aqi,uv_index&timezone=auto`, every 60 min while awake.

### 8. NWS alerts (US only, no key)

`https://api.weather.gov/alerts/active?point={LAT},{LON}`, every 15 min while awake. Send a `User-Agent` of `DoorBoard (+https://github.com/<owner>/doorboard)`; never an email address. Outside the US, or on HTTP 404, the source turns itself off silently.

### 9. Bike share (GBFS, optional, off by default)

Configurable discovery URL, default Bay Wheels `https://gbfs.baywheels.com/gbfs/2.3/gbfs.json` (it currently redirects to `gbfs.lyft.com`; follow redirects). Read the `station_status` and `station_information` URLs from it; don't hard-code them. Show classic bikes, e-bikes and open docks at one chosen station. Refresh every 2 min while awake.

### 10. Geocoding (setup only)

The weather location can be entered as:

- **Street address:** US Census Geocoder `https://geocoding.geo.census.gov/geocoder/locations/onelineaddress?address=..&benchmark=Public_AR_Current&format=json`. US addresses only. The UI says the address is sent to census.gov once, and the address itself is never stored.
- **Place or ZIP code:** Open-Meteo `https://geocoding-api.open-meteo.com/v1/search?name=..&count=5`, which works worldwide.
- **Coordinates:** typed as `37.7, -122.4` or pasted as a map link containing `@lat,lon` or `?q=lat,lon`.

Whatever the input, store latitude/longitude **rounded to 2 decimals (~1 km)**, and show the rounded value.

## Screen layout

Portrait, dark theme, large type readable from 1.5 m. Arrival minutes ≥ 28 sp, labels ≥ 16 sp. Immersive mode (bars hidden).

1. **Status line.** On phones with a camera notch at the top, it sits in the strip beside the notch (split around the cutout reported by Android): time and short date ("Mon 30") on the left; "↻ 10:21p" (last update, red when stale), battery and ⚙ on the right. Without a usable top cutout it gets its own row: time, date, "Updated 9:13p" (red when transit data is over 3 min old); on the right, battery % (red below 20%, bolt while charging), and the settings ⚙ (**long-press** opens settings). No footer: data credits (511.org, BART, Open-Meteo CC BY 4.0, NWS) are in Settings → About.
2. **Banners** (only when present, stacked, newest/most severe first, at most 3 then "+N more"):
   - Banners are one slim line; tapping one opens its full text. Only these are banners:
     - **Red:** NWS alerts with severity *Severe* or *Extreme* (tsunami, hurricane, tornado, flash flood, red flag, evacuation, shelter in place…).
     - **Amber:** air quality at or over the AQI threshold (default 100), with the EPA category.
     - **Neutral:** the pinned note; "Set a weather location" (setup only).
   - Everything else lives behind an ⓘ on its card: transit advisories, the 511 limit, a missing or rejected 511 key (red ⓘ on each 511 card); on the weather card, other NWS alerts (advisories, watches, statements; amber ⓘ and outline) and "Rain starting/stopping in ~N min" (blue when that's all there is).
   - Earthquakes are out of scope: NWS doesn't issue them and early warning isn't a public feed. Tsunami warnings arrive through NWS.
   - Neutral: street sweeping / trash reminder, pinned note.
3. **Transit** (about 55% of the height), as cards in the configured order:
   - Each stop card: label and direction; one row per line with a route badge, destination and up to three times: `3 · 11 · 19 min`.
   - **Live vs scheduled must be obvious at a glance:** live times are bold, full white, with a small "live" signal icon; scheduled times are regular weight, dimmer, prefixed with a clock glyph. The footer shows a one-line legend.
   - Times sooner than the stop's walk time are greyed (40% opacity). The first catchable arrival gets a chip: "Leave in 4 min", or "Leave now" at 1 min or less.
   - **Last service:** when an arrival is the line's last scheduled trip of the service day it gets a "LAST" tag. When service has ended for the night, the row says "Service ended · resumes 5:12a", not an empty card. If the timetable can't be fetched, fall back to "No buses predicted".
   - **Service advisories:** a card with advisories gets a red outline, red title and a red circled ⓘ at the right of its title line. Tapping it opens the advisories in a red box (most pertinent first, then system-wide); any tap closes it. Muni-wide notices alone never flag a card.
   - **BART card:** North and South columns, one row per destination with its colour dot; last-train tags and "BART closed · opens 5:00a" use the same rules.
   - **Tap the weather card to expand it:** now in detail, each label above its value (feels like, humidity, dew point, cloud cover, visibility with "Fog" under a mile, UV, air quality, and wind with an arrow, gusts and "ocean air" for westerly or "offshore: dry" for north-to-east wind); **rain over the next 12 hours** (the compact card's sentence, hourly chance bars when any hour has a chance, the expected total, and "Rain starting in ~N min" when that applies); the next 24 hours (temperature, feels like, rain chance and amount, wind, UV); the week (low–high bar, rain chance and amount, windy days); sunrise, sunset and daylight with its change since yesterday; and full alert text. The forecast asks Open-Meteo for two models, `ncep_nbm_conus,best_match`: in the US, NOAA's **National Blend of Models** (a bias-corrected blend of many models, 2.5 km, the basis of NWS forecasts) is used wherever it has a value, and best match fills its gaps (NBM has no UV index and its visibility ends after a few days); elsewhere Open-Meteo answers with best match alone. With NBM, a day's rain chance, amount and icon agree; best match's chance (from ensembles) can otherwise come with no amount ("possible, probably light"). The forecast request includes 7 days and yesterday; visibility is kept in metres (the API reports feet for imperial requests).
   - **Tap a card to expand it** over the board. Stop cards show every time 511 has for their lines up to **90 minutes** ahead: the stop endpoint's ~3 per line plus later times from 511's trip-updates feed (fetched only on expand, one request for the whole agency, kept in memory for a minute so other cards reuse it). A feed up to 5 minutes old is shown at once while a fresh one loads ("Refreshing stale arrival times…" in red, extra times older than 2 minutes in grey). BART cards show every train BART returned. A tap anywhere closes it; the ⓘ still opens advisories.
   - **Compact BART view** (setting, off by default): per direction, as many trains as fit on two lines, evenly spaced at natural widths, each time coloured by its line; the live icon stays green; a legend for exactly the trains shown follows. When one colour serves several destinations (e.g. yellow to Antioch and Pittsburg/Bay Point), the first alphabetically is solid and the others carry stripes: an exact pixel tile of 12 px colour, 2 px black, 6 px white, 2 px black (measured across the diagonal), diagonal for the second destination and horizontal for a third; legend dots use the same tile.
   - **White trains:** BART sometimes reports a train's line colour as WHITE (seen on delayed trains). The app remembers the colours of the last 12 trains per station, direction and destination (sightings leaving within 3 minutes count as one train; white ones are never recorded; kept with the app's data) and paints a white train the most common of those; with no history yet, the most common colour of other trains to the same destination in the current response; otherwise grey.
   - **Bike share card** (if enabled): station name, 🚲 classic, ⚡ e-bikes, open docks.
4. **Weather** (about 30%):
   - Line 1: weather icon, current temperature, feels-like, condition text, today's high/low.
   - Line 2: one-line summary of the next 12 hours: precipitation ("Rain likely 3–6p" / "Chance of rain 3–6p" / "No rain expected"), plus wind ("Wind 8–22 mph, gusts to 30 around 4p").
   - **Rain jacket chip:** "Bring a rain jacket" when any hour in the next 12 h has precipitation probability ≥ the threshold (default 30%) or forecast precipitation ≥ 0.01 in. There are no umbrella or warm-jacket chips.
   - **Hourly strip**, the next N hours (default 12, no scrolling). Each column shows the hour (`3p`), a vector icon (day/night aware), the temperature, the chance of rain in blue (bold at ≥ 30%), then wind speed in yellow (bold orange when gusts ≥ the windy threshold). A colour-matched key sits under the strip: "% chance of rain" in blue, "wind mph" in yellow.
   - Small type: sunrise, sunset; UV chip when today's max UV ≥ threshold (default 6) and it's before sunset.
5. **No footer.**

WMO weather codes map to icon groups: clear, mostly clear, partly cloudy, cloudy, fog, drizzle, rain, heavy rain, showers, thunderstorm, snow, each with a night variant where relevant.

## First run and settings

### Setup wizard (first launch, or when no stops are configured)

1. **Welcome:** "Set up" or "Try demo mode".
2. **511 key:** password field with show/hide, link text to `511.org/open-data/token`, and a **Test** button (counts toward the limit).
3. **Stops:** pick an agency (from 511 operators) → enter the stop number printed at the stop → the app looks up the lines serving it (stop timetable, falling back to a live StopMonitoring call) and you tick the ones you want → label, direction, walk minutes. Add as many as you like.
4. **BART:** station dropdown (from `cmd=stns`) or "None", with walk minutes.
5. **Weather location:** address, place/ZIP or coordinates (see Geocoding). Shows the rounded result before saving.
6. **Done:** brief note on making DoorBoard the home screen (press Home → DoorBoard → Always).

### Settings screen

Everything in the wizard, editable, plus:

| Setting | Default |
| --- | --- |
| BART key | `MW9S-E7SL-26DU-VV8V` |
| Units | °F, mph, inches (or °C, km/h, mm) |
| Hours in weather strip | 12 |
| Rain jacket threshold | 30% |
| Windy threshold (gusts) | 25 mph |
| AQI banner threshold | 100 |
| UV chip threshold | 6 |
| Weather alerts (NWS) | on |
| Transit alerts | on |
| Pinned note | empty (hidden) |
| Reminders (sweeping, trash…) | none |
| Bike share | off |
| Demo mode | off |

- Stops can be added, edited, reordered and removed. Walk 0 = never grey out.
- **Reminders:** each has a label, weekdays, which weeks of the month (every / 1st–5th), a time window, and a lead time (default "from 6 pm the evening before"). Shown only during the lead time and window.
- **Test connections:** one request per enabled source, showing success or the HTTP status.
- **Export / import settings** as a JSON file through the system file picker (no storage permission). The 511 key is excluded unless you tick "include API key".
- Settings are stored in app-private DataStore and never logged.

### Demo mode

Realistic fake data for every card and banner, clearly labelled "DEMO" in the header. Used to try the app without a key and for README screenshots.

## Scale to fit

The board (and its popups) is zoomed uniformly by **min(screen width ÷ 360 dp, screen height ÷ reference height)**, where the reference height is 780 dp with a camera-notch status strip and 805 dp without one (the status line then needs its own row). So it is exactly 1× on a 360 × 780 dp phone such as the Galaxy A20e (scales from 0.995 to 1.03 snap to 1), bigger on large phones and tablets, and down to 0.6× on small phones. Because the smaller ratio is used, the board always has at least the reference width and height in its own units: no line wraps that doesn't wrap on the reference phone. Settings and setup are not scaled.

## Brightness

While DoorBoard is on screen it sets its own window brightness (no permission, nothing in the background): **Brightness, middle of the day** (default 90%) from two hours after sunrise until sunset at the weather location, and **Brightness, morning & night** (default 60%) otherwise; 9 am–5 pm when sun times aren't known.

## Manifest and Android details

- Permissions: `INTERNET`, `ACCESS_NETWORK_STATE` only. Battery from the sticky `ACTION_BATTERY_CHANGED` intent.
- Main Activity has an extra `MAIN`/`HOME`/`DEFAULT` intent filter so it can be chosen as the launcher.
- Portrait only. No exported components other than the launcher Activity.
- `allowBackup="false"`, so the 511 key isn't copied into device backups.

## Engineering practices

- **Test-driven:** for `:core` logic, write the failing test first, then the code. Parsers are tested against saved real fixtures.
- **Git:** small, focused commits using Conventional Commits (`feat:`, `fix:`, `test:`, `chore:`, `docs:`). One branch per phase, merged to `main` when its tests pass.
- **Secrets:** never in source, tests, fixtures, logs or history. `git grep` for any real key must return nothing.
- **Architecture:** unidirectional data flow. Sources → repositories (cache + limiter) → ViewModel `StateFlow<BoardState>` → stateless composables. Every board section is its own card composable, so new sources are added as new cards.

## Phases

1. **Skeleton:** project, both modules, the board layout with demo data, theme, immersive mode, home-launcher filter.
2. **Data layer:** live samples → fixtures; parsers with tests (BOM, object vs array, missing `ExpectedArrivalTime`, live vs scheduled, BART `"Leaving"`); rate limiter with tests; repositories with caching.
3. **Settings and setup wizard:** DataStore settings, wizard, agency/station pickers, line lookup, geocoding and coordinate parsing (tests), export/import.
4. **Live transit:** lifecycle refresh loops, backoff, countdown, stale markers, footer counter, live/scheduled styling, last-service logic (tests).
5. **Weather:** parser, summary/wind/rain-jacket rules (tests: no rain, one block, two blocks, rain in current hour, windy), hourly strip, icons, nowcast.
6. **Alerts:** 511 and BART alerts, NWS, AQI/UV, banner stack, with filtering tests.
7. **Optional cards:** pinned note, reminders (rule tests), bike share.
8. **Polish and release:** leave-in chips, greying, error states, battery, acceptance checks on a phone, README, screenshots from demo mode, GitHub Actions build and release APK.

## Acceptance checks

- After a wake, cached data appears in under 1 s and fresh data within about 5 s on Wi-Fi.
- With the screen off for 10 minutes, logcat shows no `DoorBoard.Net` lines.
- A 429 from 511 pauses 511 requests for 5 minutes (10 after two in a row); low `RateLimit-Remaining` counts slow refreshes.
- All unit tests pass.
- A fresh install shows the setup wizard, with no stops, station or location pre-filled.
- Every number on the board is readable from 1.5 m.
