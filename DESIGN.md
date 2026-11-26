# Atlas TV design system

Atlas TV has two connected surfaces, a dark TV interface operated with a remote and a light browser interface for managing playlists. Both use system typography, restrained colour, compact controls, and explicit state feedback.

## TV palette

| Role | Colour |
| --- | --- |
| Background | `#0D0E12` |
| Surface | `#18191F` |
| Raised surface | `#22232A` |
| Divider | `#2E2F37` |
| Primary text | `#F4F4F7` |
| Secondary text | `#9597A4` |
| Accent | `#D5E0F8` |

These values are defined in `app/src/main/java/ma/atlas/tv/Ui.java`. Focused rows use a light background and dark text. Selected rows use a raised surface. Focus and selection represent different states.

## Layout and typography

- Use Android system sans-serif text. Medium weight carries headings and important labels.
- Groups occupy the left column, channels the middle, and the preview with programme details the right.
- The playlist name appears in the header with Search, Playlists, and Settings actions at the top right.
- Both lists extend through the available screen height. Keep contextual help to one line at the bottom right.
- Header actions use a 32 dp visible face and an 18 dp icon inside a 48 dp target.
- Channel rows are 58 dp high and group rows 43 dp high before margins. Text must remain usable with increased system font size.
- Rounded surfaces group related content. Preserve density and remote readability when changing spacing.

## Home and on-demand

Home uses a full-bleed coastal wallpaper, a large light-weight wordmark, and three translucent destinations aligned above the bottom safe area. Playlist switching and setup use smaller controls in the header. A bright outline and cool tint distinguish remote focus, with the same short scale response used in Live TV.

Movies and TV Shows use a deep charcoal-teal canvas, full-bleed backdrops with scrims, and a title spotlight that follows remote focus. Keep Play or View episodes above the first poster shelf. Shelves follow provider categories and mark focus with a bright outline. Use portrait key art when a provider has no wide backdrop, and a quiet placeholder when it has no image. The episodes screen retains the show artwork and synopsis above an episode list with a season filter.

## Interaction and loading

D-pad focus moves immediately and clamps at list boundaries. Holding arrows advances one row per repeat. Channel keys page within lists and change channels in full screen.

Focus updates browsing context. OK selects playback. A confirmed preview remains visible while focus moves. A second OK on the same channel opens full screen. Group movement has explicit save and cancel actions.

During startup, a centered spinner and label sit over a dimmed app, with a light blur on supported Android versions. During a stream stall, keep the last video frame visible and show a compact corner indicator. Move it above the playback bar while controls are visible.

Choice dialogs use a dimmed backdrop, compact rounded panels, and a focus outline that remains distinct from the checkmark for a selected value. Keep choice lists and forms scrollable within the panel. Keep the heading and actions visible.

OK on a text field opens the Atlas keyboard. Show the insertion point while the remote is on a key. Done applies the edit, and Back cancels it. Offer the system keyboard for other layouts and input methods.

Use immediate feedback for frequent remote input. Respect the system animation setting. Avoid transitions that delay focus movement or interrupt video.

## Browser manager

The stylesheet is `app/src/main/assets/manager/manager.css`. It uses a white content area, `#F5F5F7` supporting surfaces, `#1D1D1F` text, and `#0066CC` actions. Use system fonts, readable forms, visible keyboard focus, and at least 44 px interaction targets.

The playlist sidebar becomes a compact chooser on narrow screens. Tables, source forms, selection actions, and save controls must fit narrow viewports and long group names. Group changes remain drafts until Save changes. Keep import progress and recoverable errors visible while other work continues.

## Icons and assets

Most icons are drawn by the app. Settings uses the outlined Material gear, with its bundled Apache-2.0 notice. Demo screenshots use synthetic library data and public sample video. See docs/REFERENCES.md for credits.
