# VIP X — Live Playback Lifecycle Audit (source-only)

Date: 2026-12-28
Base: `feature/vipx-live-grid` at `6716578f056b92037d453deca8a6af0486be2b67`
Status: source review only; no Android build, instrumentation, emulator, APK, or handset test was run.

## Scope preserved

This audit continues the current Live Grid line without replacing prior work:
- one service-owned Media3 player per configured stream (maximum four);
- shared player ownership across grid, floating preview, and full-screen view;
- provider-authorized Widevine configuration and AuthorizationVault;
- bounded transient-network retry behavior;
- rendered-frame / visible-surface 60-second acceptance gate;
- MediaSession controls restored in PR #35.

No DRM bypass, credential extraction, main-branch merge, or release claim is introduced.

## Source findings

### 1. Visible-output and playback-lifecycle predicates are not identical

`hasVisibleGridOutput(url)` requires the grid to be visible, the exact service-owned player to remain attached to the PlayerView, non-zero view dimensions, VISIBLE state, and non-zero alpha.

The general `updatePlaybackState(url)` predicate currently checks only player identity, VISIBLE state, and alpha for any registered view. It does not check attachment or non-zero dimensions. This is a source-level inconsistency: a stale/detached or zero-sized registered view could keep a muted player marked as presentation-active. Before changing this predicate, the AndroidView attach/update ordering must be handled so a newly created view is not paused permanently before its first attached update.

Recommended next change: centralize the definition of an active presentation surface and update it on attach, detach, grid visibility, full-screen ownership, and overlay lifecycle transitions. Keep the 60-second gate stricter than mere playback readiness.

### 2. MediaSession notification ownership needs a single explicit policy

PR #35 changes the service base class to Media3 `MediaSessionService`, creates/releases a MediaSession as players appear/disappear, and restores the platform STOP command. The same service still manually posts an app notification through `NotificationManager.notify(NOTIFICATION_ID, buildNotification())`.

The source therefore has two notification mechanisms in play: Media3's MediaSessionService notification lifecycle and the app-owned notification. Source inspection alone cannot establish whether both are visible on every Android/Media3 version or whether one supersedes the other. Do not remove either path without confirming the intended UX and Media3 notification-provider behavior.

Recommended next change: explicitly document and implement one notification ownership strategy while preserving the Arabic “إيقاف الكل” action and media-button STOP behavior. Verify that stopping the last stream clears both the session and notification and that adding a later stream can restart foreground playback cleanly.

### 3. Session target changes are centralized, but lifecycle edges remain acceptance items

`updateMediaSessionTarget()` selects the currently audible stream when it still exists, otherwise the first remaining player, and releases the session when no players remain. It is called on stream creation, audio selection, stop, terminal failure, and teardown.

Keep regression coverage for:
- selected stream removed while other streams remain;
- selected stream fails terminally;
- audio focus loss clears selection and updates the session target;
- STOP media-button action stops the session's current target;
- Stop All releases the session and all players;
- a new stream after an empty state creates a fresh session.

### 4. Retry behavior is bounded but requires runtime acceptance

Only network connection failed/timeout errors enter the retry path, with three attempts and exponential delays. DRM, decoder, malformed-media, and other terminal errors follow the failure path. Retry reuses the same ExoPlayer instance.

This is intentionally bounded. Do not expand retries to authorization, DRM, decoder, or malformed-media failures. Real network interruption/recovery and terminal failure remain unverified on a physical device.

### 5. Existing acceptance documents correctly distinguish source coverage from device proof

`VIP_X_LIVE_GRID_SPEC.md` and `VIP_X_LIVE_GRID_DEVICE_ACCEPTANCE.md` correctly state that source review and decoder-only tests do not prove live HLS/DASH playback, Widevine license exchange, overlay lifecycle, or four-stream performance. Keep that distinction.

## Next source-only work sequence

1. Define a single active-surface predicate with safe attach/update timing.
2. Audit MediaSessionService and app notification ownership; preserve Stop All and STOP controls.
3. Add focused JVM tests for pure lifecycle/target-selection policy where possible, but do not run Android tests or trigger CI under the current instruction.
4. Update device acceptance checklist with explicit MediaSession notification and service restart cases.
5. Only after source review is complete, prepare one release candidate. No APK should be created as an intermediate artifact.

## Verification statement

This document records source observations and next actions only. It does not claim a build passed, tests passed, a stream rendered, Widevine worked, or 60 seconds of playback were achieved.


### 6. The aggregate operational percentage is not a video-output acceptance metric

The screen-level `overallOperationalPercent` counts each configured stream as 100 only when its player has no error, is in `STATE_READY`, and reports `isPlaying`. It does not include rendered-frame counters, visible PlayerView attachment/layout, or the per-stream 60-second continuity tracker. The per-stream tracker separately samples rendered output-buffer counts and `hasVisibleGridOutput`, so the UI already has a stronger signal at card level.

This means the aggregate percentage can read 100% while one or more cards have not yet demonstrated visible, continuous video. Keep the aggregate label explicitly as decoder/playback operation (not “video verified”), and treat the per-stream 60-second continuity result as the acceptance gate. A later UI change may expose an aggregate “verified streams” count, but it must be derived from the continuity trackers rather than reusing READY/isPlaying.

No code change was made for this finding in this audit pass; changing the display contract without checking all existing labels and tests could misrepresent current behavior.


### 7. Surface lifecycle predicate hardened on the audit branch

The audit branch now aligns the general playback-surface predicate with the visible-grid requirements: a view must still reference the exact service-owned player, be attached to a window, have non-zero measured width and height, be VISIBLE, and have non-zero alpha. To avoid the attach-order deadlock identified above, the service registers per-PlayerView attach-state and layout listeners. Playback state is reevaluated when the view attaches, detaches, or receives a new layout, rather than relying only on the initial Compose registration callback. Listener registrations are removed when the view is detached from service ownership or when all views are torn down.

This is a source-level correction only. It has not been compiled or exercised on Android in this pass. In particular, verify on-device that Compose AndroidView creation, overlay ownership handoff, full-screen transitions, and reattachment after Activity stop all trigger the intended state changes without a black preview or an unintended paused player. The 60-second rendered-frame acceptance remains mandatory.
