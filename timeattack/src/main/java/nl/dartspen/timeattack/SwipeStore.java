package nl.dartspen.timeattack;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;

/** Only this standalone app's own, explicitly captured touch samples. */
final class SwipeStore {
    static final String PREFERENCES = "time_attack_settings";
    static final int MIN_DELAY_MS = 0;
    static final int MAX_DELAY_MS = 4000;
    static final int MAX_SAMPLES = 180;
    // 0 is the user-selected Unlimited mode; it ends only via STOP/close
    // or when Android stops the service or rejects an injected gesture.
    static final int UNLIMITED = 0;
    static final int[] REPEAT_COUNTS = {1, 3, 6, 9, 12, 30, 60, UNLIMITED};

    private static final String KEY_RECORDING = "recorded_gesture_v1";
    private static final String KEY_PREVIOUS = "recorded_gesture_previous_v1";
    static final String KEY_SPEED = "swipe_speed_percent";
    static final String KEY_AUTO_BOARD = "adaptive_board_enabled";
    static final String KEY_BOARD_STRENGTH = "adaptive_board_strength";
    static final String KEY_MANUAL_CURVE = "manual_board_curve_enabled";
    private static final String KEY_MANUAL_X = "manual_board_center_x";
    private static final String KEY_MANUAL_Y = "manual_board_center_y";
    private static final String KEY_MANUAL_RADIUS = "manual_board_radius_fraction";
    static final String KEY_DELAY = "delay_ms";
    static final String KEY_RANDOM = "random_percent";
    static final String KEY_REPEAT = "repeat_count";

    static final class Sample {
        final float x, y;
        final long timeMs;
        Sample(float x, float y, long timeMs) {
            this.x = x;
            this.y = y;
            this.timeMs = timeMs;
        }
    }

    static final class Recording {
        final int width, height;
        final long durationMs;
        final ArrayList<Sample> samples;

        Recording(int width, int height, long durationMs, ArrayList<Sample> samples) {
            this.width = width;
            this.height = height;
            this.durationMs = durationMs;
            this.samples = samples;
        }
    }

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }

    /** Manual fallback for devices that deny accessibility screen capture.
     * Calibrates only board geometry; never changes the saved throw. */
    static boolean manualCurveEnabled(Context context) {
        return prefs(context).getBoolean(KEY_MANUAL_CURVE, false);
    }

    static boolean hasManualBoard(Context context) {
        SharedPreferences p = prefs(context);
        return p.contains(KEY_MANUAL_X) && p.contains(KEY_MANUAL_Y)
                && p.contains(KEY_MANUAL_RADIUS);
    }

    static boolean saveManualBoard(Context context, float x, float y, float radius) {
        if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(radius)
                || x < .05f || x > .95f || y < .05f || y > .95f
                || radius < .06f || radius > .65f) return false;
        return prefs(context).edit()
                .putFloat(KEY_MANUAL_X, x)
                .putFloat(KEY_MANUAL_Y, y)
                .putFloat(KEY_MANUAL_RADIUS, radius)
                .putBoolean(KEY_MANUAL_CURVE, true)
                .putBoolean(KEY_AUTO_BOARD, false).commit();
    }

    static BoardVisualTracker.Pose manualPose(Context context, long runStartMs) {
        if (!hasManualBoard(context)) return null;
        float secs = Math.max(0f,
                (android.os.SystemClock.elapsedRealtime() - runStartMs) / 1000f);
        // Based on the visible board-size curve in the supplied 60-second
        // Time Attack clip. This is a timed estimate, NOT visual recognition.
        final float[] sec = {0f, 10f, 20f, 30f, 40f, 50f, 60f};
        final float[] scale = {1f, .92f, .81f, .70f, .62f, .59f, .58f};
        float ratio = scale[scale.length - 1];
        for (int i = 1; i < sec.length; i++) {
            if (secs <= sec[i]) {
                float t = (secs - sec[i-1]) / (sec[i] - sec[i-1]);
                ratio = scale[i-1] + t * (scale[i] - scale[i-1]);
                break;
            }
        }
        SharedPreferences p = prefs(context);
        float cx = p.getFloat(KEY_MANUAL_X, .5f);
        float cy = p.getFloat(KEY_MANUAL_Y, .43f);
        // Video shows a small downward shift as the camera zooms out.
        float currentY = Math.max(.02f, Math.min(.98f,
                cy + .016f * Math.min(1f, secs / 50f)));
        return new BoardVisualTracker.Pose(cx, currentY, cx, cy,
                ratio, -2f * Math.min(60f, secs), 1f);
    }

    static boolean autoBoardEnabled(Context context) {
        return prefs(context).getBoolean(KEY_AUTO_BOARD, false);
    }

    static int boardStrength(Context context) {
        return Math.max(0, Math.min(150, prefs(context).getInt(KEY_BOARD_STRENGTH, 100)));
    }

    static int speedPercent(Context context) {
        return Math.max(10, Math.min(100, prefs(context).getInt(KEY_SPEED, 100)));
    }

    /** Preview playback-speed changes without modifying the saved recording. */
    static Recording atSpeed(Recording original, int speedPercent) {
        if (original == null) return null;
        int speed = Math.max(10, Math.min(100, speedPercent));
        long scaledDuration = Math.max(25L, Math.min(30000L,
                Math.round(original.durationMs * 100.0 / speed)));
        ArrayList<Sample> samples = new ArrayList<>();
        long previous = 0L;
        for (Sample sample : original.samples) {
            long scaled = Math.round(sample.timeMs * (double)scaledDuration /
                    Math.max(1L, original.durationMs));
            previous = Math.max(previous, Math.min(scaledDuration, scaled));
            samples.add(new Sample(sample.x, sample.y, previous));
        }
        return new Recording(original.width, original.height, scaledDuration, samples);
    }

    static int baseDelay(Context context) {
        return Math.max(MIN_DELAY_MS,
                Math.min(MAX_DELAY_MS, prefs(context).getInt(KEY_DELAY, 600)));
    }

    static int randomPercent(Context context) {
        return Math.max(0, Math.min(50, prefs(context).getInt(KEY_RANDOM, 20)));
    }

    static int repeats(Context context) {
        int count = prefs(context).getInt(KEY_REPEAT, 3);
        for (int allowed : REPEAT_COUNTS) if (allowed == count) return count;
        return 3;
    }

    static String repeatLabel(int count) {
        return count == UNLIMITED ? "∞ Unlimited" : count + (count == 1 ? " action" : " actions");
    }

    static int nextRepeat(int current) {
        for (int i = 0; i < REPEAT_COUNTS.length; i++) {
            if (REPEAT_COUNTS[i] == current)
                return REPEAT_COUNTS[(i + 1) % REPEAT_COUNTS.length];
        }
        return REPEAT_COUNTS[0];
    }

    static int[] screen(Context context) {
        WindowManager window = (WindowManager)context.getSystemService(Context.WINDOW_SERVICE);
        DisplayMetrics dm = new DisplayMetrics();
        // Full display dimensions, including system bars. Gestures are in
        // physical screen coordinates rather than an application's content rect.
        window.getDefaultDisplay().getRealMetrics(dm);
        return new int[]{Math.max(1, dm.widthPixels), Math.max(1, dm.heightPixels)};
    }

    static boolean save(Context context, Recording swipe) {
        if (!valid(swipe)) return false;
        try {
            JSONObject json = new JSONObject();
            json.put("w", swipe.width);
            json.put("h", swipe.height);
            json.put("duration", swipe.durationMs);
            JSONArray data = new JSONArray();
            for (Sample sample : swipe.samples) {
                JSONArray point = new JSONArray();
                point.put((double) sample.x);
                point.put((double) sample.y);
                point.put(sample.timeMs);
                data.put(point);
            }
            json.put("points", data);
            // commit() guarantees the recording exists before showing "Saved".
            return prefs(context).edit()
                    .putString(KEY_RECORDING, json.toString()).commit();
        } catch (Exception ignored) {
            return false;
        }
    }

    /** Save edited coordinates and duration atomically, retaining a recovery
     * copy of the exact old JSON if a user wants to restore it later. */
    static boolean saveEdited(Context context, Recording swipe) {
        if (!valid(swipe)) return false;
        SharedPreferences options = prefs(context);
        String previousRaw = options.getString(KEY_RECORDING, null);
        if (previousRaw == null) return false;
        try {
            JSONObject json = new JSONObject();
            json.put("w", swipe.width);
            json.put("h", swipe.height);
            json.put("duration", swipe.durationMs);
            JSONArray data = new JSONArray();
            for (Sample sample : swipe.samples) {
                JSONArray point = new JSONArray();
                point.put((double) sample.x);
                point.put((double) sample.y);
                point.put(sample.timeMs);
                data.put(point);
            }
            json.put("points", data);
            return options.edit().putString(KEY_PREVIOUS, previousRaw)
                    .putString(KEY_RECORDING, json.toString()).commit();
        } catch (Exception ignored) {
            return false;
        }
    }

    static boolean restorePrevious(Context context) {
        SharedPreferences options = prefs(context);
        String previous = options.getString(KEY_PREVIOUS, null);
        if (previous == null) return false;
        String current = options.getString(KEY_RECORDING, null);
        if (current == null) return false;
        // Swap, so an accidental restore can be undone by restoring again.
        return options.edit().putString(KEY_RECORDING, previous)
                .putString(KEY_PREVIOUS, current).commit();
    }

    static boolean hasPrevious(Context context) {
        return prefs(context).contains(KEY_PREVIOUS);
    }

    static Recording load(Context context) {
        String raw = prefs(context).getString(KEY_RECORDING, null);
        if (raw == null) return null;
        try {
            JSONObject json = new JSONObject(raw);
            int w = json.getInt("w");
            int h = json.getInt("h");
            long duration = json.getLong("duration");
            JSONArray data = json.getJSONArray("points");
            ArrayList<Sample> points = new ArrayList<>();
            for (int i = 0; i < data.length(); i++) {
                JSONArray point = data.getJSONArray(i);
                points.add(new Sample((float)point.getDouble(0),
                        (float)point.getDouble(1), point.getLong(2)));
            }
            Recording recording = new Recording(w, h, duration, points);
            return valid(recording) ? recording : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static boolean valid(Recording swipe) {
        if (swipe == null || swipe.width < 1 || swipe.height < 1 ||
                swipe.durationMs < 25L || swipe.durationMs > 30000L ||
                swipe.samples == null || swipe.samples.size() < 2 ||
                swipe.samples.size() > MAX_SAMPLES) return false;
        long previous = -1L;
        for (Sample sample : swipe.samples) {
            if (sample == null || !Float.isFinite(sample.x) ||
                    !Float.isFinite(sample.y) ||
                    sample.x < 0f || sample.x > 1f ||
                    sample.y < 0f || sample.y > 1f ||
                    sample.timeMs < previous ||
                    sample.timeMs > swipe.durationMs) return false;
            previous = sample.timeMs;
        }
        return swipe.samples.get(0).timeMs == 0L;
    }

    static boolean compatibleOrientation(Recording swipe, int width, int height) {
        return swipe != null && (swipe.width >= swipe.height) == (width >= height);
    }
}
