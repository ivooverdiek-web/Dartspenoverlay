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
    static final int MIN_DELAY_MS = 100;
    static final int MAX_DELAY_MS = 4000;
    static final int MAX_SAMPLES = 180;
    // 0 is the user-selected Unlimited mode; it ends only via STOP/close
    // or when Android stops the service or rejects an injected gesture.
    static final int UNLIMITED = 0;
    static final int[] REPEAT_COUNTS = {1, 3, 6, 9, 12, 30, 60, UNLIMITED};

    private static final String KEY_RECORDING = "recorded_gesture_v1";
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
