# Time Attack Mini 1.4 — Experimental Auto Board

The existing saved tap/swipe, editor, timing, randomisation, Unlimited mode,
and always-visible STOP are unchanged. This beta adds **opt-in visual
compensation** for the *shrinking and rotating board* shown in the 63-second
Time Attack recording. The original source recording is never overwritten.

## Why this change was needed

The supplied recording shows the visual dartboard contracting from about
265 px to 155 px in radius while rotating at approximately 2 degrees per
second. The replay counter kept advancing quickly, but the same fixed swipe
resulted in a growing number of low-scoring darts as the game moved its board.
Making the delay faster does not compensate for this changing geometry.

## Testing

1. Install the version 1.4 Mini APK **over Mini 1.3**, without uninstalling.
2. Open Settings → Accessibility and re-enable **Time Attack Mini** if Android
   requests access again: 1.4 adds *on-device screenshot capability* for
   detecting the board. No screenshots are saved or uploaded.
3. Open Darts Club and enter the Time Attack board.
4. Open Mini's floating **⚙**, select **◎ AUTO BOARD ON**, and keep **Aim** at
   the default **100%** for the initial test.
5. Press **PLAY while the board is visible and large**. The first
   confidently detected white board rim is used as the reference; Mini then
   measures the visible board radius and angle about every 850 ms. The
   tiny status line shows the current board scale and rotation.
6. If the results become worse or the adjusted gesture does not behave as
   expected, choose **Aim 50%**, **Aim 0%**, or **AUTO BOARD OFF**.
   These settings affect future replays, not the saved recording.
7. **STOP** remains touchable throughout, including in Unlimited mode.
   When the board cannot be recognised (e.g. result/menu screen), Auto Board
   stops instead of replaying indefinitely onto unknown controls.

## Scope and limitations

- The image tracker was tested **offline** against a sample of the user's
  screen recording. Live Android performance and actual scoring effects have
  **not** been verified on the user's phone.
- Board geometry tracking is not equivalent to knowing the game's trajectory
  or hit-detection model. This beta moves the swipe's endpoint as if the
  intended target followed the measured scale and rotation and gradually
  changes the swipe direction from a fixed starting contact.
- In games where throw accuracy depends only on swipe *velocity*, changes
  in screen position may not improve scoring and could make it worse.
  For those conditions the user should switch Auto Board off.
- Automatic ring detection assumes the portrait Time Attack presentation,
  roughly centred in the upper half of the device screen, as seen in the
  supplied footage. Other phone layouts may need separate calibration.
- Requires Android 11 (API 30) or newer. Some games block accessibility
  screenshots. Mini will stop with a visible error in that situation; it
  does **not** silently run blind.
- All screenshots are analyzed on the device, kept only in memory during the
  calculation, never saved to storage, and never transmitted.
- Mini does not automatically search for new opponents or play new matches.
- Automated gameplay may be restricted by a game's fair-play rules.

## Developer details

- `BoardVisualTracker`: use the thin near-white circumference to detect
  the current circle, then align polar RGB bands across consecutive frames
  to estimate rotation, avoiding absolute OCR on the moving number labels.
- `ReplayAccessibilityService.captureBoard`: Android 11+ Accessibility
  screenshot API; scales captured frames to <=570px width before ring tracking.
- `BoardVisualTracker.compensate`: local, per-injection copy of the saved
  gesture; original points/timestamps in `SwipeStore` are never edited.
- The user can disable adaptation independently of the Edit Swipe functions.
- Branch: `timeattack-delay-companion`; the original `main` app is untouched.
