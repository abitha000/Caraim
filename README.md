# Carrom AI

Native Android floating aiming-overlay prototype for Carrom Pool-style boards.

## Current scope

- Kotlin Android app with MediaProjection consent flow.
- Foreground screen-capture service.
- Separate transparent, non-touchable aiming overlay and touchable floating controls.
- On-device frame sampling and experimental board/coin candidate detection.
- Geometry-based guide rendering and adjustable controls.

## Important

This is an experimental prototype, not a validated Aim Carrom King/bitAIM replacement. Automatic coin classification, reliable board calibration, collision simulation and shot/power accuracy require testing against real game screenshots and device captures. It does not automate gameplay or inject touches.

## Build

Open in Android Studio or run `./gradlew assembleDebug`. GitHub Actions builds a debug APK on pushes to `main`.

## Permissions

The user must explicitly grant display-over-other-apps and screen-capture permissions. Screen capture stops when the user ends the session or Android revokes it.
