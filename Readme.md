# Wake Me

An offline GPS-based alarm that wakes you up before your stop on Sri Lankan train routes. Phone in your pocket — the app vibrates and alarms when you're near your destination.

## Why

Existing apps are flaky, don't handle Sri Lankan routes well, and die without a data connection. Wake Me works fully offline using just GPS.

## Features

- 100% offline — no data connection needed
- Full Coastal Line (Maradana → Matara) plus Main and Puttalam line stations
- Searchable station list
- Adjustable wake distance (0.1 km to 5 km before stop)
- Foreground service survives screen-off with phone in pocket
- Alarm with sound + vibration, one-tap dismiss
- Subtle animated train UI

## Tech

- Kotlin, Android (min SDK 24, target 36)
- FusedLocationProviderClient for GPS
- Foreground service for background tracking
- No third-party location/maps APIs — fully offline

## Building

1. Clone this repo
2. Open in Android Studio
3. Let Gradle sync
4. Run on a physical device (emulator GPS is fake)

Background location permission must be set to "Allow all the time" for the alarm to work with the screen off.

## Roadmap

- Camera-based landmark recognition as GPS backup
- Accelerometer auto-start when train begins moving
- Multi-stop alarms
- Full Main Line hill country stations

## License

MIT