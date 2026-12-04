# Time Attack Companion — separate APK

This **independent Android application** lives in the `timeattack` module.
It uses the application ID `nl.dartspen.timeattack` and **does not modify**
the finished Darts Snap Quick Play app or access its saved swipes.

## Purpose

Record **one tap or one swipe** on the game screen and replay it on explicit
user request with a configurable **delay** and **random timing variation**.
This is a user-operated timing tool, **not** screen recognition, matchmaking,
target selection, or automatic championship score handling.

Controls:
- Choose the **base delay** from 100–4,000 ms (in 25 ms steps).
- Choose **random variation** from 0–50% around that base delay.
- Choose **1, 3, 6, 9, 12, 30 or 60** replays (default 3).
- In Darts Club, tap the floating panel's **REC**, then perform a swipe or tap
  once. The capture overlay intentionally consumes this one physical action;
  it is **not** sent into the game.
- Tap floating **PLAY** to start; the first action and each subsequent one
  wait for an independent uniformly randomized delay.
- **STOP** cancels future actions; the currently dispatched Android gesture
  may still finish. The notification also exposes a STOP control.
- The recording remains in this companion app's private preferences until
  replaced. A saved swipe's movement timing is approximated using continued
  Accessibility gestures; pure tap recordings are supported too.
- After switching orientation, record again. The app deliberately refuses to
  replay at the wrong orientation.

For example, **600 ms** and **±20%** gives a uniform integer delay between
**480–720 ms**, independently chosen before **every** repetition.

## Install / permission steps

1. Install the standalone APK; no original app uninstall is needed.
2. Open it and grant **Display over other apps** permission.
3. Enable **Time Attack Companion** in Android **Accessibility** settings,
   reviewing Android's permission warning.
4. Choose delay, randomization, and repetition count. Tap **SHOW FLOATING CONTROL**.
5. Switch to Darts Club. Record one intended on-screen tap/swipe via **REC**.
6. Press **PLAY** to replay it, or **STOP** to cancel upcoming repetitions.

Only use it where the game's rules permit automation. For a competitive
championship, check its fair-play rules before automating actions.

**Limits:** No game image, state, score or opponent recognition. Delays are
approximate because Android may schedule gestures later than requested. The
floating overlay is hidden during each synthetic touch to prevent accidental
interception. A single started gesture cannot always be interrupted instantly.

## Build

In this branch GitHub Actions runs `:timeattack:assembleDebug` and publishes
`app-timeattack-debug.apk` as a workflow artifact.

Debug signing reuses a generated key through GitHub Actions cache. Cache expiry
or rebuilding outside this workflow may change the signing key and prevent an
in-place update; never uninstall an app with valuable saved data just to get
around an Android signing error. For stable releases use a secured signing key.
