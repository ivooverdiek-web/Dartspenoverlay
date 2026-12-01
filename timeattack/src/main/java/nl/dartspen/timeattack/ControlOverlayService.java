package nl.dartspen.timeattack;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.security.SecureRandom;
import java.util.ArrayList;

/**
 * User-operated floating controls. The app does not search for games,
 * inspect game UI, decide scores, or replay without a visible Play action.
 *
 * A bounded sequence is always interruptible between gestures, and the
 * foreground notification has a STOP action even while the panel is hidden.
 */
public final class ControlOverlayService extends Service {
    static final String ACTION_SHOW = "nl.dartspen.timeattack.SHOW";
    static final String ACTION_PLAY = "nl.dartspen.timeattack.PLAY";
    static final String ACTION_STOP = "nl.dartspen.timeattack.STOP";
    static final String ACTION_REC = "nl.dartspen.timeattack.REC";
    static final String ACTION_QUIT = "nl.dartspen.timeattack.QUIT";

    private static final String CHANNEL = "time_attack_playback";
    private static final int NOTICE_ID = 87042;
    private static volatile ControlOverlayService current;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SecureRandom random = new SecureRandom();
    private WindowManager windows;
    private LinearLayout panel;
    private WindowManager.LayoutParams panelParams;
    private CaptureView capture;
    private TextView statusText, settingsText, playButton;
    private String status = "Ready";
    private boolean playing, recording;
    private int generation, completed, repetitions;

    static boolean isActive() { return current != null; }

    @Override public void onCreate() {
        super.onCreate();
        current = this;
        windows = (WindowManager)getSystemService(WINDOW_SERVICE);
        NotificationManager manager = (NotificationManager)
                getSystemService(NOTIFICATION_SERVICE);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL,
                "Time Attack controls", NotificationManager.IMPORTANCE_LOW));
        startForeground(NOTICE_ID, notification());
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_SHOW : intent.getAction();
        if (ACTION_QUIT.equals(action)) {
            stopRun("Stopped");
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!Settings.canDrawOverlays(this)) {
            toast("Allow display over other apps before opening the control");
            stopSelf();
            return START_NOT_STICKY;
        }
        if (panel == null) createPanel();
        if (ACTION_PLAY.equals(action)) startRun();
        else if (ACTION_STOP.equals(action)) stopRun("Stopped");
        else if (ACTION_REC.equals(action)) startCapture();
        else refresh();
        return START_NOT_STICKY;
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    private Notification notification() {
        Intent stopIntent = new Intent(this, ControlOverlayService.class)
                .setAction(ACTION_STOP);
        PendingIntent stop = PendingIntent.getService(this, 1, stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent open = PendingIntent.getActivity(this, 2, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("Time Attack companion")
                .setContentText(status)
                .setContentIntent(open)
                .addAction(android.R.drawable.ic_media_pause, "STOP", stop)
                .setOngoing(true)
                .build();
    }

    private void updateNotification() {
        ((NotificationManager)getSystemService(NOTIFICATION_SERVICE))
                .notify(NOTICE_ID, notification());
    }

    private void createPanel() {
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(6), dp(6), dp(6), dp(6));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF41A2535);
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(1), 0xFF64748B);
        panel.setBackground(bg);

        LinearLayout header = row();
        panel.addView(header);
        TextView handle = cell("↕", 0xFF334155);
        header.addView(handle, new LinearLayout.LayoutParams(dp(35), dp(33)));
        TextView title = cell("⏱ TIME ATTACK", 0xFF1A2535);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, dp(33), 1f));
        TextView close = cell("×", 0xFF7F1D1D);
        close.setTextSize(21f);
        header.addView(close, new LinearLayout.LayoutParams(dp(36), dp(33)));
        close.setOnClickListener(v -> {
            stopRun("Stopped");
            stopSelf();
        });
        handle.setOnTouchListener(new View.OnTouchListener() {
            float lastX, lastY;
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    lastX = e.getRawX(); lastY = e.getRawY();
                    return true;
                }
                if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    int[] display = SwipeStore.screen(ControlOverlayService.this);
                    panelParams.x = Math.max(0, Math.min(display[0] - dp(65),
                            panelParams.x + Math.round(e.getRawX() - lastX)));
                    panelParams.y = Math.max(0, Math.min(display[1] - dp(65),
                            panelParams.y + Math.round(e.getRawY() - lastY)));
                    lastX = e.getRawX(); lastY = e.getRawY();
                    try { windows.updateViewLayout(panel, panelParams); }
                    catch (RuntimeException ignored) {}
                }
                return true;
            }
        });

        settingsText = new TextView(this);
        settingsText.setTextSize(11f);
        settingsText.setGravity(Gravity.CENTER);
        settingsText.setTextColor(0xFFCBD5E1);
        settingsText.setPadding(0, dp(6), 0, dp(5));
        panel.addView(settingsText);

        LinearLayout actions = row();
        panel.addView(actions);
        TextView recordButton = cell("● REC", 0xFF854D0E);
        playButton = cell("▶ PLAY", 0xFF166534);
        TextView stopButton = cell("■ STOP", 0xFF7F1D1D);
        actions.addView(recordButton, weighted(0));
        actions.addView(playButton, weighted(2));
        actions.addView(stopButton, weighted(2));
        recordButton.setOnClickListener(v -> startCapture());
        playButton.setOnClickListener(v -> startRun());
        stopButton.setOnClickListener(v -> stopRun("Stopped"));

        statusText = new TextView(this);
        statusText.setTextSize(11f);
        statusText.setGravity(Gravity.CENTER);
        statusText.setTextColor(0xFF5EEAD4);
        statusText.setPadding(dp(3), dp(5), dp(3), dp(3));
        panel.addView(statusText);

        int[] screen = SwipeStore.screen(this);
        panelParams = new WindowManager.LayoutParams(
                Math.max(dp(190), Math.min(dp(248), screen[0] - dp(8))),
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        panelParams.gravity = Gravity.TOP | Gravity.LEFT;
        panelParams.x = dp(8);
        panelParams.y = dp(100);
        try {
            windows.addView(panel, panelParams);
            refresh();
        } catch (RuntimeException e) {
            panel = null;
            toast("Floating panel could not open");
            stopSelf();
        }
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private LinearLayout.LayoutParams weighted(int marginLeft) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(43), 1f);
        p.setMargins(dp(marginLeft), dp(2), dp(1), dp(2));
        return p;
    }

    private TextView cell(String text, int color) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(13f);
        view.setTextColor(Color.WHITE);
        view.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(7));
        view.setBackground(bg);
        return view;
    }

    private void refresh() {
        if (panel == null) return;
        SwipeStore.Recording recording = SwipeStore.load(this);
        int base = SwipeStore.baseDelay(this);
        int jitter = SwipeStore.randomPercent(this);
        settingsText.setText(base + " ms ±" + jitter + "%   •   " +
                SwipeStore.repeats(this) + " actions");
        statusText.setText(status + (recording == null ? "  •  record first" : ""));
        playButton.setEnabled(!playing && !recording && recording != null);
        playButton.setAlpha(playButton.isEnabled() ? 1f : .45f);
        updateNotification();
    }

    private void startCapture() {
        if (recording || panel == null) return;
        stopRun("Recording");
        recording = true;
        capture = new CaptureView();
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                -1, -1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        try {
            windows.addView(capture, lp);
            setPanelTouchable(false);
            status = "Record one tap or swipe";
            refresh();
        } catch (RuntimeException ex) {
            capture = null;
            recording = false;
            status = "Capture overlay unavailable";
            setPanelTouchable(true);
            refresh();
        }
    }

    private void finishCapture(SwipeStore.Recording captured) {
        if (!recording) return;
        recording = false;
        if (capture != null) {
            try { windows.removeViewImmediate(capture); }
            catch (RuntimeException ignored) {}
            capture = null;
        }
        setPanelTouchable(true);
        if (captured != null && SwipeStore.save(this, captured)) {
            status = "Saved " + captured.durationMs + " ms gesture";
            toast("Gesture recorded; press PLAY");
        } else status = "No valid recording; try REC again";
        refresh();
    }

    private final class CaptureView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final ArrayList<SwipeStore.Sample> samples = new ArrayList<>();
        private final int[] origin = new int[2];
        private long downAt;
        private int pointer = -1;
        private final int[] display;

        CaptureView() {
            super(ControlOverlayService.this);
            display = SwipeStore.screen(ControlOverlayService.this);
            setContentDescription("Capture one tap or swipe. This touch is not sent to the game.");
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            canvas.drawColor(0x38000000);
            paint.setColor(Color.WHITE);
            paint.setTextSize(dp(17));
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            canvas.drawText("RECORD: Tap or swipe once", dp(15), dp(100), paint);
            paint.setTextSize(dp(12));
            canvas.drawText("This one touch is captured, not sent to Darts Club",
                    dp(15), dp(124), paint);
        }

        private void sample(float localX, float localY, long eventTime, boolean force) {
            long t = Math.max(0L, eventTime - downAt);
            float x = Math.max(0f, Math.min(1f, (localX + origin[0]) / display[0]));
            float y = Math.max(0f, Math.min(1f, (localY + origin[1]) / display[1]));
            if (!samples.isEmpty()) {
                SwipeStore.Sample last = samples.get(samples.size() - 1);
                t = Math.max(last.timeMs, t);
                float distance = (float)Math.hypot((x - last.x) * display[0],
                        (y - last.y) * display[1]);
                if (!force && distance < dp(0.75f) && t - last.timeMs < 30L) return;
            }
            SwipeStore.Sample point = new SwipeStore.Sample(x, y, t);
            if (samples.size() >= SwipeStore.MAX_SAMPLES) {
                if (force) samples.set(samples.size() - 1, point);
                return;
            }
            samples.add(point);
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            int type = event.getActionMasked();
            if (type == MotionEvent.ACTION_DOWN) {
                samples.clear();
                getLocationOnScreen(origin);
                downAt = event.getEventTime();
                pointer = event.getPointerId(0);
                sample(event.getX(), event.getY(), downAt, true);
                return true;
            }
            if (type == MotionEvent.ACTION_POINTER_DOWN) {
                pointer = -1;
                handler.post(() -> finishCapture(null));
                return true;
            }
            if (pointer < 0) return true;
            int index = event.findPointerIndex(pointer);
            if (index < 0) return true;
            if (type == MotionEvent.ACTION_MOVE) {
                for (int h = 0; h < event.getHistorySize(); h++) {
                    sample(event.getHistoricalX(index, h),
                            event.getHistoricalY(index, h),
                            event.getHistoricalEventTime(h), false);
                }
                sample(event.getX(index), event.getY(index),
                        event.getEventTime(), false);
            } else if (type == MotionEvent.ACTION_UP) {
                sample(event.getX(index), event.getY(index),
                        event.getEventTime(), true);
                long elapsed = Math.max(25L, event.getEventTime() - downAt);
                ArrayList<SwipeStore.Sample> copy = new ArrayList<>(samples);
                SwipeStore.Recording out = elapsed <= 30000L
                        ? new SwipeStore.Recording(display[0], display[1],
                                elapsed, copy) : null;
                pointer = -1;
                handler.post(() -> finishCapture(out));
            } else if (type == MotionEvent.ACTION_CANCEL) {
                pointer = -1;
                handler.post(() -> finishCapture(null));
            }
            return true;
        }
    }

    private void startRun() {
        if (playing || recording) return;
        SwipeStore.Recording swipe = SwipeStore.load(this);
        if (swipe == null) {
            status = "Record one gesture first";
            refresh();
            return;
        }
        if (!ReplayAccessibilityService.isAvailable()) {
            status = "Enable Accessibility replay first";
            refresh();
            toast("Enable Time Attack Companion in Android Accessibility");
            return;
        }
        int[] display = SwipeStore.screen(this);
        if (!SwipeStore.compatibleOrientation(swipe, display[0], display[1])) {
            status = "Screen orientation changed: record again";
            refresh();
            return;
        }
        playing = true;
        completed = 0;
        repetitions = SwipeStore.repeats(this);
        int turn = ++generation;
        planNext(turn, swipe);
    }

    private void planNext(int turn, SwipeStore.Recording swipe) {
        if (!playing || generation != turn) return;
        int base = SwipeStore.baseDelay(this);
        int amplitude = base * SwipeStore.randomPercent(this) / 100;
        int jitter = amplitude == 0 ? 0 : random.nextInt(2 * amplitude + 1) - amplitude;
        int delay = Math.max(100, base + jitter);
        status = "Next " + (completed + 1) + "/" + repetitions +
                " in " + delay + " ms";
        refresh();
        handler.postDelayed(() -> executeNext(turn, swipe), delay);
    }

    private void executeNext(int turn, SwipeStore.Recording swipe) {
        if (!playing || generation != turn) return;
        if (!ReplayAccessibilityService.isAvailable()) {
            stopRun("Accessibility replay disconnected");
            return;
        }
        int[] display = SwipeStore.screen(this);
        if (!SwipeStore.compatibleOrientation(swipe, display[0], display[1])) {
            stopRun("Orientation changed: stopped");
            return;
        }
        status = "Playing " + (completed + 1) + "/" + repetitions;
        setPanelTouchable(false);
        updateNotification();
        // Let the overlay's NOT_TOUCHABLE update reach WindowManager first.
        handler.postDelayed(() -> {
            if (!playing || generation != turn) return;
            final boolean[] delivered = {false};
            // Safety recovery if Android never reports a gesture result.
            handler.postDelayed(() -> {
                if (playing && generation == turn && !delivered[0]) {
                    delivered[0] = true;
                    finishOne(turn, swipe, false);
                }
            }, swipe.durationMs + 8000L);
            ReplayAccessibilityService.send(swipe, display[0], display[1],
                    success -> {
                        if (delivered[0]) return;
                        delivered[0] = true;
                        finishOne(turn, swipe, success);
                    });
        }, 130L);
    }

    private void finishOne(int turn, SwipeStore.Recording swipe, boolean success) {
        if (!playing || generation != turn) {
            setPanelTouchable(true);
            return;
        }
        // Avoid drawing the overlay under the synthetic up event.
        handler.postDelayed(() -> {
            if (!playing || generation != turn) return;
            setPanelTouchable(true);
            if (!success) {
                stopRun("Gesture was cancelled or rejected");
                return;
            }
            completed++;
            if (completed >= repetitions) stopRun("Finished " + completed + " actions");
            else planNext(turn, swipe);
        }, 140L);
    }

    private void stopRun(String message) {
        playing = false;
        generation++;
        status = message;
        setPanelTouchable(true);
        refresh();
    }

    private void setPanelTouchable(boolean enabled) {
        if (panel == null || panelParams == null) return;
        panelParams.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN |
                (enabled ? 0 : WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
        panelParams.alpha = enabled ? 1f : 0f;
        try { windows.updateViewLayout(panel, panelParams); }
        catch (RuntimeException ignored) {}
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    private int dp(float x) {
        return Math.round(x * getResources().getDisplayMetrics().density);
    }

    @Override public void onDestroy() {
        playing = false;
        recording = false;
        generation++;
        handler.removeCallbacksAndMessages(null);
        if (capture != null) {
            try { windows.removeViewImmediate(capture); }
            catch (RuntimeException ignored) {}
            capture = null;
        }
        if (panel != null) {
            try { windows.removeViewImmediate(panel); }
            catch (RuntimeException ignored) {}
            panel = null;
        }
        if (current == this) current = null;
        super.onDestroy();
    }
}
