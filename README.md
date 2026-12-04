# CarAim — Android aiming-overlay prototype

A native Kotlin Android prototype for a Carrom Pool-style aiming overlay.

## Included in this first prototype
- Explicit Android screen-capture consent using MediaProjection.
- Foreground capture service.
- Transparent, non-touchable full-screen guide overlay.
- Separate floating control panel to show/hide the guide, adjust its length, and close the session.
- GitHub Actions workflow to build a debug APK and upload it as an artifact.

## Not implemented yet
This is **not yet an automatic aiming assistant**. It does not detect the board, striker, coins or pockets; calculate collision paths; predict pockets; or calibrate shot power. The current line is a placeholder guide. These features need to be implemented and validated against real device captures before accuracy can be claimed.

## Build the APK
Every push to `main` triggers **Android debug APK** under the repository's **Actions** tab. When the run succeeds, open it and download the `caraim-debug-apk` artifact. You can also start the workflow manually with **Run workflow**.

## Install and use
Install the debug APK, open CarAim, grant **Display over other apps**, then tap **Start overlay** and approve Android's screen-capture prompt. Switch to the carrom game. Use the floating panel to adjust or hide the placeholder line. Tap **Close** or stop the foreground notification to end the session.

## Privacy and limitations
Screen frames are captured locally and are not uploaded by this prototype. It does not inject touches, automate shots, or modify the game. Android may stop screen capture when the user ends the session or the system revokes permission. This is a development build, not a Play Store release.


Build configuration updated to prefer a Maven mirror to reduce dependency-resolution failures caused by Maven Central rate limiting.
