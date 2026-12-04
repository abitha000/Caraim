# CarAim — native Android carrom aiming overlay

CarAim is a local on-device Android prototype for analysing a carrom game screen and drawing aiming suggestions. It does not automate taps, inject input, inspect game memory, or modify the game client.

## Current build: 0.3.0

- Android MediaProjection capture with explicit user consent.
- Floating overlay and local frame analysis.
- OpenCV-based Hough circle candidate detection.
- Basic HSV colour classification into white, black, queen, or unknown candidates.
- Approximate board-region detection using image contours, with a fallback screen region.
- Heuristic striker selection near the lower baseline.
- Direct ghost-contact-point shot candidates.
- One-rail mirrored-pocket bank-shot candidates.
- Basic path obstruction checks and top-three recommendation ranking.
- Overlay path modes: all, direct, and bank; cycle recommended candidates.

## Important accuracy limitations

This is an early computer-vision and geometry implementation, not a production-accurate Carrom Pool solver. Screen layouts, board skins, shadows, highlights, perspective, striker placement, and game UI can cause false detections. Board detection currently uses an approximate rectangular contour rather than full perspective calibration. Pocket positions are estimated from the four board-region corners. The striker is heuristically selected near the lower baseline. Shot ranking is geometric; it does not yet model calibrated shot power, spin, restitution, friction, moving-coin dynamics, opponent-side orientation, or the exact in-game collision rules. Treat paths as experimental guides, not guaranteed shots.

## Next validation work

1. Test on actual Carrom Pool screenshots from supported phone resolutions and board themes.
2. Tune Hough circle radii, thresholds, and board bounds from real frames.
3. Add manual board-corner calibration and perspective correction.
4. Validate striker and coin classification, pocket centres, and shot paths against labelled screenshots.
5. Add calibrated physics and power recommendations after collecting measured game behaviour.

## Build

Pushes to `main` trigger the GitHub Actions workflow **Android debug APK**. Download the `caraim-debug-apk` artifact from the successful run.

## Permissions and privacy

CarAim needs Android's **Display over other apps** special access and explicit screen-capture approval. Captured frames are processed on-device and are not uploaded by this prototype. Android may stop capture when the user ends the session or revokes permission.
