# Dependencies and credits

Atlas TV’s original source and documentation use the [MIT license](../LICENSE). Third-party components and sample media retain their own terms.

## Runtime components

| Component | Version | License | Use |
| --- | --- | --- | --- |
| AndroidX Media3 | 1.6.1 | Apache-2.0 | Player, HLS, DASH, and player UI |
| AndroidX RecyclerView | 1.4.0 | Apache-2.0 | Channel and group lists |
| NanoHTTPD | 2.3.1 | BSD-3-Clause | Local HTTP manager |
| Material Icons outlined settings gear | Bundled vector | Apache-2.0 | Settings action |

The bundled NanoHTTPD and Material Icons notices are in `app/src/main/assets/licenses/`. Preserve these when redistributing. Gradle resolves transitive dependencies. Use `./gradlew :app:dependencies` to inspect the resolved graph for a build. JUnit and AndroidX Test are used by the tests.

- [Media3 source and license](https://github.com/androidx/media)
- [AndroidX source and licenses](https://android.googlesource.com/platform/frameworks/support/)
- [NanoHTTPD 2.3.1](https://github.com/NanoHttpd/nanohttpd/tree/nanohttpd-project-2.3.1)
- [Material Icons](https://github.com/google/material-design-icons)

## Home wallpaper

The original coastal wallpaper in `app/src/main/res/drawable-nodpi/atlas_coast.jpg` was generated for Atlas TV with OpenAI ImageGen. It is an invented landscape.

## Sample media

The demo fetches the public [Mux HLS test stream](https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8) at runtime. Its Big Buck Bunny footage is credited to the Blender Foundation / Peach open movie project. The on-demand demo includes a resized frame from the same film, credited in `app/src/main/assets/licenses/big-buck-bunny.txt`. Demo channel names and programme entries are fictional. Documentation screenshots show the demo or synthetic provider fixtures.

See the [Big Buck Bunny project](https://peach.blender.org/) for media credits and licensing. The project’s MIT license applies to Atlas TV’s original work. Media and dependency licenses continue to apply to their respective content.

## Development references

[OpenTV](https://github.com/opentvproject/opentv) and [Fred TV Mobile](https://github.com/Fredolx/fred-tv-mobile) were reviewed as architecture references. Their GPL-3.0 and AGPL-3.0 implementations were not incorporated into Atlas TV. Atlas TV implements its own layout, provider parsing, encrypted library, and organisation logic.
