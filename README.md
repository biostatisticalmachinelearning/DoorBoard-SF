# DoorBoard

Turn a spare Android phone into a board by your front door. Press the power button on the way out and it shows, at a glance:

- **The next buses, trains and ferries** at your stops — any Bay Area agency on [511.org](https://511.org/open-data) (Muni, AC Transit, Caltrain, SamTrans, VTA, ferries…) — with **live** times (bold green, from tracked vehicles) clearly different from **scheduled** ones (grey, clock icon).
- **BART** departures at your station, both directions, by line colour.
- **Today's weather**, hour by hour: icon, temperature, chance of rain, wind, plus *"Rain starting in ~20 min"*.
- **Alerts only when they matter**: service advisories for *your* stops and lines, National Weather Service alerts, bad air quality.

It only works while the screen is on — nothing runs in the background — so a phone lasts days on a charge.

| Board | Service advisory | Weather alerts |
|---|---|---|
| <img src="docs/screenshots/board.png" width="240" alt="The board in demo mode"> | <img src="docs/screenshots/advisory-popup.png" width="240" alt="A stop's service advisories"> | <img src="docs/screenshots/weather-popup.png" width="240" alt="Weather notices"> |

| Setup | Settings | On an 11" tablet |
|---|---|---|
| <img src="docs/screenshots/setup-welcome.png" width="240" alt="First-run setup"> | <img src="docs/screenshots/settings.png" width="240" alt="Settings"> | <img src="docs/screenshots/tablet.png" width="240" alt="The board scaled up on a tablet"> |

*Screenshots use demo mode; all stop names are made up.*


Sister project: [DoorBoard Hamburg](https://github.com/biostatisticalmachinelearning/DoorBoard-Hamburg), live hvv departures on an iPhone or Android Home Screen via a free Cloudflare relay.

## Features

- **Leave-in chips and greying.** Set how long the walk to each stop takes; buses you can't make are dimmed and the next catchable one says *"Leave in 4 min"*.
- **Last bus of the night.** DoorBoard learns each line's last and first trips from what it sees, tags the final bus **LAST**, and afterwards says *"No more tonight · first ~6:02a"*.
- **Advisories live on their card.** A card with a service advisory gets a red outline and a red ⓘ; tap it to read each advisory in its own bubble. NWS advisories and rain notices sit behind the weather card's ⓘ (orange and blue). Only serious things get a banner: NWS *Severe/Extreme* alerts (tsunami, evacuation, flash flood…) and unhealthy air.
- **Kind to the 511 API.** Refreshes every minute while the screen is on, and slows down automatically using the `RateLimit-Remaining` count 511 sends back; pauses after a refusal.
- **Fits any screen.** Scales to big phones and tablets, puts the status line beside a camera notch, dims in the morning and at night.
- **Nothing about you is built in.** No stops, station or location ship with the app. You configure them on the phone, they stay on the phone, and the weather location is stored rounded to about 1 km. Settings can be exported to a file and imported on a new install.

## What you need

- An Android phone or tablet running **Android 8.0 or newer**. No Google account or Play Store is needed. (Developed on a Galaxy A20e.)
- A free **511 API key** for bus and train times: request one at [511.org/open-data/token](https://511.org/open-data/token); it arrives by email. BART and weather need no key.
- Wi-Fi, a USB cable, and something to hold the phone by the door.

## Install

### Option A: download the app

1. On the phone, open the [latest release](../../releases/latest) and download `DoorBoard-<version>.apk`.
2. Open it and allow installing from your browser or file manager when Android asks.

### Option B: build it yourself (macOS shown)

```sh
brew install openjdk@17 android-commandlinetools
export JAVA_HOME=/opt/homebrew/opt/openjdk@17
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
sdkmanager "platform-tools" "platforms;android-35" "build-tools;35.0.0"

git clone https://github.com/biostatisticalmachinelearning/DoorBoard-SF.git
cd doorboard
./gradlew test installDebug      # phone connected with USB debugging on
```

Debug builds install as a separate app, **DoorBoard dev**. Android Studio works too: open the folder and press Run.

## Set up

On first launch DoorBoard walks you through it (or tap **Try demo mode first**):

1. **511 key** — paste it and tap **Save & test**.
2. **Stops** — pick the agency, type the stop number printed at the stop, tap **Look up**, and tick the lines you take. Two stops with the same name (both directions at a corner) share a card.
3. **BART** — pick your station, or skip.
4. **Weather location** — a street address, place, ZIP code, coordinates, or a pasted map link.

Change anything later by **long-pressing ⚙** in the top-right corner.

**For a door board:** set the screen lock to *None* and the screen timeout to about a minute, and make DoorBoard the home screen (press Home → DoorBoard → *Always*) so Home always returns to it.

## Privacy

- Your 511 key, stops and location are stored only on the device, are excluded from Android backups, and are never logged.
- A street address is sent once to the US Census geocoder to find its coordinates and is not stored; the location is kept rounded to two decimals (~1 km).
- Network requests go only to the data providers below. There are no analytics, ads or crash reporters.
- Exported settings files are plain JSON; the 511 key is left out unless you tick *include 511 key*. Keep exports private: they list your stops.

## Data sources

| Data | Provider | Key |
|---|---|---|
| Real-time and scheduled departures, service alerts | [511 SF Bay](https://511.org/open-data) (60 requests per hour per key) | Yours, free |
| BART departures and advisories | [BART API](https://api.bart.gov/docs/overview/index.aspx) | BART's public key (built in) |
| Forecast, air quality, geocoding | [Open-Meteo](https://open-meteo.com) (free for non-commercial use, CC BY 4.0) | None |
| Weather alerts | [US National Weather Service](https://www.weather.gov/documentation/services-web-api) | None |
| Street address lookup | [US Census Geocoder](https://geocoding.geo.census.gov/) | None |

DoorBoard is not affiliated with or endorsed by any of these providers. Please follow each provider's terms.

## Development

- `core/` is plain Kotlin (parsers, pacing, weather and alert rules) with fast unit tests; `app/` is the Android app (Jetpack Compose).
- `./gradlew test` runs everything. Parsers are tested against real API responses saved under `core/src/test/resources/fixtures/` (public locations only). Live API checks run only with `DOORBOARD_LIVE_TESTS=1` and `SF511_API_KEY` set.
- [`SPEC.md`](SPEC.md) describes the behaviour in detail, including what we measured about 511's rate limiting; [`BACKLOG.md`](BACKLOG.md) lists known issues and ideas.
- Please keep personal data out of the repository: no real home stops, coordinates, keys or exported settings in code, tests or screenshots.

## License

[PolyForm Noncommercial 1.0.0](LICENSE): free to use, modify and share for personal and other noncommercial purposes. For commercial use, please open an issue to ask.
