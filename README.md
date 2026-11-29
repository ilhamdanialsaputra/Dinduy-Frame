# Dinduy Frame

A mobile video and motion-graphics editor for Android, built to feel alive under one thumb. Written in Kotlin with Jetpack Compose.

> **Status: first complete draft, never compiled.** This repository was written without access to a compiler or an Android SDK.
> Expect a handful of compile errors on the first build. Read **BUILD_NOTES.md** (section "Known risks") before you start.

## Build

Open the folder in Android Studio (JDK 17), or push it to GitHub. The workflow in `.github/workflows/build.yml` runs the unit tests, then builds a debug and a release APK and uploads both. If the build fails, the log prints only the `e:` compile errors so you can fix them quickly.

There is no `gradlew` / wrapper jar in the repo (same as Dinduy Notes: CI uses `gradle/actions/setup-gradle` with Gradle 8.11.1). Android Studio will offer to use the version in `gradle/wrapper/gradle-wrapper.properties`.

### Signing (same pattern as Dinduy Notes)

The keystore is **not** stored in the repo. CI reads four GitHub secrets: `KEYSTORE_B64`, `KS_PASS`, `KS_ALIAS`, `KEY_PASS`. Create the keystore once with `scripts/generate-keystore.sh` (or `.bat` on Windows) and add the printed values as secrets. Debug and release builds are signed with that same key when the secrets exist, so any APK can update any other. Without secrets, debug uses Android's debug key and release is unsigned.

## Libraries (versions in `gradle/libs.versions.toml`)

| Library | Version |
|---|---|
| Android Gradle Plugin | 8.10.1 |
| Kotlin | 2.1.21 |
| Compose BOM (Material 3 1.4.x) | 2025.09.00 |
| Activity Compose | 1.10.1 |
| Lifecycle | 2.8.7 |
| kotlinx.serialization | 1.7.3 |
| kotlinx.coroutines | 1.9.0 |
| Media3 (transformer, effect, common, exoplayer) | 1.8.0 |
| AndroidX graphics-shapes | 1.0.1 |
| Core splashscreen / dynamicanimation / exifinterface | 1.0.1 / 1.0.0 / 1.3.7 |

minSdk 26, compileSdk and targetSdk 36, package `app.dinduy.frame`.

## Modules

`core-model` (pure Kotlin: project model, animation, undo, codec) · `core-engine` (rendering, decoding, audio, export, storage) · `core-ui` (theme, Expressive components, all strings) · `feature-timeline` · `feature-editor` · `feature-projects` · `app`.

## Features in this draft

Layers (video, image, GIF, audio, text, shape, nested groups, adjustment) with reorder, lock, hide, solo, duplicate, multi-select, parenting · transform with gestures, scrubbable numbers, sliders and typed values · Motion points (keyframes) with auto-keying, live Motion style grid, bezier and spring editors, hold · Compose-Canvas timeline with zoom to single frames, trim, split, ripple delete, snapping with haptics, markers, Motion rows · audio with waveforms, fades, speed with pitch preserved, voice-over, extract audio · blend modes, fill, stroke, gradients, text styling, effects · speed, reverse, loop, freeze frame · autosave with atomic writes, backups, version history, crash and kill recovery · export to MP4 (H.264/HEVC), GIF, PNG, PNG sequence, audio, with a foreground service · Record Motion, Thumb Dial, Smart Suggestions, Quick Animate, onion skin and motion path, hold-to-peek timeline, onboarding tour, example projects.

Not included: masking, pen tool, motion blur, SVG import (the "if capacity allows" list).
