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
    interface BoardFrame { void captured(int[] argb, int width, int height); }

    private static volatile ReplayAccessibilityService current;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    static boolean isAvailable() { return current != null; }

    /** Android 11+ accessibility screenshot API, opt-in and processed locally.
     * Only used while the user has switched AUTO BOARD on and pressed PLAY. */
    static boolean captureBoard(BoardFrame callback) {
        ReplayAccessibilityService service = current;
        if (service == null || Build.VERSION.SDK_INT < 30 || callback == null)
            return false;
        try {
            service.takeScreenshot(Display.DEFAULT_DISPLAY,
                    service.getMainExecutor(), new TakeScreenshotCallback() {
                @Override public void onSuccess(ScreenshotResult result) {
                    HardwareBuffer buffer = result.getHardwareBuffer();
                    try {
                        Bitmap hardware = Bitmap.wrapHardwareBuffer(
                                buffer, result.getColorSpace());
                        if (hardware == null) {
                            callback.captured(null, 0, 0);
                            return;
                        }
                        // Cap memory/CPU use: screenshots are never saved and
                        // pixels are discarded immediately after ring tracking.
                        int w = Math.min(570, hardware.getWidth());
                        int h = Math.round(hardware.getHeight() *
                                w / (float)hardware.getWidth());
                        Bitmap small = Bitmap.createScaledBitmap(
                                hardware, w, h, true);
                        int[] pixels = new int[w * h];
                        small.getPixels(pixels, 0, w, 0, 0, w, h);
                        if (small != hardware) small.recycle();
                        callback.captured(pixels, w, h);
                    } catch (RuntimeException e) {
                        callback.captured(null, 0, 0);
                    } finally {
                        buffer.close();
                    }
                }
                @Override public void onFailure(int errorCode) {
                    callback.captured(null, 0, 0);
                }
            });
            return true;
        } catch (RuntimeException | SecurityException e) {
            callback.captured(null, 0, 0);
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
