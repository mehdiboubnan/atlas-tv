# Atlas TV

An open-source player for Google TV and Android TV. Watch live channels, browse movies and TV shows, and manage playlists from the TV or a computer.

![Atlas TV Home with the demo playlist](docs/screenshots/atlas-home.png)

Atlas TV plays live channels from M3U and Xtream playlists. Movies and TV Shows use the on-demand catalogue supplied by an Xtream playlist. It includes a demo using public sample video and fictional programme information. Supply your own playlist to watch your channels.

## Features

- Groups, channel list, preview, and current/next programme information on one screen.
- A TV home screen with Live TV, TV Shows, Movies, and playlist actions.
- On-demand artwork shelves with category filters, title search, seasons, and episode playback.
- Multiple playlists with separate favourites, recently watched channels, group names, visibility, and ordering.
- Move one group or several groups together with a TV remote or the browser manager.
- M3U and Xtream live TV imports, with XMLTV and gzipped programme guides.
- HLS, MPEG-DASH, and other formats supported by AndroidX Media3 and the device’s decoders.
- Full-screen controls for channel switching, favourites, audio, subtitles, playback, and stream details.
- A local browser manager hosted by the TV, with pairing and background imports.
- A Google TV emulator launcher and an optional native macOS remote.

## Build and install

Atlas TV requires Android 8 or later. To build from source, install JDK 27, Android SDK Platform 35, and Android SDK Build-Tools 36.0.0. The build also works with JDK 17. Android Studio’s SDK Manager can install the Android components.

Set `JAVA_HOME` and `ANDROID_HOME` for your machine. Alternatively, put `sdk.dir=/path/to/android-sdk` in an ignored `local.properties` file.

```sh
export JAVA_HOME=/path/to/jdk-27
export ANDROID_HOME=/path/to/android-sdk
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"
./scripts/build.sh
```

Run these commands from the repository root. The build script creates a development signing key in `.local/`, runs unit tests and Android lint, and writes `dist/Atlas-TV-0.6.0.apk` and `dist/SHA256SUMS`. These outputs are generated locally. Gradle and the Android Gradle Plugin are pinned in the repository, and the wrapper checks the Gradle distribution checksum.

The helper scripts require Bash, JDK tools on PATH, and `shasum`. They are intended for macOS and Linux. For Android Studio or a direct Gradle build, first run the build script to create the local development signing key.

Transfer the APK to the TV and install it with a file manager, or use ADB. Enable debugging on the TV and use the connection details it displays. The pairing and connection ports may differ.

```sh
adb pair TV_IP:PAIRING_PORT  # If the TV requires wireless pairing
adb connect TV_IP:DEBUG_PORT
adb -s TV_IP:DEBUG_PORT install -r dist/Atlas-TV-0.6.0.apk
```

Keep the same signing key when building updates for an existing installation. Android requires matching signatures to update an app in place. Public APK distributions should use a separately managed release key. Signing keys and APKs are excluded from Git.

## Add a playlist

1. Open Atlas TV and choose **Add playlist** from Home.
2. Choose **Enter on TV** or **Add from computer**.
3. Enter an M3U URL or an Xtream server address and credentials. Add an XMLTV URL if needed. M3U guide attributes and the Xtream XMLTV endpoint are detected automatically.
4. Choose **Live TV** and highlight a channel to see its programme details. Press **OK** to preview it, then **OK** again on that channel for full screen.

Once selected, the preview keeps playing while you browse other groups, channels, and toolbar actions. Selecting another channel changes the preview. If the connection stalls, the last frame stays visible with a small loading indicator. The player allows a larger buffer before resuming and retries temporary network failures. Playback quality also depends on the provider, connection, stream, and device.

## Movies and TV Shows

Open either section from Home. Browse provider categories with the remote or narrow the catalogue with **Search** and the category selector. The spotlight follows the focused title. Press **OK** to play the movie or open a show's episodes. The seasons menu lets you change seasons before choosing an episode.

Atlas TV saves each on-demand catalogue on the device. Repeat visits use the saved catalogue, and older catalogues refresh in the background.

On-demand playback uses the same player as Live TV and adds thirty-second seek controls when the stream supports seeking. The active playlist is visible on Home, where **Playlists** switches sources and **Add playlist** opens setup. **Try demo** is available on Home before adding a playlist.

## Remote controls

![Live TV browser with the demo playlist](docs/screenshots/atlas-live.png)

| Action | Control |
| --- | --- |
| Browse | D-pad |
| Move between groups, channels, and preview | Left / Right |
| Preview a highlighted channel | OK |
| Open the preview full screen | OK again on the same channel, or OK on the preview |
| Return to the channel list | Back from full screen |
| Show full-screen controls | OK, a D-pad arrow, Menu, Info, or a tap on the picture |
| Channel options | Hold OK on a channel |
| Group options and reordering | Hold OK on a provider group |
| Save or cancel a group move | OK to save, Back to cancel |
| Switch or add playlists | Playlists icon at the top right |
| Search the current group | Search icon at the top right |
| Show a truncated group’s full name | Info while the group is focused |
| General settings | Settings icon at the top right |
| Page through a focused list | Channel Up / Down, when available |
| Switch channels in full screen | Channel Up / Down, when available |
| Pause or resume | Media Play/Pause or the full-screen bar |

The full-screen bar includes favourites, channel switching, play/pause, audio, subtitles, and retry. Available stream details include resolution, frame rate, codecs, bitrate, HDR information, audio channels, and language. Estimated frame rates are marked with ≈. Track choices and reported details depend on the stream.

All channels, Favourites, and Recently watched remain at the top of the group list. History records a channel after five seconds of continuous playback and keeps the latest 80 unique channels.

## Manage from a computer

![Playlist management in a desktop browser using sample data](docs/screenshots/atlas-manager-web.png)

1. Choose **Playlists → Add playlist → Add from computer** on the TV. Existing playlists can also be managed through **Playlist options → Manage from computer**.
2. Open the address shown on the TV in a browser on the same local network.
3. Enter the six-digit pairing code. Choose **Keep sharing** on the TV to return to browsing.
4. Add or edit playlists, track imports, and organise groups. Use **Watch on TV** to activate a playlist. Group changes apply with **Save changes**.
5. Choose **Stop sharing** when finished. Sharing also stops when Atlas TV leaves the foreground.

Imports run on the TV, so the browser remains available for other work. Closing the browser does not cancel an import. Interrupted jobs resume when the app next starts.

The manager uses HTTP on port 8097 and paired browser sessions. Use a trusted local network. Saved source URLs and credentials are omitted from browser responses, and blank fields preserve saved values when editing. The manager is available while Atlas TV is open.

## Privacy and connectivity

Playlists, source settings, and preferences are encrypted in the app’s private storage using Android Keystore. Android backup is disabled. Atlas TV has no cloud account, analytics, or developer-operated service.

The app connects to configured playlist, guide, logo, and stream hosts. The demo contacts a public sample-stream host. HTTP sources are supported. Prefer HTTPS when the provider offers it. Source URLs may appear in Android diagnostic logs, so redact credentials before sharing logs or screenshots.

VPN routing and DNS are configured outside Atlas TV. If using a VPN with per-app routing, include the package `ma.atlas.tv` in the tunnel’s app selection.

## Try the Google TV emulator

Install the Android emulator, platform-tools, Command-line Tools (latest), and a Google TV API 34 system image for the host architecture. The image package is `system-images;android-34;google-tv;arm64-v8a` on Apple Silicon or `system-images;android-34;google-tv;x86_64` on an x86-64 host.

```sh
./scripts/run-emulator.sh
```

The launcher creates or reuses an `AtlasTV` virtual device and installs the local APK. It uses port 5556, with serial `emulator-5556`. Android’s standard AVD environment variables control the profile location. Use `--demo` to switch to the sample playlist.

On macOS, the launcher also opens Atlas Remote, a native window with clickable remote buttons and keyboard support. It requires macOS 13 or later, Apple Command Line Tools with Swift 6, and Python 3. To open it separately, run `./scripts/run-remote.sh`. Its generated app and compiler cache stay in `.local/`.

When sharing is enabled in the emulator, open `http://localhost:8097` on the development computer. The launcher forwards that port. For an emulator launched manually, run `adb -s EMULATOR_SERIAL forward tcp:8097 tcp:8097` first.

## Development and limitations

The app supports live TV and Xtream on-demand catalogues. M3U import covers live channels. Catch-up, recording, Stalker portals, DRM licence flows, cloud sync, and a timeline guide are outside the current feature set. Guide data is held in memory and refreshed when a playlist opens or is refreshed. Logos use Android’s supported bitmap formats. Codec, HDR, and track support depend on device decoders and the provider.

Start with the contributor guide for tests and development workflows. The architecture, playback behaviour, validation scope, and third-party notices are documented separately.

- [Contributing](CONTRIBUTING.md)
- [Architecture](docs/DESIGN.md)
- [Playback](docs/PLAYBACK.md)
- [Testing and validation](docs/VALIDATION.md)
- [Dependencies and credits](docs/REFERENCES.md)

## License

Atlas TV’s original code and documentation are licensed under MIT. Third-party components and sample media retain their own licences. See [LICENSE](LICENSE) and [dependencies and credits](docs/REFERENCES.md).
