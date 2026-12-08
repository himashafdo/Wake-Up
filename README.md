# Wake Me

An offline GPS alarm that wakes you before your stop on Sri Lankan trains. Put the phone in your pocket and sleep.

## Features

- **Fully offline.** GPS only, and the app doesn't request internet access at all.
- **All Sri Lankan lines.** 355 stations on 10 lines (Main, Kandy & Matale, Coastal, Puttalam, Kelani Valley, Northern, Mannar, Batticaloa, Trincomalee, Mihintale), built from OpenStreetMap.
- **Two ways to wake:** *N minutes before* (from the train's live speed) or *N stations before*. It always rings if you're within 600 m.
- **Distance along the track**, not straight-line distance, so the ETA stays right on winding hill-country sections.
- **Live trip screen:** a big ETA, a train moving along a track bar, and the next station.
- **Lock-screen alarm:** alarm volume and vibration, slide to stop so you can't dismiss it half asleep.
- **Saved trips** you start with one tap, plus the nearest station auto-detected as "From".
- **Survives being killed.** The trip is saved, and the app offers to resume.
- **Battery-aware:** GPS every 30 s when far away, every 2 s close to the wake point.

## Build

1. Open in Android Studio and let Gradle sync.
2. Run on a real phone (emulator GPS is fake). Minimum Android 8.0 (API 26).

## Project layout

```
core/       Pure Kotlin, unit-tested: geometry, network model, TripEngine
data/       Loads assets/rail.json; persists active and saved trips
tracking/   Foreground location service, alarm sound and vibration, shared state
ui/         Compose screens: home, station picker, trip, alarm
tools/      Script that builds rail.json from OpenStreetMap
```

## Updating station data

1. Run `tools/overpass_query.txt` on https://overpass-turbo.eu → Export → raw OSM data.
2. `python3 tools/build_rail.py export.json app/src/main/assets/rail.json`

Line definitions (the "via" stations) are in `ROUTES` in the script.

## Tips

- On Xiaomi, Oppo, Vivo, Samsung and similar phones, turn off battery optimisation for Wake Me so tracking isn't killed.
- Allow "full-screen notifications" when asked so the alarm shows over the lock screen.

## Licence

Code: MIT. Station and track data © OpenStreetMap contributors, ODbL.
