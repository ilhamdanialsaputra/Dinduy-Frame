# Build notes

## What was taken from Dinduy Notes
- Versions: AGP 8.10.1, Kotlin 2.1.21, Compose BOM 2025.09.00, Gradle 8.11.1 in CI, JDK 17, minSdk 26, compileSdk/targetSdk 36.
- Package pattern is `app.dinduy` (not `com.dinduy`), so Frame uses **`app.dinduy.frame`**.
- Workflow: setup-java 17, `gradle/actions/setup-gradle`, tag-must-equal-versionName check, keystore decoded from `KEYSTORE_B64`, rename APKs, upload artifact or create a GitHub Release. Dropped: the F-Droid metadata checks (Frame is not on F-Droid). Added: unit tests, debug + release in one run, compile-error-only log on failure.
- Signing code in `app/build.gradle.kts` is the Notes pattern (`KS_FILE`, `KS_PASS`, `KS_ALIAS`, `KEY_PASS`). Debug **and** release use the `ci` signingConfig when it exists.
- Bundled fonts (Google Sans Flex, Roboto Flex, Tinos, Reenie Beanie) are copied from Notes assets.
- Brand: Notes' Material baseline violet (#6750A4) is the seed; the app also supports dynamic color.

## Where this deviates from the Notes repo and the brief
1. **Signing**: your brief said Notes keeps its keystore in the repo. The actual Notes repo does not (`*.jks` is git-ignored, secrets are used). You decided to follow Notes, so Frame has no keystore in the repo. A real keystore was generated during development with `keytool` and then deliberately removed from the ZIP.
2. **Multi-module** instead of single module, and a version catalog (Notes has neither). No Gradle wrapper jar (could not be produced offline); CI uses `setup-gradle` like Notes.
3. **No experimental Material 3 Expressive composables.** Notes builds its own Expressive-style components on stable APIs; Frame does the same: shape morphing with `androidx.graphics:graphics-shapes` (`Morph.asCubics`), spring-only motion tokens (`FrameMotion`, values from the Expressive motion scheme), wavy progress, a morphing loading blob, connected toggle groups, a floating dock instead of `FloatingToolbar`, pill buttons instead of `ButtonGroup`/`SplitButton`. Reason: those APIs are `@ExperimentalMaterial3ExpressiveApi` and I could not verify their exact signatures without a compiler. They can be swapped in later one component at a time.
4. **Preview does not use CompositionPlayer/ExoPlayer.** Media3's compositor cannot do blend modes, skew, group isolation or text/shape layers, and "preview = export" needs one renderer. So frames are composed by one software `FrameRenderer` (Android Canvas) used by preview, GIF, PNG and video export. Video frames are decoded with `MediaExtractor` + `MediaCodec` (platform codecs, not a custom codec). **Media3 Transformer** does the MP4/audio encoding and muxing: a blank image item of the project length plus an `OverlayEffect` whose `BitmapOverlay` returns the composed frame for each timestamp, plus one mixed WAV audio item.
5. Group blend mode and effects are pushed down to children (no offscreen group isolation).
6. minSdk is 26, so there is no pre-API-26 icon fallback; the adaptive icon (with monochrome layer) is in `mipmap-anydpi-v26`.
7. Room is not used: the project list and projects are JSON files (simpler, atomic, easy to back up).

## Signing details
Secrets: `KEYSTORE_B64`, `KS_PASS`, `KS_ALIAS`, `KEY_PASS`. Create them with `scripts/generate-keystore.sh` (alias default `dinduyframe`, PKCS12, RSA 4096, valid about 27 years). Keep the `.jks` safe: losing it means users cannot update.

## Icon concept
A viewfinder (four white corners = the frame), a coral play triangle (motion) and a small amber diamond (the Motion point) leading into it, on a violet gradient. Flat, geometric, readable at 48 px, no text. Adaptive icon: background, foreground (inside the 66 dp safe zone) and a monochrome layer for themed icons, all VectorDrawable XML. The same geometry is drawn in code by `FrameLogo` (project list, onboarding, About, splash). Sources and a 512 px render are in `branding/`.

## Project file safety
`schemaVersion` in every file, stepwise migrations (`ProjectMigrations`), validation and auto-repair on load (`ProjectValidator`), atomic saves (temp file, fsync, rotate to `.bak`, rename), rolling versions (every 5 minutes, 15 kept), load falls back tmp, bak, versions. Media is copied into app storage and referenced as `pm://file`, so projects survive permission changes and can be duplicated or exported as `.dframe` zips. Uncaught exceptions write an emergency snapshot; an "open session" marker detects kills.

## Performance budget (targets, not measured)
Preview render under 16 ms at 540 px long side (low-end) or 1080 px (normal); timeline draw under 8 ms; no I/O, decoding or rendering on the main thread; bitmap pool 16 MB (low-end) or 48 MB; still-image cache 24/64 MB; at most 2/3 open video decoders; thumbnail cache 24 MB; clip audio cached on disk (400 MB cap). Low-end mode is detected automatically (RAM, cores, API level) and can be forced in Settings.

## Known risks (please read)
- **Never compiled.** Expect compile errors. Most likely places: Media3 export (`ProjectExporter`: `EditedMediaItemSequence.Builder`, `Composition.Builder`, `BitmapOverlay`, `ExportException.createForUnexpected`), graphics-shapes (`RoundedPolygon.star/circle/rectangle` imports, `Morph.asCubics`), Compose APIs in the large UI files, and nullable smart casts.
- Transformer behavior I could not verify: per-frame `BitmapOverlay` bitmaps (two bitmaps alternate so the texture re-uploads), overlay covering the frame exactly at the output size, image input with `setFrameRate`.
- Software rendering of 1080p video layers may not reach 60 fps on low-end phones; export speed depends on the device.
- Audio: pitch-preserving speed is an own WSOLA (`StreamingWsola`), quality is decent for speech and music at 0.5x to 2x and degrades at extremes.
- Reverse video plays decoded frames backwards by seeking; long reversed clips can be slow.
- Group "Ungroup" bakes the group's position, scale and rotation at its start time; animated group transforms lose their animation.
- Split children of a group may start before the group start after a split (they are clipped by the group).
- Lint and instrumented tests were not run. Unit tests exist for `core-model` (easing, interpolation, evaluator, split/trim/group/parenting, undo, codec, migrations, snapping, motion recording) and the GIF writer/parser. The GIF LZW algorithm was cross-checked with a Python port decoded by Pillow; the Kotlin tests themselves have not been run.
- Baseline profile is a hand-written rule list (`app/src/main/baseline-prof.txt`), not generated with Macrobenchmark.
- StrictMode is on in debug builds and may log violations from file I/O in Compose previews.

## Checklist before sending (all verified by script or by reading)
- Signing config matches the workflow: yes (Notes pattern, four secrets).
- Adaptive icon + monochrome referenced in `AndroidManifest.xml`: yes.
- Package name `app.dinduy.frame` everywhere: yes.
- No hardcoded UI strings: all UI text uses `R.string` (409 strings, all defined in `core-ui/.../strings.xml`, default English).
- R8 rules cover kotlinx.serialization, Media3, graphics-shapes.
- Every required feature is wired to UI except the "if capacity allows" list.
