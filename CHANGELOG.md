# Changelog

## 0.5.0

December 20, 2026. Version code 18.

- Add, edit, select, and delete named connections from the gear menu. The camera screen shows the selected name before you go live.
- Mobs remembers the last selection and keeps your existing destination on upgrade. Saved connections are encrypted on the device.
- Stream to a local RTMP server without authentication by entering the full publish URL and leaving the stream key blank. YouTube still requires a key.

## 0.4.3

December 19, 2026. Version code 17.

- Chat widgets receive their full overlay dimensions before the page loads.
- Mobs checks for enlarged WebView content during scene changes and requests a return to 100% scale without reloading chat. The reported dual-camera to single-camera transition still needs verification on the affected phone.

## 0.4.2

December 12, 2026. Version code 16.

- The preview opens in Fit mode at up to 1080p, without the dark gradient. Fill is still available. Moderate heat reduces the preview to 720p.
- Vivid adds more contrast and saturation, keeps neutral white balance and requests about −⅓ EV where supported. Natural stays unchanged.
- Resizing a chat overlay on a scene change discards images from its old size while the page stays live. Web overlays also keep 100% scale when a private display is unavailable.

## 0.4.1

December 12, 2026. Version code 15.

- Select Natural or Vivid in Camera controls or the scene editor. New sources start on Natural. Saved scenes keep Vivid until changed.
- Choose Smooth or Responsive autofocus per camera. Mobs falls back to other supported focus modes and retries persistent focus failures.
- Main front cameras can capture at 1080p in supported dual-camera configurations. Camera sampling uses higher precision when available.

## 0.4.0

November 21, 2026. Version code 14.

- Use **Camera controls → Video stabilization** to turn stabilization on or off during a broadcast. Each camera source saves its own setting. The scene editor also offers the toggle.
- Stabilization defaults on for the main camera, including in existing scenes. Preview and broadcast share the same camera feed. The inset camera keeps stabilization off to limit heat.
- Available stabilization modes depend on the phone. Physical shake reduction has yet to be measured on a handheld device.

## 0.3.0

November 17, 2026. Version code 13. Vivid camera color.

- Camera layers now use a vivid color grade, closer to iPhone video: a light contrast S-curve, vibrance that boosts muted colors more than saturated ones, a smaller boost for skin tones, and a slight warm shift. The grade runs in the camera shader, so preview and stream match. Text, images, color layers and web overlays keep their exact colors.
- The grade has not been reviewed on a physical phone camera. Emulator tests confirm the shader compiles and the compositor output is unchanged for non-camera sources.

## 0.2.4

November 15, 2026. Version code 12. Web overlay scaling fix candidate.

- Web overlays (Streamlabs and other chat widgets) now render at one CSS pixel per output pixel on a private 160 dpi display context, as OBS-style browser sources and IRL Pro do. Previously the WebView reported the phone's density (for example `devicePixelRatio` 2.625) and relied on an initial-zoom override of about 0.38 to compensate. If Chromium dropped that override, a widget laid out at roughly a third of its source width and drew about 2.6× too large, or drew small in the top-left corner.
- The initial zoom is now density-corrected, so a page starts at exactly 100%.
- The user-reported oversized Streamlabs chat on stream after updating to 0.2.3 has not been reproduced on an emulator, and this fix has not been verified on the reporting phone.

## 0.2.3

November 7, 2026. Version code 11. Includes the 0.2.3-dev2 through dev5 changes below.

- In two-camera scenes the smaller (inset) camera now captures at 15 fps with lighter processing: edge sharpening and stabilization are off. The main camera keeps 30 fps and drives output cadence, so the stream stays at 30 fps, including scenes where the rear camera is the inset.
- Moderate heat no longer freezes the inset immediately. The inset first drops to 10 fps with noise reduction off, and is paused if moderate heat lasts a full minute. Severe heat still pauses it at once.

## 0.2.3-dev5

November 5, 2026. Overheating fix candidate, version code 10.

- At moderate heat, two-camera scenes pause the smaller (inset) camera. Its layer shows a frozen last frame labelled "Camera paused to cool the phone", and only the main camera keeps running. The inset returns after five continuous minutes of normal heat mode.
- Moderate heat no longer drops camera/output cadence to 15 fps. Severe heat still limits video to 15 fps, suspends preview and stops the stream after one minute.
- Evidence: the dev4 run halved cadence at moderate heat and still heated 4.2 C in 15 minutes, the same as the dev2 run at 30 fps. The October 27 run used mostly one camera at the same 1080p30/10 Mbps with chat and held 37.7–38.6 C at light heat for 33 minutes. Every two-camera run kept climbing past 43 C.

## 0.2.3-dev4

November 4, 2026. Diagnostics follow-up, version code 9. Supersedes dev3 for the next phone run.

- Keep filtered app text logging active until streaming stops. Preserve the initial segment and two rolling recent segments, with a 1.5 MiB cap per session log and explicit flood-suppression counts.
- Add a similarly bounded context file with device/build and camera capabilities, thread CPU counters every ten seconds, network type, system brightness setting, display mode, GPU identity, and scene/thermal/connection changes. Each session gets fresh metadata.
- Export all context and rotated log segments through the existing diagnostics action. Redact HTTP widget URLs and stream keys; omit source names and contents, SSIDs, IPs and location.
- Surface text-logging failures in recording status. Retain dev3 camera/preview workload changes and its 15 fps moderate-heat limit.

App logging cannot measure GPU/ISP power, separate WebView-process CPU, private thermal sensors or receiver audio/video sync. Further investigation may still need targeted evidence; one run is not guaranteed to prove the cause.

## 0.2.3-dev3

November 4, 2026. Local testing candidate, version code 8.

- Apply the 15 fps camera/compositor/encoder limit at moderate heat. The November 4 run spent over 17 minutes at moderate heat with both cameras near 30 fps before reaching severe heat at 24m36s. This deliberately reduces motion smoothness earlier.
- Size camera capture for its visible, center-cropped scene bounds using advertised sizes, retaining the previous aspect ratio and maximum size. Reconfigure when an enlarged source needs more pixels. Check concurrent combinations and fall back to the original sizes when a smaller pair is rejected.
- Cap preview buffers at 720p while preserving display aspect and full-size touch coordinates. Encoded output stays 1920×1080. Skip blending for fully opaque camera layers.
- Export actual input sizes, requested camera FPS ranges, compositor cadence and submission times, retained browser-document count, cumulative app-process CPU time, and app version for the entire session. Existing diagnostic columns remain in place.
- Retain chat documents across scene cuts and thermal changes. No scene or destination migration is required.

This candidate is not verified to solve the OnePlus overheating. The user cannot connect the phone; sustained on-phone temperature and received audio/video still require a new diagnostic run. The full-quality 1080p30 thermal gate remains unchanged and still rejects runs with reduced cadence or severe heat.

## 0.2.3-dev2

November 3, 2026. Local testing candidate, version code 7.

- Cap normal browser snapshots at 15 fps and moderate-heat snapshots at 10 fps. Camera and output cadence remain 30 fps until severe heat.
- Keep web overlay documents and live chat across all scene cuts, including hidden intervals and thermal mode changes. Hidden widgets stop bitmap capture and GPU uploads. Cameras and static textures absent from the active scene are released. This replaces the first candidate's five-second browser expiry at the user's request.
- Schedule browser callbacks near capture deadlines and run camera watchdog/statistics timers once per second instead of at video cadence.
- Prefer a supported camera range capped at or below the thermal target before using a variable range that permits 30 fps.
- Handle browser renderer failure as an overlay error so the app can survive and recreate the widget on refresh.
- Redact stream keys from transport failure text before exposing it in UI state.

Physical OnePlus 15 temperature, dual-camera endurance, and receiver playback still need matched phone runs. Reduced browser work is not a measured whole-phone power saving.

## 0.2.2

October 30, 2026.

- Add automatic heat management. Moderate heat reduces browser snapshots to 15 fps and caps encoder bitrate at 6 Mbps. Severe heat suspends and dims preview, limits video to 15 fps and browser snapshots to 5 fps, caps bitrate at 4 Mbps, and requests lower camera cadence where supported.
- Stop cleanly at critical heat or after one continuous minute at severe heat. Require 30 continuous seconds at light heat or below before restoring normal operation. A stopped stream requires an explicit restart.
- Reuse unchanged browser overlays instead of redrawing and uploading them at full cadence. Keep JavaScript updates, animation, scene persistence and borrowed-buffer lifetime covered by regressions.
- Disable packet-by-packet RTMP logging. Export heat mode, runtime cadence limits, actual browser upload rate and payload size, and active browser document count in session CSVs.
- Include private crash reports and Android process-exit history in shared diagnostics. Omit exception messages and raw native traces to protect stream keys and widget links; prepare exports off the main thread.

### Installation

Download `mobs-v0.2.2.apk`, the optimized installable APK. Android 10 or newer is required. Version code is 5. The signing certificate matches v0.2.1 and earlier testing releases, supporting in-place upgrades. This remains a testing release.

### Known limits

- Heat protection deliberately reduces smoothness and bitrate, and can stop a broadcast. Saved scenes, picture dimensions and audio settings are retained. The editor explains active limits and provides a Stop control while preview is suspended.
- Sustained temperature improvement, physical-camera cadence and receiver audio/video sync through thermal transitions still require matched tests on the target phone. The policy thresholds are initial application limits, not measured device acceptance.
- Browser capture uses a software WebView. Animated widgets can still be expensive; off-scene documents retain JavaScript and live connections.

### Validation

- 88 JVM tests, all 33 API 37 emulator regressions, and 10 Python performance-checker tests passed.
- Debug, release, optimized installable, and benchmark test APKs built successfully.
- Debug and release lint passed with zero errors and 17 warnings each.
- APK signature, alignment, application ID, minimum SDK and version metadata verified. Signing certificate matches v0.2.1.
- Physical-phone thermal and endurance acceptance has not been established for this patch.

## 0.2.1

October 27, 2026.

- Preserve camera proportions with a centered crop when resizing scene sources or applying rotation and mirroring, fixing stretched camera insets.
- Keep browser widget documents and chat history alive across scene cuts, duplicated sources, visibility changes, and resizing. Explicit refresh still reloads widgets.
- Capture browser overlays at their output resolution and target the stream's 30 fps cadence. Reuse one bitmap and GPU texture storage; pause snapshots while a widget is off scene.
- Add camera transform, browser buffer lifetime, capture cadence, and scene persistence regressions.

### Installation

Download `mobs-v0.2.1.apk`, the optimized installable APK. It uses the same local Android testing key as previous releases for in-place upgrades. Android 10 or newer is required. This is a testing release.

### Known limits

- Browser capture uses a software WebView on the main thread. Higher resolution and cadence increase work; complex widgets, multiple simultaneous pages, and sustained camera/encoder performance still need physical-phone validation.
- Off-scene browser documents retain their live connections and JavaScript until an explicit refresh or preview shutdown.
- Physical-device camera quality, zoom cadence, and streaming endurance remain unverified.

### Validation

- All 72 JVM tests, 28 API 37 emulator regressions, and 10 Python performance-checker tests passed.
- Debug, release, optimized installable, and benchmark test APKs built successfully.
- Debug and release lint passed with zero errors and 15 warnings each.
- APK signature, alignment, application ID, minimum SDK, and version metadata verified. The signing certificate matches v0.2.0.
- Physical-device quality and sustained performance have not been validated for this patch.

## 0.2.0

October 25, 2026.

- Pinch the live preview to zoom continuously across the camera's supported range. Zoom applies to preview and broadcast, with the final value saved when the gesture ends.
- Automatic exposure, white balance, continuous video autofocus where supported, and FAST noise reduction, edge processing, tone mapping, and color-fringe correction. Unsupported controls retain the camera template defaults.
- New regressions for Android pinch events, cancellation, zoom limits, stale callbacks, 10,000 gesture updates without intermediate disk writes, and advertised camera processing modes.
- New opt-in physical-phone diagnostics for rear, front, and concurrent-camera zoom cadence, output stalls, and camera-reported zoom.

### Installation

Download `mobs-v0.2.0.apk`, the optimized APK of approximately 4 MB. It uses the same local Android testing key as v0.1 for in-place upgrades. Android 10 or newer is required. This is a testing release.

### Known limits

- Pinch controls the first visible camera source. In dual-camera mode, pinch starts at 1× or above; choose ultrawide with the lens buttons, which may restart both cameras.
- Optical lens changes and perceived smoothness depend on the phone. Some zoom levels use digital crop.
- Physical zoom cadence, color quality, and streaming endurance remain unverified. Camera mode tests and emulator tests do not establish visual quality or hardware performance.

### Validation

- 72 JVM tests and 10 Python performance-checker tests passed.
- All 17 emulator regressions passed on API 37, including pinch events and camera processing.
- Debug, release, and optimized installable APKs built successfully; debug and release lint passed with no errors.
- APK signature, alignment, application ID, minimum SDK, and version metadata verified.
- Physical zoom-performance diagnostics are included but have not run on a phone.

## 0.1

October 24, 2026.

First testing release of Mobs, a native Android streaming studio.

- Full-screen landscape preview with floating controls, fit/fill preview modes, accessible icon labels, and scene switching.
- Saved scene drafts with cameras, text, owned images, color layers, and transparent HTTPS chat/web widgets. Move, resize, reorder, hide, lock, and adjust source opacity before applying changes to output.
- Front and rear camera sources, concurrent capture on supported phones, lens/zoom presets, optional mirroring, and saved rotation correction per camera.
- Hardware-confirmed zoom selection, staged optical transitions, and a bounded concurrent-camera restart for ultrawide recovery. Refresh reloads scenes and rebuilds active sources without stopping audio or transport.
- RTMPS streaming with an encrypted destination, mute controls, reconnects, adaptive bitrate, thermal protection, preview-off mode, and redacted session logs.
- Scene persistence migrations, compositor and camera lifecycle regressions, performance budgets, benchmark tooling, and the existing IRL Pro research handoff.

### Installation

The installable local APK uses the existing Android debug signing key to preserve upgrade compatibility with earlier test builds. This is a local testing release, not an app-store-signed production build. Minimum Android version is Android 10.

### Known limits

- Android does not guarantee the full optical zoom range during concurrent front/rear capture. If ultrawide is refused after recovery, use a single rear-camera scene.
- Camera controls provide per-source rotation correction for devices needing calibration. Changes affect preview and stream together.
- Output is fixed at 1920×1080, 30 fps. Physical-device endurance, power, and full streaming acceptance remain open.
- YouTube sign-in, native chat, and goal sources are not included. HTTPS browser widgets can supply scene chat overlays.

### Validation

- 68 Android unit tests, 12 emulator tests, and 10 performance-gate tests passed.
- Debug, release, app benchmark, and benchmark test APKs built successfully.
- Debug and release lint completed with no errors.
- APK signature, alignment, application ID, minimum SDK, and version metadata verified.
