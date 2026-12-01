# Time Attack Remote — separate Android companion

This is an experimental **standalone Android app** in a new `timeattack` module.
It installs with application ID `nl.dartspen.timeattack.remote` next to **Darts Snap Quick Play**, without changing or accessing its recordings. The old app on `main` is unchanged.

## Usage

1. Install the Time Attack APK. Open **Time Attack Remote**.
2. Allow **Display over other apps**, then enable **Time Attack Remote** under Android **Accessibility** settings. Grant notification permission for a reliable STOP control.
3. Press **OPEN FLOATING REMOTE**, then open Darts Club.
4. Press **● RECORD**. Tap the desired spot or swipe the desired path in the full-screen recorder; lift your finger to save it. A top-right CANCEL button cancels. This gesture belongs only to the companion app.
5. Set **Base delay** (250–5000 ms, increments of 50) and **Random** (±0–1000 ms, increments of 25).
6. Tap **▶ TEST 1×** to send the gesture once. Tap **▶ PLAY** to replay it repeatedly until **■ STOP** or 100 successful sends.
7. For emergency stop, use **STOP REMOTE** in the permanent Android notification or **STOP / REMOVE REMOTE** in the app.

Example: 650 ms base ±150 ms variation chooses a new uniform random pause from **500 to 800 ms** after each completed gesture. It does *not* randomly perturb recorded coordinates or swipe duration. Original point timing is approximated with Android `continueStroke` for timestamped swipes.

## Scope and limitations

- The app **does not inspect the game screen, detect when darts are ready, choose targets, handle checkouts, detect end of a game, or find another opponent**. PLAY repeats exactly one user-recorded tap or swipe; if the game changes screens, it may tap the wrong UI.
- The companion needs no screen capture permission, internet access, or game account access.
- Screen orientation and dimensions must remain similar to those used when recording. Re-record after rotation, folding, or major UI layout changes.
- The floating remote temporarily stops intercepting touches during replay; it can be stopped from its Android notification. STOP prevents further gestures but an already-dispatched gesture may finish.
- Play stops automatically after 100 sends as a safety limit. You can manually restart another batch.
- Android `AccessibilityService.dispatchGesture` requires enabling the service in Settings. The game may react differently from a real finger.
- Use only where allowed by the game's tournament and fair-play rules.
- The APK is debug-signed; do **not** rely on a GitHub build-cache key as a permanent, secret production-signing identity.

## Build

On the `timeattack-companion-demo` branch, GitHub Actions' **Build Time Attack Remote** workflow runs:

```bash
gradle --no-daemon :timeattack:assembleDebug
```

The output is `timeattack/build/outputs/apk/debug/timeattack-debug.apk` in the workflow artifact.

This is not a Darts Club screen automation engine; it is a simple, user-started repeat-gesture timer with randomized pauses.
