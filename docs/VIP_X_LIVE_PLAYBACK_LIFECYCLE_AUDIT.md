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


### 8. Grid, floating, and full-screen ownership handoff review

The current ownership paths were traced across `MultiStreamPlaybackService`, `FloatingStreamsOverlayService`, `LiveGridActivity`, and the Compose `StreamPreview`:

- Grid attachment registers the view and binds the service-owned player only while the grid is visible and no non-grid view owns that stream.
- Floating overlay creation first detaches any previous overlay views, then attaches new PlayerViews to the existing players. Closing/rebuilding the overlay detaches those views and attempts to restore the grid surface.
- Full-screen attachment uses the same service-owned player and records a full-screen owner. The stream is excluded from the floating-preview URL list. Detaching full-screen removes that owner and attempts to restore a visible grid surface.
- Activity stop marks the grid hidden and clears grid player bindings; activity start marks it visible and restores a grid output where no floating/full-screen owner blocks it.
- Stop All and terminal stream removal detach registered views before releasing the player.

No second ExoPlayer is created by the inspected overlay/full-screen attachment methods. This is a source observation, not runtime proof of a single decoder or uninterrupted stream.

#### Remaining edge cases / no change made

1. `surfaceLifecycleListeners` is keyed by PlayerView, while each listener closes over the URL supplied at first registration. Current Compose grid items are keyed by stream URL and overlay/full-screen code creates fresh views, so no concrete URL-reuse path was found in the inspected call sites. If a future caller reuses one PlayerView for a different URL without unregistering it, its callbacks could reevaluate the old URL. Keep this invariant explicit or change the registry to store/update the current URL before introducing view reuse.
2. The overlay rebuild sequence temporarily detaches old views before attaching replacements. This can briefly set `playWhenReady=false` for a muted stream until the replacement view is attached and laid out. The lifecycle listeners are intended to restart it after attachment/layout; only a device run can establish whether this handoff causes a visible interruption.
3. Full-screen handoff spans Activity lifecycle and Compose disposal ordering. Source paths restore the grid only when the grid is visible and no non-grid owner remains; this needs repeated open/close testing on device.
4. A view's registration and its actual WindowManager attachment are separate events. The listener callback updates playback state but does not itself rebind a player. Current attach methods perform the binding, while lifecycle callbacks only reevaluate whether the bound view is eligible. Do not assume a detached view will be rebound solely because it later reattaches.

#### Notification and service lifecycle clarification

The app-owned notification is posted with `NotificationManager.notify`; it does not itself call `startForeground`. The service extends Media3 `MediaSessionService`, which has its own session/foreground-notification lifecycle. The code also starts the service after adding a player and cancels the app-owned notification when the final player is removed. Therefore, two notification surfaces may coexist, but the source alone does not prove their exact presentation or duplication behavior on supported Android versions.

The Arabic app-owned “إيقاف الكل” action and the MediaSession STOP command have different scopes: the app notification stops all streams, while the MediaSession callback stops only the current session target. Preserve that distinction unless the product behavior is deliberately redesigned and tested. The acceptance checklist now covers notification count, both stop actions, target changes, and starting a new stream after an empty state.

No source behavior was changed in this section. The review did not justify deleting either notification path or changing stop-command scope without device evidence.


### 9. Full-screen activity teardown and MediaSession command scope

The inspected `PlayerActivity` creates its PlayerView before binding the service, attaches that view to the existing service player after the binder arrives, and detaches it in `onDestroy`. The activity removes its temporary Authorization value from the launch Intent during creation and clears the in-memory field during teardown. It does not construct a second ExoPlayer.

The MediaSession STOP callback is intentionally narrower than the app notification action: it stops the current MediaSession target stream, whereas `ACTION_STOP_ALL` calls `stopAll()`. The target is reassigned to the selected audible stream when valid, otherwise the first remaining stream. This behavior is internally consistent in the inspected source; it should not be silently changed to “stop all” because that would alter the platform media-control contract.

One lifecycle caveat remains: full-screen ownership is registered only after the service connection callback runs. Until then, the floating overlay's stream-change refresh can still include that URL. Once full-screen attachment completes, the service's URL filter excludes it and the overlay refresh should remove its duplicate surface. This is a short handoff race worth exercising with the overlay already open while entering full-screen. Source review cannot establish whether the transient surface swap is visually seamless.

### 10. Foreground and notification lifecycle: source conclusions

The service is a Media3 `MediaSessionService`. It creates a MediaSession when a player is added, calls `startService` for the playback service, and also posts a separate app notification with its own app-defined notification ID. The service does not directly call `startForeground` in the inspected source; foreground playback notification behavior is delegated to Media3's `MediaSessionService` lifecycle. The application notification is independently posted/cancelled through `NotificationManager`.

This confirms two notification-producing paths in source, but not that two notifications will necessarily be visible simultaneously on every supported Android/Media3 version. The Media3 provider's runtime behavior, foreground promotion timing, notification permission behavior, and cancellation ordering must be observed on devices. Keep both actions and paths intact until that matrix is tested.

No source change was made: deleting the app notification risks losing its explicit “إيقاف الكل” action; deleting or bypassing the Media3 notification lifecycle risks breaking the foreground media-session contract.


### 11. Recovery path and protected-stream credential review

The source implements a bounded retry path for only two transient network error codes: connection failure and connection timeout. It schedules at most three retries with exponential delays from a one-second base. A later `STATE_READY` clears the retry counter and pending callback. DRM, authorization, malformed-media, and decoder errors do not enter this retry path. This is a deliberate and appropriately narrow boundary; broadening retries to protected-session or decoder failures could hide permanent errors and create repeated license requests.

On terminal failure, the service removes the failed player from the active map, updates the MediaSession target, clears audio selection if needed, detaches registered PlayerViews, notifies stream observers, and releases the player. On retry, it verifies that the map still points to the same failed player before preparing it again, which prevents a stale retry callback from reviving a replaced player. Stop and Stop All cancel pending retry callbacks before releasing players.

The AuthorizationVault source uses Android Keystore AES-GCM, URL-digest preference keys, URL-bound authenticated data, an eight-hour expiry, and CR/LF rejection with an 8192-character bound. Legacy 24-hour entries are converted to the remaining eight-hour lifetime rather than receiving a fresh eight hours. The vault's load/prune paths remove expired or malformed entries. This source review does not establish hardware-backed key storage on a particular device, nor does it prove provider acceptance of any Authorization value.

#### Remaining recovery cases for device acceptance

1. Force a transient network failure and verify no more than three retries occur, with no retry after a permanent DRM/Authorization/decoder error.
2. Stop a stream while its retry delay is pending; verify the stale callback cannot recreate playback.
3. Replace credentials for an existing protected URL while its prior player is active; verify the old player is detached/released before the new authorization is used.
4. Expire or invalidate a vault entry and verify the UI requests fresh credentials without logging or exposing the header.
5. Remove the currently selected audio stream during retry and verify audio focus, MediaSession target, and notification state converge to the remaining streams.
6. Stop All during retry and then add a new stream; verify the service/session/notification lifecycle restarts cleanly.

No retry, credential, notification, or player source behavior was changed in this section. These are documented source findings and acceptance tests, not claims of runtime validation.


### 12. Correction: retry limit is per uninterrupted error burst, not lifetime

A deeper read of the player listener reveals that `networkRetryCounts.remove(url)` runs whenever the player reaches `STATE_READY`. Therefore the three-attempt ceiling applies only until the next READY transition. If playback becomes READY and later encounters another connection failure, the counter starts from zero and another set of up to three retries is possible. The earlier description of "at most three retries" must not be interpreted as a lifetime or session-wide cap.

This behavior may be reasonable for a stream that repeatedly recovers and later suffers a new outage, but it does not protect against a provider/network that alternates briefly between READY and connection errors indefinitely. A future fix should define a deliberate policy (for example, reset the retry budget only after a measured stable-playback interval, and/or enforce a rolling retry budget) and must cancel any stability timer when a stream is removed, replaced, or the service is destroyed. Do not change the policy until that behavior is specified and covered by tests.

### 13. Distinguish aggregate player readiness from per-stream rendered-output continuity

The aggregate percentage at the top of the grid is computed from `STATE_READY` plus `isPlaying`. It is a player-readiness indicator only; it is not proof that a video frame is visible or that the stream passed 60 seconds. The UI now labels it `جاهزية مشغّلات البث` and explicitly tells the user to inspect the per-stream image-continuity indicator.

The per-stream `StreamPreview` already uses `VideoContinuityTracker`: it samples `videoDecoderCounters.renderedOutputBufferCount`, requires the player to be playing and `hasVisibleGridOutput(url)` to be true, and resets continuity when no new rendered output is observed for more than 1.5 seconds. This is stronger than READY/isPlaying alone, but it is a decoder-renderer output signal plus a visible-surface predicate, not proof that a human viewed the image or that every frame was correct.

### 14. Fix: do not count historical decoder frames as fresh output after surface visibility begins

The tracker previously treated its first sampled cumulative `renderedOutputBufferCount` as a newly rendered frame. That count may include output produced before the current grid surface became visible or before the tracker entered its current observation period. This could start the 60-second clock without observing a frame-count increase during the visible period.

The tracker now establishes a baseline on its first valid sample and after playback/surface visibility resets or decoder-counter rollback. It starts continuity only after a subsequent increase in rendered output count. This avoids crediting historical cumulative frames to a newly visible surface. The UI also explicitly separates aggregate player readiness from the per-stream 60-second continuity indicator.

Unit tests were updated to cover:
- A baseline sample with a non-zero historical frame count does not start continuity.
- 100% is reached only after 60 seconds from a later observed frame-count increase.
- Surface-hidden / playback-stopped resets require a fresh baseline before counting again.
- Long frame gaps, stale output, and renderer counter rollback restart continuity safely.

This remains a source-level correction. No Android unit tests, build, emulator, APK, or handset playback were run in this round. Decoder counter increments and surface behavior still require runtime validation on an actual device and a real authorized stream.
