# Architecture

Atlas TV uses Java 17, Android Views, RecyclerView, and AndroidX Media3. The browser manager is plain HTML, CSS, and JavaScript served by NanoHTTPD inside the TV process. It requires no hosted backend.

## TV application

| Component | Responsibility |
| --- | --- |
| `AtlasHome` | Entry points for Live TV, TV Shows, Movies, and playlists |
| `OnDemand` | Xtream film, series, and episode data and playback addresses |
| `DemandBrowser` / `DemandShelves` | Spotlight, remote artwork browsing, search, category and season filters |
| `MainActivity` | TV layout, remote focus, menus, activity lifecycle, and playback coordination |
| `Ui` | Typography, colours, surfaces, focus feedback, and canvas icons |
| `PlaylistParser` | Streaming extended-M3U parsing, attributes, headers, relative URLs, and catalogue limits |
| `Repository` | M3U/Xtream import, XMLTV parsing, encrypted index, atomic catalogue generations, and per-playlist preferences |
| `LibraryState` | Favourites, bounded history, aliases, hidden groups, and stable group movement |
| `PlaylistImports` | Sequential background imports, encrypted queue, status, retry, and restart recovery |
| `StreamInfo` / `FrameRateTracker` | Available stream details and an explicitly approximate FPS fallback |
| `LogoLoader` | Bounded download and bitmap caches with recycled-row protection |

Saved catalogue loading and guide fetching run on separate workers. A playlist commits only after its catalogue is parsed successfully. Failed refreshes preserve the saved catalogue, and guide failures allow channels to remain playable. Legacy single-source installations migrate to the playlist index.

The preview and full-screen view share one player surface. Browsing changes programme details without changing the confirmed stream. The player is released when the activity stops and restarted when viewing resumes. See [playback behaviour](PLAYBACK.md).

The on-demand browser keeps a bounded, app-private disk snapshot per Xtream source and section. Cached titles load on a worker and remain available while a snapshot older than six hours refreshes in the background. The refresh streams directly to a temporary file and replaces the snapshot only after a successful download. Pausing on a Movies or TV Shows tile on Home can start the same load ahead of opening it. Episode details load when the user opens a show.

## Local browser manager

`ManagerServer` serves the bundled assets and validates requests. `ManagerAuth` supplies pairing and short-lived browser sessions. `ManagerLibrary` serializes changes onto the TV activity’s thread and coordinates repository operations.

Source imports return a job immediately. The application owns the download lifetime. Jobs persist in encrypted storage and recover after a process restart. Group edits and source mutations are coordinated with remote actions, and revision checks prevent a stale browser draft from overwriting newer group changes.

A browser’s selected playlist is independent of the playlist playing on the TV. Watch on TV activates it. Group changes are drafts until saved. Source URLs and credentials are omitted from browser responses, and blank edit fields preserve saved values.

The server uses local HTTP on port 8097. Sharing begins explicitly and stops when Atlas TV leaves the foreground. See the [README](../README.md) for pairing and operation.

## Visual rules

[DESIGN.md](../DESIGN.md) defines the TV and browser palettes, typography, layout, focus feedback, and loading states. Match those rules when adding controls or screens.
