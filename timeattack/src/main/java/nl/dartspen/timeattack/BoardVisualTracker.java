package nl.dartspen.timeattack;

import android.os.SystemClock;

/**
 * Lightweight, entirely on-device dartboard tracker.  No screenshots are
 * stored or uploaded. The detector measures the circular edge and the 20
 * alternating scoring sectors, independent of the board's rim colour.
 * It uses the scoring rings instead of depending on decorative rim colours.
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

    // Score the actual double and treble rings, not the decorative outer rim.
    // The thin white rim on some themes has little contrast across its sides.
    // RGB differences and the 20-sector periodicity also work on blue/gold
    // themes, where luminance alone can be misleading.
    private static final int SAMPLES = 72;
    private static final class Candidate {
        float x, y, score = -1f, confidence;
        int radius;
    }

    private static float colorDistance(int a, int b) {
        if (a < 0 || b < 0) return 0f;
        return (Math.abs(((a >> 16) & 255) - ((b >> 16) & 255)) +
                Math.abs(((a >> 8) & 255) - ((b >> 8) & 255)) +
                Math.abs((a & 255) - (b & 255))) / 3f;
    }

    private static int polar(int[] p, int w, int h,
                             float x, float y, float radius, int sample) {
        int angle = sample * 5;
        return pixel(p, w, h, x + radius * COS[angle],
                y + radius * SIN[angle]);
    }

    // Pair of scores: adjacent sectors differ, two sectors apart tend to match.
    // Cap outliers from the tutorial hand, arrows, and score bubbles.
    private static void pattern(int[] samples, float[] out) {
        float adjacent = 0f, same = 0f;
        for (int i = 0; i < SAMPLES; i++) {
            adjacent += Math.min(120f, colorDistance(samples[i],
                    samples[(i + 4) % SAMPLES]));
            same += Math.min(120f, colorDistance(samples[i],
                    samples[(i + 7) % SAMPLES]));
        }
        out[0] = adjacent / SAMPLES;
        out[1] = (adjacent - same) / SAMPLES;
    }

    // Measure a thin ring even when its two sides are the same dark colour.
    // A ridge at the centre or a transition across it are both valid.
    private static void ring(int[] p, int w, int h, float x, float y,
                             float radius, float delta, float[] out) {
        float sum = 0f;
        int strong = 0;
        for (int i = 0; i < SAMPLES; i++) {
            int a = polar(p, w, h, x, y, radius - delta, i);
            int b = polar(p, w, h, x, y, radius, i);
            int c = polar(p, w, h, x, y, radius + delta, i);
            float e = Math.max(colorDistance(a,b),
                    Math.max(colorDistance(b,c),colorDistance(a,c)));
            sum += Math.min(100f,e);
            if (e > 25f) strong++;
        }
        out[0] = sum / SAMPLES;
        out[1] = strong / (float) SAMPLES;
    }

    private void scan(int[] p, int w, int h, float midX, float midY,
                      int low, int high, int extent, float dxStep, float dyStep,
                      int radiusStep, Candidate best) {
        int[] samples = new int[SAMPLES];
        float[] pat = new float[2], outer = new float[2];
        float[] edge = new float[2], treble = new float[2];
        for (int dy = -extent; dy <= extent; dy++) {
            float cy = midY + dy * dyStep;
            for (int dx = -extent; dx <= extent; dx++) {
                float cx = midX + dx * dxStep;
                for (int r = low; r <= high; r += radiusStep) {
                    if (cx-r*1.12f < 0 || cx+r*1.12f >= w ||
                        cy-r*1.12f < 0 || cy+r*1.12f >= h) continue;
                    float sec = 0f, periodic = 0f;
                    for (int band = 0; band < 3; band++) {
                        float rr = r * (band == 0 ? .38f :
                                band == 1 ? .79f : .88f);
                        for (int i = 0; i < SAMPLES; i++)
                            samples[i] = polar(p,w,h,cx,cy,rr,i);
                        pattern(samples, pat);
                        sec += pat[0]; periodic += pat[1];
                    }
                    sec /= 3f; periodic /= 3f;
                    if (sec < 30f || periodic < 10f) continue;
                    float delta = Math.max(2f, r * .018f);
                    ring(p,w,h,cx,cy,r,delta,edge);
                    if (edge[0] < 23f || edge[1] < .35f) continue;
                    ring(p,w,h,cx,cy,r*.60f,delta,treble);
                    if (treble[0] < 18f || treble[1] < .28f) continue;
                    for (int i = 0; i < SAMPLES; i++)
                        samples[i] = polar(p,w,h,cx,cy,r*1.12f,i);
                    pattern(samples,outer);
                    float score = .55f*edge[0] + .40f*treble[0] +
                            .8f*periodic + .20f*sec -
                            .45f*Math.max(0f,outer[1]);
                    // A small continuity preference discourages switching
                    // between neighbouring edges of the same double ring.
                    if (latest != null) {
                        float old = latest.scale * referenceRadius;
                        score -= .12f * Math.abs(r-old);
                    }
                    if (score > best.score) {
                        best.score = score; best.radius = r;
                        best.x = cx; best.y = cy;
                        best.confidence = Math.min(1f, .35f*edge[1] +
                                .30f*treble[1] + .35f*Math.min(1f,periodic/55f));
                    }
                }
            }
        }
    }

    Pose update(int[] argb, int width, int height) {
        if (argb == null || width < 220 || height < 300 ||
                argb.length < width * height || height < width) return null;
        final boolean first = latest == null;
        final float midX = first ? hintX * width : latest.cx * width;
        final float midY = first ? hintY * height : latest.cy * height;
        int low = Math.max(28, Math.round(width * (first && hintRadius == 0f ?
                .22f : .075f)));
        int high = Math.min(Math.round(width * .43f), height / 2);
        // CAL marks an outside circle, not the double ring. Use it as a soft
        // search preference; different board themes have different rim widths.
        if (first && hintRadius > 0f) {
            low = Math.max(low, Math.round(hintRadius * width * .50f));
            high = Math.min(high, Math.round(hintRadius * width * 1.10f));
        }
        Candidate best = new Candidate();
        // Search near the previous pose first, then reacquire anywhere in
        // the wider board region if the centre moved or confidence is poor.
        int localLow = low, localHigh = high;
        if (!first) {
            float old = latest.scale * referenceRadius;
            localLow = Math.max(low, Math.round(old * .70f));
            localHigh = Math.min(high, Math.round(old * 1.25f));
        }
        scan(argb,width,height,midX,midY,localLow,localHigh,2,
                width*.009f,height*.006f,2,best);
        if (best.radius == 0 || best.score < 70f) {
            scan(argb,width,height,midX,midY,low,high,4,
                    width*.018f,height*.010f,3,best);
        }
        if (best.radius == 0) return null;
        // Refine centre and radius around the coarse winner.
        scan(argb,width,height,best.x,best.y,
                Math.max(low,best.radius-4),Math.min(high,best.radius+4),
                2,Math.max(1f,width*.003f),Math.max(1f,height*.0015f),1,best);
        int radiusBest = best.radius;
        float cxBest = best.x, cyBest = best.y, bestConfidence = best.confidence;

        // Sample actual scoring sectors and the number ring outside doubles.
        int[] descriptor = new int[ANGLES * 2];
        for (int a = 0; a < ANGLES; a++) {
            for (int band = 0; band < 2; band++) {
                float rr = radiusBest * (band == 0 ? .80f : 1.18f);
                int p = pixel(argb,width,height,
                        cxBest + rr * COS[a], cyBest + rr * SIN[a]);
                descriptor[a * 2 + band] = brightness(p < 0 ? 0 : p);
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
        float scale = Math.max(.15f, Math.min(1.15f,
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
