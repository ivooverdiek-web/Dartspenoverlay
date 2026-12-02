package nl.dartspen.timeattack;

import android.os.SystemClock;

/**
 * Lightweight, entirely on-device dartboard tracker.  No screenshots are
 * stored or uploaded. The detector measures the circular edge and the 20
 * alternating scoring sectors, independent of the board's rim colour.
 * It waits until the intro zoom finishes before establishing its reference.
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
        // A new game may use a different board style or position. Never
        // retain a previous round's manual hint after a user resets it.
        hintX = .5f;
        hintY = .425f;
        hintRadius = 0f;
    }

    Pose latest() { return latest; }

    // Optional user-marked circle, useful when a different board theme is
    // displayed off-centre. Input is normalized relative to the screenshot.
    private float hintX = .5f, hintY = .425f, hintRadius = 0f;
    void setHint(float x, float y, float radius) {
        if (x > .02f && x < .98f && y > .02f && y < .98f &&
                radius > .05f && radius < .65f) {
            hintX = x; hintY = y; hintRadius = radius;
        }
    }

    private static int pixel(int[] argb, int w, int h, float x, float y) {
        int xx = Math.round(x), yy = Math.round(y);
        if (xx < 0 || xx >= w || yy < 0 || yy >= h) return -1;
        return argb[yy * w + xx] & 0x00FFFFFF;
    }
    private static int brightness(int color) {
        return (((color >> 16) & 255) * 77 +
                ((color >> 8) & 255) * 150 +
                (color & 255) * 29) / 256;
    }

    /** Theme-independent recognition.
     *
     * Every supplied Darts Club style has an approximately circular outer
     * boundary AND alternating scoring sectors. Scan for BOTH, rather than
     * assuming the frame is green, gold or white. The bright boundary can
     * have any colour. The 20 sector contrast filters out decorative rings
     * from the stadium or menus.
     *
     * Do not calibrate on the small intro board: initial rim must occupy at
     * least 36% of screenshot width. Allow smaller radii after calibration.
     */
    Pose update(int[] argb, int width, int height) {
        if (argb == null || width < 220 || height < 300 ||
                argb.length < width * height || height < width) return null;
        final boolean first = latest == null;
        final float midX = first ? hintX * width : latest.cx * width;
        final float midY = first ? hintY * height : latest.cy * height;
        int lowRadius = Math.max(42, Math.round(width * (first ?
                (hintRadius > 0f ? .10f : .36f) : .22f)));
        int maxRadius = Math.min(Math.round(width * .54f), height / 2);
        // CAL defines the initial rim, but the live detector still measures
        // new radii each frame; nothing is locked to the marked size.
        if (first && hintRadius > 0f) {
            int marked = Math.round(hintRadius * width);
            lowRadius = Math.max(lowRadius, Math.round(marked * .78f));
            maxRadius = Math.min(maxRadius, Math.round(marked * 1.22f));
        }

        float bestScore = -1f, cxBest = 0f, cyBest = 0f;
        float bestConfidence = 0f;
        int radiusBest = 0;
        for (int dy = -2; dy <= 2; dy++) {
            float cy = midY + dy * height * .008f;
            for (int dx = -2; dx <= 2; dx++) {
                float cx = midX + dx * width * .009f;
                for (int radius = lowRadius; radius <= maxRadius; radius += 3) {
                    int valid = 0, strong = 0;
                    float edgeSum = 0f;
                    int[] sector = new int[72];
                    boolean fullSectorRing = true;
                    for (int i = 0; i < 72; i++) {
                        int angle = i * 5;
                        float xx = cx + radius * COS[angle];
                        float yy = cy + radius * SIN[angle];
                        int inside = pixel(argb, width, height,
                                cx + (radius - 7) * COS[angle],
                                cy + (radius - 7) * SIN[angle]);
                        int outside = pixel(argb, width, height,
                                cx + (radius + 7) * COS[angle],
                                cy + (radius + 7) * SIN[angle]);
                        if (inside >= 0 && outside >= 0) {
                            int dr = Math.abs(((inside >> 16) & 255) -
                                    ((outside >> 16) & 255));
                            int dg = Math.abs(((inside >> 8) & 255) -
                                    ((outside >> 8) & 255));
                            int db = Math.abs((inside & 255) - (outside & 255));
                            float edge = (dr + dg + db) / 3f;
                            edgeSum += edge;
                            if (edge > 35f) strong++;
                            valid++;
                        }
                        int sectorPixel = pixel(argb, width, height,
                                cx + radius * .70f * COS[angle],
                                cy + radius * .70f * SIN[angle]);
                        if (sectorPixel < 0) fullSectorRing = false;
                        sector[i] = brightness(sectorPixel < 0 ? 0 : sectorPixel);
                    }
                    if (valid < 49 || !fullSectorRing) continue;
                    float edgeMean = edgeSum / valid;
                    float edgeCoverage = strong / (float) valid;
                    if (edgeMean < 30f || edgeCoverage < .55f) continue;
                    float alternating = 0f;
                    for (int i = 0; i < sector.length; i++) {
                        // 20 sections, 18 degrees each. Four sample steps
                        // (20 degrees) compares opposing neighbouring sectors.
                        alternating += Math.abs(sector[i] -
                                sector[(i + 4) % sector.length]);
                    }
                    alternating /= sector.length;
                    if (alternating < 50f) continue;
                    float score = edgeMean + .22f * alternating +
                            12f * edgeCoverage;
                    if (score > bestScore) {
                        bestScore = score;
                        radiusBest = radius;
                        cxBest = cx; cyBest = cy;
                        bestConfidence = Math.min(1f, .55f * edgeCoverage +
                                .45f * Math.min(1f, alternating / 155f));
                    }
                }
            }
        }
        if (radiusBest == 0) return null;
        if (!first && (radiusBest < latest.scale * referenceRadius * .78f ||
                radiusBest > latest.scale * referenceRadius * 1.20f)) {
            // Avoid mistaking a scoring popup for a sudden size jump. Intro
            // zoom-in is the only expected exception and is rebased below.
            if (!(radiusBest > referenceRadius &&
                    radiusBest < referenceRadius * 1.24f))
                return null;
        }

        // Two brightness signatures: alternating scoring sections and the
        // outer numbers, which remain comparable across subsequent frames.
        int[] descriptor = new int[ANGLES * 2];
        for (int a = 0; a < ANGLES; a++) {
            for (int ring = 0; ring < 2; ring++) {
                float rr = radiusBest * (ring == 0 ? .70f : .84f);
                int p = pixel(argb, width, height,
                        cxBest + rr * COS[a], cyBest + rr * SIN[a]);
                descriptor[a * 2 + ring] = brightness(p < 0 ? 0 : p);
            }
        }

        if (first) {
            referenceRadius = radiusBest;
            referenceCx = cxBest / width;
            referenceCy = cyBest / height;
            previousRotation = 0f;
        } else if (radiusBest > referenceRadius * 1.08f) {
            // If PLAY was pressed as the board was still expanding,
            // recalibrate to its largest observed size.
            referenceRadius = radiusBest;
            referenceCx = cxBest / width;
            referenceCy = cyBest / height;
            previousRotation = 0f;
            previousDescriptor = null;
        } else if (previousDescriptor != null) {
            int bestShift = 0;
            long minCost = Long.MAX_VALUE;
            int maxShift = Math.min(12, Math.max(4,
                    (int)((SystemClock.elapsedRealtime() -
                            latest.whenMs) / 160L) + 2));
            for (int shift = -maxShift; shift <= maxShift; shift++) {
                long cost = 0L;
                // Ignore lower board area where the floating STOP controller
                // covers some sectors. Also cap differences from darts/popups.
                for (int angle = 0; angle < ANGLES; angle++) {
                    if (SIN[angle] > .50f) continue;
                    int other = (angle - shift + ANGLES) % ANGLES;
                    for (int ring = 0; ring < 2; ring++) {
                        int delta = Math.abs(
                                previousDescriptor[angle * 2 + ring] -
                                descriptor[other * 2 + ring]);
                        cost += Math.min(75, delta);
                    }
                }
                if (cost < minCost) { minCost = cost; bestShift = shift; }
            }
            previousRotation = Math.max(-180f,
                    Math.min(180f, previousRotation - bestShift));
        }
        previousDescriptor = descriptor;
        float scale = Math.max(.3f, Math.min(1.15f,
                radiusBest / Math.max(1f, referenceRadius)));
        latest = new Pose(cxBest / width, cyBest / height,
                referenceCx, referenceCy, scale, previousRotation,
                bestConfidence);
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
