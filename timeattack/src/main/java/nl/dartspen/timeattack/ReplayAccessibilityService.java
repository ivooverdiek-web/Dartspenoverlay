package nl.dartspen.timeattack;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Bitmap;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.view.Display;
import android.os.Handler;
import android.os.Looper;
import android.view.accessibility.AccessibilityEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Gesture injection is user-initiated by the separate floating PLAY button.
 * A recording with timestamps is replayed in up to eight continued strokes,
 * giving slower/faster portions more faithful timing than a single Path.
 */
public final class ReplayAccessibilityService extends AccessibilityService {
    interface Result { void finished(boolean success); }
    interface BoardFrame {
        void captured(int[] argb, int width, int height, String error);
    }

    private static volatile ReplayAccessibilityService current;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    static boolean isAvailable() { return current != null; }

    /** Android 11+ screenshot API. A screenshot is always returned as a
     * HARDWARE Bitmap, so raw getPixels() must be done on an ARGB_8888 COPY.
     * Images are processed only in RAM and never stored or transmitted. */
    static boolean captureBoard(BoardFrame callback) {
        ReplayAccessibilityService service = current;
        if (callback == null) return false;
        if (service == null) {
            callback.captured(null, 0, 0, "Accessibility disconnected");
            return false;
        }
        if (Build.VERSION.SDK_INT < 30) {
            callback.captured(null, 0, 0, "Android 11+ required");
            return false;
        }
        try {
            service.takeScreenshot(Display.DEFAULT_DISPLAY,
                    service.getMainExecutor(), new TakeScreenshotCallback() {
                @Override public void onSuccess(ScreenshotResult result) {
                    HardwareBuffer buffer = result.getHardwareBuffer();
                    Bitmap hardware = null, software = null, small = null;
                    try {
                        if (buffer == null) {
                            callback.captured(null, 0, 0, "Screenshot buffer empty");
                            return;
                        }
                        hardware = Bitmap.wrapHardwareBuffer(
                                buffer, result.getColorSpace());
                        if (hardware == null) {
                            callback.captured(null, 0, 0, "Screenshot bitmap unavailable");
                            return;
                        }
                        // CRITICAL: Bitmap.getPixels throws on Config.HARDWARE.
                        // Convert before scaling so every device returns a
                        // readable, CPU-backed bitmap.
                        software = hardware.copy(Bitmap.Config.ARGB_8888, false);
                        if (software == null) {
                            callback.captured(null, 0, 0, "Screenshot pixel copy failed");
                            return;
                        }
                        int w = Math.min(570, software.getWidth());
                        int h = Math.max(1, Math.round(software.getHeight() *
                                w / (float)software.getWidth()));
                        small = Bitmap.createScaledBitmap(software, w, h, true);
                        int[] pixels = new int[w * h];
                        small.getPixels(pixels, 0, w, 0, 0, w, h);
                        callback.captured(pixels, w, h, null);
                    } catch (RuntimeException e) {
                        callback.captured(null, 0, 0,
                                "Screenshot decode: " + e.getClass().getSimpleName());
                    } finally {
                        if (small != null && small != software) small.recycle();
                        if (software != null) software.recycle();
                        if (hardware != null) hardware.recycle();
                        if (buffer != null) buffer.close();
                    }
                }
                @Override public void onFailure(int errorCode) {
                    String reason;
                    switch (errorCode) {
                        case ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS:
                            reason = "Screenshot permission missing (2)"; break;
                        case ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT:
                            reason = "Screenshot rate limited (3)"; break;
                        case ERROR_TAKE_SCREENSHOT_INVALID_DISPLAY:
                            reason = "Screenshot display unavailable (4)"; break;
                        case 5: reason = "Screenshot window unavailable (5)"; break;
                        case 6: reason = "Game blocks screenshots (6)"; break;
                        default: reason = "Android screenshot error (" + errorCode + ")";
                    }
                    callback.captured(null, 0, 0, reason);
                }
            });
            return true;
        } catch (RuntimeException e) {
            callback.captured(null, 0, 0,
                    "Screenshot request: " + e.getClass().getSimpleName());
            return false;
        }
    }

    static boolean send(SwipeStore.Recording recording, int width, int height,
                        Result callback) {
        ReplayAccessibilityService service = current;
        if (service == null || recording == null || recording.samples.size() < 2 ||
                width < 1 || height < 1) {
            if (callback != null) callback.finished(false);
            return false;
        }
        try {
            ArrayList<Piece> pieces = split(recording, width, height);
            return new Session(service, pieces, callback).dispatchNext();
        } catch (RuntimeException e) {
            if (callback != null) callback.finished(false);
            return false;
        }
    }

    private static final class Piece {
        final Path path;
        final long durationMs;
        Piece(Path path, long durationMs) {
            this.path = path;
            this.durationMs = durationMs;
        }
    }

    private static float[] screenPoint(SwipeStore.Sample point, int w, int h) {
        return new float[]{
                Math.max(0, Math.min(w - 1, point.x * w)),
                Math.max(0, Math.min(h - 1, point.y * h))
        };
    }

    private static float[] atTime(List<SwipeStore.Sample> points,
                                  long timeMs, int w, int h) {
        if (timeMs <= 0L) return screenPoint(points.get(0), w, h);
        for (int i = 1; i < points.size(); i++) {
            SwipeStore.Sample end = points.get(i);
            if (timeMs <= end.timeMs) {
                SwipeStore.Sample start = points.get(i - 1);
                float blend = end.timeMs <= start.timeMs
                        ? 1f : (float)(timeMs - start.timeMs)
                        / (float)(end.timeMs - start.timeMs);
                float x = start.x + (end.x - start.x) * blend;
                float y = start.y + (end.y - start.y) * blend;
                return new float[]{Math.max(0, Math.min(w - 1, x * w)),
                        Math.max(0, Math.min(h - 1, y * h))};
            }
        }
        return screenPoint(points.get(points.size() - 1), w, h);
    }

    private static ArrayList<Piece> split(SwipeStore.Recording recording, int w, int h) {
        ArrayList<Piece> out = new ArrayList<>();
        List<SwipeStore.Sample> points = recording.samples;
        long duration = Math.max(25L,
                Math.min(recording.durationMs,
                        GestureDescription.getMaxGestureDuration()));
        SwipeStore.Sample first = points.get(0);
        boolean moved = false;
        for (SwipeStore.Sample point : points) {
            if (Math.hypot((point.x - first.x) * w,
                    (point.y - first.y) * h) > 1.0) {
                moved = true;
                break;
            }
        }
        // A tap is one held contact, never several artificial down/up events.
        int parts = moved
                ? (int)Math.max(1, Math.min(8, duration / 100L))
                : 1;
        long recordedTotal = Math.max(1L,
                points.get(points.size() - 1).timeMs);
        for (int p = 0; p < parts; p++) {
            long from = duration * p / parts;
            long to = duration * (p + 1) / parts;
            long sourceFrom = recordedTotal * p / parts;
            long sourceTo = recordedTotal * (p + 1) / parts;
            float[] start = atTime(points, sourceFrom, w, h);
            float[] end = atTime(points, sourceTo, w, h);
            Path path = new Path();
            path.moveTo(start[0], start[1]);
            for (int i = 1; i < points.size() - 1; i++) {
                SwipeStore.Sample point = points.get(i);
                if (point.timeMs > sourceFrom && point.timeMs < sourceTo) {
                    float[] xy = screenPoint(point, w, h);
                    path.lineTo(xy[0], xy[1]);
                }
            }
            if (moved) path.lineTo(end[0], end[1]);
            out.add(new Piece(path, Math.max(1L, to - from)));
        }
        return out;
    }

    private static final class Session {
        final ReplayAccessibilityService service;
        final ArrayList<Piece> pieces;
        final Result callback;
        final AtomicBoolean finished = new AtomicBoolean(false);
        GestureDescription.StrokeDescription previous;
        int position;

        Session(ReplayAccessibilityService service, ArrayList<Piece> pieces,
                Result callback) {
            this.service = service;
            this.pieces = pieces;
            this.callback = callback;
        }

        boolean dispatchNext() {
            if (finished.get()) return false;
            if (position >= pieces.size()) {
                finish(true);
                return true;
            }
            Piece piece = pieces.get(position);
            try {
                boolean continues = position < pieces.size() - 1;
                GestureDescription.StrokeDescription stroke = previous == null
                        ? new GestureDescription.StrokeDescription(piece.path,
                                0L, piece.durationMs, continues)
                        : previous.continueStroke(piece.path,
                                0L, piece.durationMs, continues);
                GestureDescription gesture = new GestureDescription.Builder()
                        .addStroke(stroke).build();
                boolean accepted = service.dispatchGesture(gesture,
                        new GestureResultCallback() {
                            @Override public void onCompleted(GestureDescription ignored) {
                                if (finished.get()) return;
                                previous = stroke;
                                position++;
                                dispatchNext();
                            }
                            @Override public void onCancelled(GestureDescription ignored) {
                                finish(false);
                            }
                        }, MAIN);
                if (!accepted) finish(false);
                return accepted;
            } catch (RuntimeException ex) {
                finish(false);
                return false;
            }
        }

        void finish(boolean success) {
            if (finished.compareAndSet(false, true) && callback != null)
                callback.finished(success);
        }
    }

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        current = this;
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {}
    @Override public void onInterrupt() {}
    @Override public void onDestroy() {
        if (current == this) current = null;
        super.onDestroy();
    }
}
