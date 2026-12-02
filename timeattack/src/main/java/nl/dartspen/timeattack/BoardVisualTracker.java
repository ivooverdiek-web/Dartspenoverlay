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
    Pose update(int[] argb, int width, int height) {
        if (argb == null || width < 220 || height < 300 ||
                argb.length < width * height || height < width) return null;
        float midX = latest == null ? .5f * width : latest.cx * width;
        float midY = latest == null ? .432f * height : latest.cy * height;
        float bestConfidence = 0f;
        float foundX = 0f, foundY = 0f;
        int foundRadius = 0;

        int lowRadius = Math.max(50, Math.round(width * .24f));
        int maxRadius = Math.min(Math.round(width * .50f), Math.min(width, height) / 2);
        // Fit the near-white outer rim to 3x3 candidate centres, allowing
        // small camera movements instead of assuming a fixed board origin.
        for (int cyStep = -1; cyStep <= 1; cyStep++) {
            float cy = midY + cyStep * .007f * height;
            for (int cxStep = -1; cxStep <= 1; cxStep++) {
                float cx = midX + cxStep * .008f * width;
                for (int radius = lowRadius; radius <= maxRadius; radius += 1) {
                    int white = 0;
                    int valid = 0;
                    for (int angle = 0; angle < ANGLES; angle += 2) {
                        int x = Math.round(cx + radius * COS[angle]);
                        int y = Math.round(cy + radius * SIN[angle]);
                        if (x < 0 || y < 0 || x >= width || y >= height) continue;
                        int color = argb[y * width + x];
                        int red = (color >> 16) & 255, green = (color >> 8) & 255,
                                blue = color & 255;
                        int min = Math.min(red, Math.min(green, blue));
                        int max = Math.max(red, Math.max(green, blue));
                        if (min > 160 && max - min < 45) white++;
                        valid++;
                    }
                    if (valid < 120) continue;
                    float confidence = white / (float)valid;
                    if (confidence > bestConfidence) {
                        bestConfidence = confidence;
                        foundX = cx; foundY = cy; foundRadius = radius;
                    }
                }
            }
        }

        // A scoreboard, loading screen or winner screen does not reliably
        // have a circular white rim. Never calibrate from that kind of frame.
        float threshold = latest == null ? .17f : .103f;
        if (foundRadius == 0 || bestConfidence < threshold) return null;

        int[] descriptor = new int[RINGS * ANGLES * 3];
        int idx = 0;
        for (int ring = 0; ring < RINGS; ring++) {
            float radius = foundRadius * (.42f + ring * (.52f / (RINGS - 1)));
            for (int angle = 0; angle < ANGLES; angle++) {
                int x = Math.max(0, Math.min(width - 1,
                        Math.round(foundX + radius * COS[angle])));
                int y = Math.max(0, Math.min(height - 1,
                        Math.round(foundY + radius * SIN[angle])));
                int color = argb[y * width + x];
                descriptor[idx++] = (color >> 16) & 255;
                descriptor[idx++] = (color >> 8) & 255;
                descriptor[idx++] = color & 255;
            }
        }

        if (latest == null) {
            referenceRadius = foundRadius;
            referenceCx = foundX / width;
            referenceCy = foundY / height;
            previousRotation = 0f;
        } else if (previousDescriptor != null) {
            long bestCost = Long.MAX_VALUE;
            int bestShift = 0;
            // Each frame arrives about 850 ms apart; the board in the user
            // video turns ~2 degrees/sec. Restrict changes to 7 degrees,
            // preventing a 36-degree sector ambiguity from jumping the aim.
            for (int shift = -7; shift <= 7; shift++) {
                long cost = 0L;
                for (int ring = 0; ring < RINGS; ring++) {
                    int rBase = ring * ANGLES * 3;
                    for (int angle = 0; angle < ANGLES; angle++) {
                        int shifted = (angle + shift + ANGLES) % ANGLES;
                        int a = rBase + angle * 3;
                        int b = rBase + shifted * 3;
                        cost += Math.abs(previousDescriptor[a] - descriptor[b]);
                        cost += Math.abs(previousDescriptor[a+1] - descriptor[b+1]);
                        cost += Math.abs(previousDescriptor[a+2] - descriptor[b+2]);
                    }
                }
                if (cost < bestCost) {
                    bestCost = cost;
                    bestShift = shift;
                }
            }
            // Descriptor shift aligns the new ring back to the old one.
            // Therefore the underlying wheel rotated the opposite way.
            previousRotation -= bestShift;
            previousRotation = Math.max(-180f,
                    Math.min(180f, previousRotation));
        }
        previousDescriptor = descriptor;
        float scale = Math.max(.38f, Math.min(1.20f,
                foundRadius / Math.max(1f, referenceRadius)));
        latest = new Pose(foundX / width, foundY / height,
                referenceCx, referenceCy, scale, previousRotation, bestConfidence);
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
