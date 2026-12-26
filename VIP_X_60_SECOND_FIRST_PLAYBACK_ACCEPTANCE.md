# VIP X — 60-second first-playback acceptance

## Goal

The first playback milestone is deliberately small: one valid, user-authorized video stream must open, render video output to the visible Live Grid preview, and keep rendering for 60 continuous seconds.

This is a playback acceptance gate, not a promise that every URL or protected service can be opened.

## Runtime signal

The Live Grid exposes two different signals:

- **Playback readiness:** 100% only while Media3 reports `STATE_READY`, `isPlaying == true`, and no player error.
- **60-second video continuity:** based on the Media3 video decoder's `renderedOutputBufferCount`, sampled while the grid output surface is attached and the preview is visible. The counter is refreshed with `ensureUpdated()`.

The continuity timer begins when rendered output buffers start increasing. It resets when playback stops, the grid output is detached/hidden, no video decoder counter is available, or the rendered-output count does not increase for more than 1.5 seconds. The UI displays an elapsed-seconds counter from **0/60 seconds** to **60/60 seconds**, alongside the progress bar. The pass label is shown only when the counter reaches 60/60 and the percentage reaches 100. The counter is reset to 0/60 whenever continuity is broken.

Media3 documents `renderedOutputBufferCount` as the number of rendered output buffers. This is stronger evidence than `STATE_READY` alone, but it is still a renderer/decoder signal; it does not prove that a human visually inspected the panel or that every frame was perceptually correct.

## Manual acceptance procedure

1. Install a locally built APK on a physical Android phone.
2. Open VIP X and enter one known-good HTTPS video URL that the tester is authorized to use.
3. For Widevine content, provide the service's valid license URL and provider-issued Authorization value. Do not attempt to bypass DRM or extract credentials.
4. Keep the Live Grid visible with the stream's preview surface attached.
5. Confirm that the playback status changes from loading to playing and that the 60-second video-continuity indicator begins advancing.
6. Leave the preview visible and uninterrupted until the on-screen counter explicitly reads **60/60 seconds** and the status says **اجتاز • 60/60 ثانية**. A percentage alone is not the acceptance record.
7. Record device model, Android version, stream type (clear/HLS/DASH/Widevine), elapsed time to first rendered output, continuity result, and any player error code.
8. Repeat after a deliberate network interruption to verify that the continuity timer resets and the retry path remains available.

## Pass / fail

**Pass:** the preview receives rendered video output and the continuity indicator reaches 100% (60 seconds) without a gap longer than 1.5 seconds, with no terminal player error.

**Fail:** the app crashes, no rendered video output is counted, the timer repeatedly resets, a terminal playback/decoder/DRM error occurs, or the 60-second threshold is not reached.

Audio-only sources do not pass this video acceptance gate. A successful clear stream does not prove Widevine playback. One stream passing does not prove four-stream stability.

## Current validation status

- Source implementation merged into `feature/vipx-live-grid`; follow-up UI improvement exposes an explicit elapsed-seconds counter.
- Android compilation and automated tests: **not yet executed**.
- Physical-device 60-second playback: **not yet executed**.
- Provider-authorized Widevine acceptance: **not yet executed**.
- No cloud build or CI run is initiated under the repository's current baseline restrictions.

## API reference

- Media3 ExoPlayer exposes `getVideoDecoderCounters()`: https://developer.android.com/reference/androidx/media3/exoplayer/ExoPlayer
- Media3 DecoderCounters defines `renderedOutputBufferCount` as rendered output buffers and requires `ensureUpdated()` before reading counters across threads: https://developer.android.com/reference/androidx/media3/exoplayer/DecoderCounters
