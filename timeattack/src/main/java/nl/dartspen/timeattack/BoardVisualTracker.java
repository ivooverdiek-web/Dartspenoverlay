package nl.dartspen.timeattack;

import android.os.SystemClock;

/**
 * Lightweight, entirely on-device dartboard tracker.  No screenshots are
 * stored or uploaded.  The thin white rim supplies scale/centre; matching
 * the dartboard's colored segments and number ring across successive frames
 * supplies rotation. The board in the provided Time Attack video contracts
 * from about 265 to 155px radius and turns ~2 degrees/second.
 *
 * The detector does NOT claim to know the game's dart flight physics; its
 * translation of the swipe is an optional, user-tunable experimental aid.
 */
final class BoardVisualTracker {
    static final class Pose {
        final float cx, cy;       // normalized screen coordinates
        final float referenceCx, referenceCy;
        final float scale;        // current radius / reference radius
        final float rotation;     // degrees from reference, screen clockwise positive
        final float confidence;
        final long whenMs;
        Pose(float cx, float cy, float referenceCx, float referenceCy,
             float scale, float rotation, float confidence) {
            this.cx = cx; this.cy = cy;
            this.referenceCx = referenceCx; this.referenceCy = referenceCy;
            this.scale = scale; this.rotation = rotation;
            this.confidence = confidence;
            this.whenMs = SystemClock.elapsedRealtime();
        }
    }

    private static final int ANGLES = 360;
    private static final int RINGS = 16;
    private static final float[] COS = new float[ANGLES];
    private static final float[] SIN = new float[ANGLES];
    static {
        for (int i = 0; i < ANGLES; i++) {
            double theta = 2.0 * Math.PI * i / ANGLES;
            COS[i] = (float)Math.cos(theta);
            SIN[i] = (float)Math.sin(theta);
        }
    }

    private int[] previousDescriptor;
    private float referenceRadius, referenceCx, referenceCy, previousRotation;
    private Pose latest;

    void reset() {
        previousDescriptor = null;
        referenceRadius = 0f;
        previousRotation = 0f;
        latest = null;
    }

    Pose latest() { return latest; }

    /** Source pixels are ARGB_8888, left-to-right, top-to-bottom. */
    /** A vivid-green circular rim identifies this particular Darts Club
     * board more reliably than the old white-rim test.  In the uploaded
     * recording the initial board is only ~80px in radius and grows to ~290px
     * during the intro zoom.  Never use the tiny intro board as reference. */
    Pose update(int[] argb, int width, int height) {
        if (argb == null || width < 220 || height < 300 ||
                argb.length < width * height || height < width) return null;
        final boolean first = latest == null;
        float midX = first ? width * .50f : latest.cx * width;
        float midY = first ? height * .432f : latest.cy * height;
        float strongest = 0f, foundConfidence = 0f;
        float foundX = 0f, foundY = 0f;
        int foundRadius = 0;
        // A full-size board must be visible to START calibration. A smaller
        // board is allowed later as time attack shrinks the board.
        int lowRadius = Math.max(42, Math.round(width * (first ? .37f : .235f)));
        int maxRadius = Math.min(Math.round(width * .56f), height / 2);
        // Slight movement of the board centre is normal while the game zooms.
        for (int dy = -2; dy <= 2; dy++) {
            float cy = midY + dy * height * .008f;
            for (int dx = -2; dx <= 2; dx++) {
                float cx = midX + dx * width * .009f;
                for (int rad = lowRadius; rad <= maxRadius; rad += 2) {
                    int green = 0, valid = 0;
                    for (int angle = 0; angle < ANGLES; angle += 5) {
                        int x = Math.round(cx + rad * COS[angle]);
                        int y = Math.round(cy + rad * SIN[angle]);
                        if (x < 0 || y < 0 || x >= width || y >= height) continue;
                        int pixel = argb[y * width + x];
                        int red = (pixel >> 16) & 255;
                        int grn = (pixel >> 8) & 255;
                        int blue = pixel & 255;
                        // Saturated bright green rim, not the stadium's
                        // white lamps, gray edge or orange number ring.
                        if (grn > 140 && grn - red > 24 && grn - blue > 45 &&
                                grn * 100 > red * 115 &&
                                grn * 100 > blue * 130) green++;
                        valid++;
                    }
                    // Require points across most of the circumference.
                    if (valid < 49) continue;
                    float fraction = green / (float) valid;
                    if (fraction < .55f) continue;
                    // The luminous band is thick; favor its OUTER radius.
                    float score = fraction + .025f * rad / maxRadius;
                    if (score > strongest) {
                        strongest = score;
                        foundConfidence = fraction;
                        foundRadius = rad;
                        foundX = cx; foundY = cy;
                    }
                }
            }
        }
        if (foundRadius == 0) return null;

        // Sample WHITE NUMBER shapes in the orange ring, rather than the
        // mostly repeating sector colors.  Angles are polar, 0 at right.
        // Match consecutive angular signatures to follow true rotation.
        int[] digits = new int[ANGLES];
        int total = 0;
        for (int a = 0; a < ANGLES; a++) {
            int whiteCount = 0;
            for (int ring = 0; ring < RINGS; ring++) {
                float radius = foundRadius *
                        (.76f + ring * (.12f / (RINGS - 1)));
                int x = Math.max(0, Math.min(width - 1,
                        Math.round(foundX + radius * COS[a])));
                int y = Math.max(0, Math.min(height - 1,
                        Math.round(foundY + radius * SIN[a])));
                int pixel = argb[y * width + x];
                int red = (pixel >> 16) & 255;
                int green = (pixel >> 8) & 255;
                int blue = pixel & 255;
                int min = Math.min(red, Math.min(green, blue));
                int max = Math.max(red, Math.max(green, blue));
                if (min > 125 && max - min < 80) whiteCount++;
            }
            digits[a] = whiteCount;
            total += whiteCount;
        }
        // No visible white numbers means no trustworthy angle estimate.
        // Still accept scale, but preserve last known angle.
        if (first) {
            referenceRadius = foundRadius;
            referenceCx = foundX / width;
            referenceCy = foundY / height;
            previousRotation = 0f;
        } else if (foundRadius > referenceRadius * 1.07f) {
            // If PLAY was pressed during the final zoom, rebase once the
            // board has grown larger. Never stay stuck at the old 120% clamp.
            referenceRadius = foundRadius;
            referenceCx = foundX / width;
            referenceCy = foundY / height;
            previousRotation = 0f;
            previousDescriptor = null;
        } else if (previousDescriptor != null && total >= 12) {
            long smallestCost = Long.MAX_VALUE;
            int bestShift = 0;
            int maxShift = Math.min(12, Math.max(4,
                    (int)((SystemClock.elapsedRealtime() - latest.whenMs) /
                            160L) + 2));
            for (int shift = -maxShift; shift <= maxShift; shift++) {
                long cost = 0L;
                for (int angle = 0; angle < ANGLES; angle++) {
                    int shifted = (angle - shift + ANGLES) % ANGLES;
                    int delta = previousDescriptor[angle] - digits[shifted];
                    cost += delta * delta;
                }
                if (cost < smallestCost) {
                    smallestCost = cost;
                    bestShift = shift;
                }
            }
            // In the user's recording, the number ring advances about
            // two degrees per second, much more than the old detector
            // reported. The matching shift has the opposite sign.
            previousRotation -= bestShift;
            previousRotation = Math.max(-180f,
                    Math.min(180f, previousRotation));
        }
        if (total >= 12) previousDescriptor = digits;
        float scale = Math.max(.30f, Math.min(1.15f,
                foundRadius / Math.max(1f, referenceRadius)));
        latest = new Pose(foundX / width, foundY / height,
                referenceCx, referenceCy, scale, previousRotation,
                foundConfidence);
        return latest;
    }

    /**
     * Move the swipe's endpoint as the visual target moves with the board,
     * but keep the initial finger-down stable. Intermediate points interpolate
     * the translation to alter swipe direction progressively.
     *
     * The saved original is untouched and the optional correction can be
     * disabled instantly from the floating gear controls.
     */
    static SwipeStore.Recording compensate(SwipeStore.Recording saved,
                                           Pose pose, int strengthPercent) {
        if (saved == null || pose == null || strengthPercent <= 0 ||
                saved.samples.size() < 2) return saved;
        SwipeStore.Sample endpoint = saved.samples.get(saved.samples.size() - 1);
        float dx = endpoint.x - pose.referenceCx;
        float dy = endpoint.y - pose.referenceCy;
        double rotation = Math.toRadians(pose.rotation);
        float transformedX = pose.cx + pose.scale *
                ((float)Math.cos(rotation) * dx - (float)Math.sin(rotation) * dy);
        float transformedY = pose.cy + pose.scale *
                ((float)Math.sin(rotation) * dx + (float)Math.cos(rotation) * dy);
        float shiftX = (transformedX - endpoint.x) * strengthPercent / 100f;
        float shiftY = (transformedY - endpoint.y) * strengthPercent / 100f;
        float firstTime = saved.samples.get(0).timeMs;
        float span = Math.max(1f,
                saved.samples.get(saved.samples.size() - 1).timeMs - firstTime);
        java.util.ArrayList<SwipeStore.Sample> adjusted = new java.util.ArrayList<>();
        for (int i = 0; i < saved.samples.size(); i++) {
            SwipeStore.Sample pt = saved.samples.get(i);
            float progress = Math.max(0f, Math.min(1f, (pt.timeMs - firstTime) / span));
            // If all timestamps are equal (a very short tap), keep a full
            // consistent translation rather than creating a spurious swipe.
            if (span <= 1f) progress = 1f;
            float x = pt.x + shiftX * progress;
            float y = pt.y + shiftY * progress;
            if (x < 0f || x > 1f || y < 0f || y > 1f) return saved;
            adjusted.add(new SwipeStore.Sample(x, y, pt.timeMs));
        }
        return new SwipeStore.Recording(saved.width, saved.height,
                saved.durationMs, adjusted);
    }
}
