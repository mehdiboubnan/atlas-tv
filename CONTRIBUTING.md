# Contributing to Atlas TV

Follow the README’s build prerequisites, then build with `./scripts/build.sh`. The TV app is Java with Android Views. The manager is plain HTML, CSS, and JavaScript bundled in the APK. The optional emulator remote is Swift and AppKit.

## Changes

Keep changes focused and describe the problem and resulting behaviour. Follow the existing code style and the visual rules in DESIGN.md. Include checks appropriate to the affected code. Remote navigation, preview continuity, saved libraries, and background imports are central behaviours to preserve.

Run the unit tests and lint through the build script. For TV behaviour, use the emulator workflow in docs/VALIDATION.md. Its test script clears the selected emulator’s app data. Use synthetic playlists and keep development tests separate from libraries used for viewing.

## Bug reports

Include the app version, Android version, device model, reproduction steps, and expected behaviour. For playback issues, include the source format and available codec details. A small synthetic reproducer is preferable to a private provider URL.

Remove credentials, source URLs containing tokens, pairing codes, personal addresses, and identifying device information from logs and screenshots before sharing. Android and Media3 diagnostic output may include source URLs.

## Licensing

Contributions to Atlas TV’s original code and documentation are provided under the project’s MIT license. Preserve third-party notices and include the source and license for any new dependency or asset.
