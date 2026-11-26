# Atlas TV product scope

<!-- impeccable:product-schema 1 -->

## Platform

android

A native Google TV and Android TV application with a browser manager served by the TV itself. The optional macOS remote supports emulator development.

## Users and purpose

People who use their own live TV playlists and want to browse, watch, and organise channels with a remote. Playlist management is available both on the TV and from a computer on the same local network.

Atlas TV is an open-source player for live TV, movies, and TV shows. It combines channel groups, a channel list, a persistent preview, and programme information in one screen. Its demo uses public sample media and fictional programme listings.

## Operating context

- Home opens Live TV, TV Shows, or Movies and provides playlist switching and setup.
- Movies and TV Shows browse the active Xtream catalogue by category and title. Shows open into seasons and episodes.
- D-pad navigation is the primary input. Channel keys, media keys, Menu, Info, and touch are supported where available.
- Focusing groups updates the channel list. Highlighting a channel updates its programme details. OK confirms a preview, and a second OK on that channel opens full screen.
- A confirmed preview keeps playing across subsequent browsing. Selecting another channel changes playback.
- Startup loads the saved playlist in the background behind a centered loading overlay.
- Sharing starts explicitly, uses a pairing code, and stops when the app leaves the foreground or sharing is stopped.
- Source imports are queued on the TV and can recover when the app restarts.
- Development uses synthetic fixtures and separate emulator data. Tests must use an emulator and must not reset a physical TV’s library.

## Capabilities and constraints

- M3U and Xtream live TV sources, with XMLTV and gzipped guides.
- Multiple playlists with independent favourites, history, group names, ordering, and visibility.
- Stable movement of one group or several selected groups, with save and cancel.
- Full-screen playback controls, audio and subtitle selection, and measured stream details.
- One active Media3 player. Temporary stalls retain the last frame and show a compact status indicator. Recoverable failures have a bounded reconnect budget.
- Source settings and library state use encrypted private storage. Source URLs and credentials are omitted from manager responses.
- Android 8 or later. Stream and codec support depend on the device and source.
- Catch-up, recording, Stalker portals, DRM licence flows, cloud sync, and a timeline guide are outside current scope.

## Product principles

1. Make focus, selection, and playback state clear to a remote user.
2. Keep confirmed playback stable while browsing.
3. Preserve organisation across source refreshes and playlist switches.
4. Keep computer management responsive during background work.
5. Report available programme and stream information accurately, including explicit estimates.

## Design and accessibility

The TV uses a dark interface with legible system typography and clear focus feedback. The browser manager uses a light palette and native browser controls. Preserve system Back behaviour, readable text scaling, accessible names, and available audio/subtitle controls. DESIGN.md records the visual rules and docs/DESIGN.md records the architecture.

## Validation

Unit tests and emulator tests cover provider parsing, persistent preferences, remote navigation, playback, and the local manager. Synthetic fixtures and demo playback establish the documented test scope. Compatibility with a particular provider, device, codec, or network requires separate testing. See docs/VALIDATION.md.
