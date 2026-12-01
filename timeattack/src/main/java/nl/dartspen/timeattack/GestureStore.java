package nl.dartspen.timeattack;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.PointF;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Private, isolated storage. Does not read anything from Darts Snap Quick Play. */
final class GestureStore {
    static final class Gesture {
        final ArrayList<PointF> points;
        final ArrayList<Long> timesMs;
        final long durationMs;
        final int width, height, originX, originY;

        Gesture(List<PointF> points, List<Long> times, long duration,
                int width, int height, int originX, int originY) {
            this.points = new ArrayList<>();
            for (PointF p : points) this.points.add(new PointF(p.x, p.y));
            this.timesMs = new ArrayList<>(times);
            this.durationMs = duration;
            this.width = width;
            this.height = height;
            this.originX = originX;
            this.originY = originY;
        }
        boolean isTap() { return points.size() == 1; }
    }

    private final SharedPreferences prefs;

    GestureStore(Context context) {
        prefs = context.getSharedPreferences("time_attack_remote_v1", Context.MODE_PRIVATE);
    }

    int baseDelay() { return prefs.getInt("base_delay", 650); }
    int variation() { return prefs.getInt("variation", 150); }
    void setBaseDelay(int value) { prefs.edit().putInt("base_delay", value).apply(); }
    void setVariation(int value) { prefs.edit().putInt("variation", value).apply(); }

    boolean save(Gesture gesture) {
        if (!valid(gesture)) return false;
        try {
            JSONObject obj = new JSONObject();
            obj.put("duration", gesture.durationMs);
            obj.put("width", gesture.width);
            obj.put("height", gesture.height);
            obj.put("originX", gesture.originX);
            obj.put("originY", gesture.originY);
            JSONArray points = new JSONArray();
            JSONArray times = new JSONArray();
            for (int i = 0; i < gesture.points.size(); i++) {
                PointF p = gesture.points.get(i);
                JSONArray point = new JSONArray();
                point.put((double)p.x);
                point.put((double)p.y);
                points.put(point);
                times.put(gesture.timesMs.get(i));
            }
            obj.put("points", points);
            obj.put("times", times);
            return prefs.edit().putString("gesture", obj.toString()).commit();
        } catch (Exception ex) { return false; }
    }

    Gesture load() {
        String raw = prefs.getString("gesture", null);
        if (raw == null) return null;
        try {
            JSONObject obj = new JSONObject(raw);
            JSONArray points = obj.getJSONArray("points");
            JSONArray times = obj.getJSONArray("times");
            if (points.length() < 1 || points.length() > 200 ||
                    points.length() != times.length()) return null;
            ArrayList<PointF> ps = new ArrayList<>();
            ArrayList<Long> ts = new ArrayList<>();
            for (int i = 0; i < points.length(); i++) {
                JSONArray p = points.getJSONArray(i);
                ps.add(new PointF((float)p.getDouble(0), (float)p.getDouble(1)));
                ts.add(times.getLong(i));
            }
            Gesture gesture = new Gesture(ps, ts, obj.getLong("duration"),
                    obj.getInt("width"), obj.getInt("height"),
                    obj.getInt("originX"), obj.getInt("originY"));
            return valid(gesture) ? gesture : null;
        } catch (Exception ex) { return null; }
    }

    private boolean valid(Gesture g) {
        if (g == null || g.points.size() < 1 || g.points.size() > 200 ||
                g.points.size() != g.timesMs.size() || g.durationMs < 30 ||
                g.durationMs > 30000 || g.width <= 0 || g.height <= 0 ||
                g.timesMs.get(0) != 0L) return false;
        long last = -1;
        for (int i = 0; i < g.points.size(); i++) {
            PointF p = g.points.get(i);
            long time = g.timesMs.get(i);
            if (!Float.isFinite(p.x) || !Float.isFinite(p.y) ||
                    p.x < 0f || p.x > 1f || p.y < 0f || p.y > 1f ||
                    time < last || time > g.durationMs) return false;
            last = time;
        }
        return true;
    }
}
