# Testing and validation

## Build checks

```sh
./scripts/build.sh
```

This runs the unit tests, Android lint, and debug APK assembly. The unit suite covers playlist parsing, channel identity, group organisation, favourites/history, pairing sessions, and stream metadata formatting. Reports are generated under `app/build/`.

## Google TV instrumentation

Use a separate emulator for automated checks. The test script clears Atlas TV’s data on the selected emulator.

```sh
ANDROID_SERIAL=emulator-5556 ./scripts/test-tv.sh
```

Python 3 and ADB must be on PATH, and port 8765 must be available on the development host. Synthetic M3U, Xtream, and XMLTV fixtures are served on loopback and reached through Android’s emulator host alias, `10.0.2.2`. Public HLS playback checks require internet access.

The suite covers remote navigation, held arrows, list boundaries, paging, preview/full-screen controls, track selectors, encrypted persistence, legacy migration, multiple playlists, background imports, retry, group revision conflicts, and the paired HTTP manager. It generates screenshots in `artifacts/` using fixture or demo data.

## macOS remote

```sh
./scripts/test-remote.sh
```

This compiles the native remote, verifies button commands against a fake ADB executable, checks long OK and emulator-only targeting, and renders its view. It requires the macOS development prerequisites described in the README.

## Recorded scope

The 0.6.0 build passed 21 unit tests and the 18-test Google TV instrumentation suite. The Home flow covers remote navigation, artwork shelves, movie and episode playback, season selection, playlist switching, and playlist setup. The visible artwork and layout use synthetic source data during verification.

The development baseline passed 21 unit tests and 17 instrumentation tests on a Google TV API 34 ARM64 emulator. Focused follow-up checks verified persistent preview playback across groups and toolbar navigation. Controlled stream tests verified last-frame retention during a stall in preview and full screen, resumption when data returned, and reconnect after temporary HTTP failure. Full-screen controls and browsing checks also passed on that build.

Native layouts have been inspected at default and 1.3 text scale. The browser manager has been checked at desktop, tablet, and phone widths, including source imports, group moves, unsaved drafts, and recoverable errors.

These are recorded development checks, not a compatibility guarantee for every provider or device. Hardware codecs, HDR, audio/subtitle formats, provider authentication, live-window behaviour, memory usage, and slow or interrupted connections need validation on target hardware. Existing screenshots can represent earlier builds. Regenerate them when reviewing visual changes and use synthetic sources in screenshots or bug reports.
