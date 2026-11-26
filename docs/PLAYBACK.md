# Playback and remote navigation

## Browsing and confirmation

Highlighting a group updates its channels. OK or Right enters that channel list. Highlighting a channel updates its programme details. The first OK selects its preview, and a second OK on that channel opens full screen.

A confirmed preview stays visible with sound while focus moves through groups, channel lists, or toolbar actions. Selecting another channel changes the stream. Switching playlists clears the previous playlist’s playback context.

Each held-arrow repeat advances focus by one row. Channel navigation stops at the first and last item. Channel Up and Down page through whichever list has focus. In full screen, those keys switch one channel at a time.

## Full-screen controls

OK, D-pad, Menu, Info, or a tap on the picture reveals the playback bar. The first key reveals the bar, and the next activates a focused control. Channels returns to the browser. The bar includes previous/next channel, favourites, play/pause, audio, subtitles, and retry.

Audio and subtitle controls use the tracks exposed by Media3. Unavailable options are dimmed. Available stream details include resolution, frame rate, codec, bitrate, HDR, audio channels, sample rate, and language. Estimated FPS is marked with ≈.

The controls hide after five seconds without input, stay visible while paused or after an unrecovered error, and remain usable during track selection. System Back returns to the browser.

## Movies and episodes

The same player opens movies and episodes in full screen. Back returns to the selected title or episode list. Seekable streams expose thirty-second back and forward actions. On-demand playback uses the source's movie or episode stream and is separate from live channel history.

## Buffering and recovery

Initial connection uses a status message until a picture is available. After the first rendered frame, buffering keeps that frame visible with a compact corner spinner. The indicator moves to the top right when playback controls occupy the bottom. It clears when playback is ready.

The player retains Media3’s buffer limits and initial playback threshold, with a four-second target before resuming after a rebuffer. This can increase recovery time in exchange for more buffered media before resuming. The available buffer also depends on the live window, source, and device memory.

Media3 handles load retries. Atlas adds up to two reconnects for temporary connection failures, timeouts, HTTP 408/server errors, and falling behind the live window. These reconnects wait one and three seconds and seek to the default playback position, which can skip forward on a live stream. Thirty seconds of continuous playback resets that budget. Changing channels or leaving the app cancels a pending reconnect.

An unrecovered error keeps a compact interruption message and exposes manual retry. Codec errors, invalid sources, and access failures require user action. Buffering and recovery behaviour depend on the provider, stream, device, and network.

## Implementation

`MainActivity.java` coordinates the player and stream status. `PlaybackControls.java` implements the transport bar. The preview and full-screen view share one decoder and preserve the confirmed channel across browsing.
