package nl.dartspen.timeattack;

import android.app.AlertDialog;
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
import android.graphics.PointF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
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
    private AlertDialog recordingConfirmation;
    private BoardCalibrationView boardCalibration;
    private WindowManager.LayoutParams boardCalibrationParams;
    private float boardHintX = .5f, boardHintY = .425f, boardHintRadius = 0f;
    private TextView statusText, settingsText, playButton, settingsToggle;
    private TextView delayValue, randomValue, repeatValue, speedValue,
            autoBoardButton, boardStrengthValue;
    private TextView editorModeValue, editorStepValue, editorDurationValue,
            editorDurationStepValue, editorTestButton, editorSaveButton;
    private TextView editOpenButton, restorePreviousButton;
    private LinearLayout editorControlsPanel;
    private SwipePathEditorView swipeEditor;
    private WindowManager.LayoutParams swipeEditorParams;
    private SwipeStore.Recording editingSource;
    private long editedDurationMs;
    private int editorStepIndex = 1, editorDurationStepIndex = 1;
    private static final float[] EDIT_STEPS_DP = {0.5f, 1f, 2f, 5f};
    private static final long[] DURATION_STEPS_MS = {10L, 100L, 1000L};
    private boolean editTesting;
    private int editTestGeneration;
    private LinearLayout settingsPanel;
    private boolean settingsExpanded;
    private final BoardVisualTracker visualTracker = new BoardVisualTracker();
    private BoardVisualTracker.Pose boardPose;
    private int boardFrameFailures;
    private long boardWaitingAt;
    private String boardCaptureIssue = "Waiting for screenshot";
    private String status = "Ready";
    private boolean playing, recording;
    private int generation, completed, repetitions;
    private TextView timingButton;
    private boolean dartTimingRun, dartArmed, dartAwaiting;
    private long dartWaitingAt, lastBoardCheck;
    private boolean liveTimingRun;
    private long captureLastSeenAt, visibleSince, lastTimingUiAt;
    private int absentFrames;
    private boolean recoveryUsed;
    private final ReadinessEvidence readinessEvidence = new ReadinessEvidence();
    private int lastShapeLevel;
    private long lastCaptureAt, lastLiveFrameAt, captureInterval, readyWait, throwStartedAt, throwElapsed, requestedDuration, throwInterval;
    private TextView diagnosticText;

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

    /** Compact by default; tap the gear to adjust every setting in-game. */
    private void createPanel() {
        settingsExpanded = SwipeStore.prefs(this)
                .getBoolean("floating_settings_expanded", false);
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(3), dp(3), dp(3), dp(3));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF41A2535);
        bg.setCornerRadius(dp(9));
        bg.setStroke(dp(1), 0xFF64748B);
        panel.setBackground(bg);

        LinearLayout header = row();
        panel.addView(header);
        TextView handle = cell("↕", 0xFF334155);
        header.addView(handle, new LinearLayout.LayoutParams(dp(26), dp(27)));
        TextView title = cell("⏱ TA", 0xFF1A2535);
        title.setTextSize(12f);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, dp(27), 1f));
        settingsToggle = cell("⚙", 0xFF334155);
        settingsToggle.setContentDescription("Show or hide delay, randomisation and repeats");
        header.addView(settingsToggle, new LinearLayout.LayoutParams(dp(30), dp(27)));
        TextView close = cell("×", 0xFF7F1D1D);
        close.setTextSize(17f);
        close.setContentDescription("Stop and close Time Attack");
        header.addView(close, new LinearLayout.LayoutParams(dp(27), dp(27)));
        close.setOnClickListener(v -> {
            if (swipeEditor != null) {
                toast("Use SAVE or CANCEL before closing the swipe editor");
                return;
            }
            stopRun("Stopped");
            stopSelf();
        });
        settingsToggle.setOnClickListener(v -> {
            if (swipeEditor != null) {
                toast("Finish editing with SAVE or CANCEL");
                return;
            }
            settingsExpanded = !settingsExpanded;
            SwipeStore.prefs(this).edit()
                    .putBoolean("floating_settings_expanded", settingsExpanded).apply();
            showSettings();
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
                    panelParams.x = Math.max(0, Math.min(display[0] - dp(45),
                            panelParams.x + Math.round(e.getRawX() - lastX)));
                    panelParams.y = Math.max(0, Math.min(display[1] - dp(45),
                            panelParams.y + Math.round(e.getRawY() - lastY)));
                    lastX = e.getRawX(); lastY = e.getRawY();
                    try { windows.updateViewLayout(panel, panelParams); }
                    catch (RuntimeException ignored) {}
                }
                return true;
            }
        });

        LinearLayout actions = row();
        panel.addView(actions);
        TextView recordButton = cell("● REC", 0xFF854D0E);
        playButton = cell("▶ PLAY", 0xFF166534);
        TextView stopButton = cell("■ STOP", 0xFF7F1D1D);
        for (TextView button : new TextView[]{recordButton, playButton, stopButton})
            button.setTextSize(11f);
        actions.addView(recordButton, weighted(0));
        actions.addView(playButton, weighted(2));
        actions.addView(stopButton, weighted(2));
        recordButton.setOnClickListener(v -> startCapture());
        playButton.setOnClickListener(v -> startRun());
        stopButton.setOnClickListener(v -> stopRun("Stopped"));

        settingsText = new TextView(this);
        settingsText.setTextSize(9.5f);
        settingsText.setSingleLine(true);
        settingsText.setGravity(Gravity.CENTER);
        settingsText.setTextColor(0xFFCBD5E1);
        settingsText.setPadding(0, dp(2), 0, dp(1));
        panel.addView(settingsText);

        settingsPanel = new LinearLayout(this);
        settingsPanel.setOrientation(LinearLayout.VERTICAL);
        panel.addView(settingsPanel);

        LinearLayout timingRow = settingRow();
        settingsPanel.addView(timingRow);
        timingButton = cell("TIMING: FIXED DELAY", 0xFF075985);
        timingButton.setTextSize(10f);
        timingRow.addView(timingButton,new LinearLayout.LayoutParams(-1,dp(29)));
        timingButton.setOnClickListener(v -> {
            if (playing || recording) {
                toast("Press STOP before changing timing mode");
                return;
            }
            boolean next = !SwipeStore.dartTiming(this);
            SwipeStore.prefs(this).edit().putBoolean(
                    SwipeStore.KEY_DART_TIMING,next).apply();
            refresh();
            toast(next ? "Experimental dart-visible timing" :
                    "Fixed delay restored");
        });

        diagnosticText = new TextView(this);
        diagnosticText.setTextSize(9f);
        diagnosticText.setTextColor(0xFFCBD5E1);
        diagnosticText.setMaxLines(3);
        settingsPanel.addView(diagnosticText,new LinearLayout.LayoutParams(-1,-2));

        LinearLayout delayRow = settingRow();
        settingsPanel.addView(delayRow);
        delayValue = settingLabel(delayRow, "Delay", "−", "+",
                () -> shiftDelay(-10), () -> shiftDelay(10),
                () -> shiftDelay(-100), () -> shiftDelay(100));

        LinearLayout randomRow = settingRow();
        settingsPanel.addView(randomRow);
        randomValue = settingLabel(randomRow, "Random", "−", "+",
                () -> shiftRandom(-5), () -> shiftRandom(5),
                null, null);

        LinearLayout repeatRow = settingRow();
        settingsPanel.addView(repeatRow);
        TextView repeatHeader = cell("Repeat", 0xFF1A2535);
        repeatHeader.setTextSize(10f);
        repeatRow.addView(repeatHeader, new LinearLayout.LayoutParams(dp(48), dp(28)));
        repeatValue = cell("", 0xFF334155);
        repeatValue.setTextSize(11f);
        repeatValue.setContentDescription("Tap to cycle repeat count; long press for unlimited");
        repeatRow.addView(repeatValue, new LinearLayout.LayoutParams(0, dp(28), 1f));
        repeatValue.setOnClickListener(v -> cycleRepeats());
        repeatValue.setOnLongClickListener(v -> {
            setRepeats(SwipeStore.UNLIMITED);
            return true;
        });

        LinearLayout speedRow = settingRow();
        settingsPanel.addView(speedRow);
        speedValue = settingLabel(speedRow, "Speed", "−", "+",
                () -> shiftSpeed(-5), () -> shiftSpeed(5),
                () -> shiftSpeed(-20), () -> shiftSpeed(20));

        // Tracking is opt-in. Screenshots are analyzed entirely in memory;
        // never stored or transmitted outside this phone.
        LinearLayout autoRow = settingRow();
        settingsPanel.addView(autoRow);
        autoBoardButton = cell("◎ AUTO BOARD OFF", 0xFF334155);
        autoBoardButton.setTextSize(10f);
        autoBoardButton.setContentDescription(
                "Enable visual correction for a shrinking rotating dartboard");
        autoRow.addView(autoBoardButton, new LinearLayout.LayoutParams(
                0, dp(30), 1f));
        TextView testBoardButton = cell("TEST", 0xFF075985);
        testBoardButton.setTextSize(10f);
        testBoardButton.setContentDescription(
                "Test screenshot and dartboard recognition without throwing");
        autoRow.addView(testBoardButton,
                new LinearLayout.LayoutParams(dp(42), dp(30)));
        testBoardButton.setOnClickListener(v -> testBoardDetection());

        LinearLayout calibrationRow = settingRow();
        settingsPanel.addView(calibrationRow);
        TextView calibrationButton = cell("◎ CALIBRATE BOARD", 0xFF075985);
        calibrationButton.setTextSize(10f);
        calibrationButton.setContentDescription(
                "Mark the centre and outer edge of the current dartboard");
        calibrationRow.addView(calibrationButton,
                new LinearLayout.LayoutParams(-1, dp(29)));
        calibrationButton.setOnClickListener(v -> openBoardCalibration());
        calibrationButton.setOnLongClickListener(v -> {
            if (playing || boardCalibration != null) return true;
            boardHintRadius = 0f;
            boardHintX = .5f;
            boardHintY = .425f;
            boardCaptureIssue = "Manual centre cleared. Tap TEST.";
            toast("Board calibration reset to automatic");
            refresh();
            return true;
        });

        autoBoardButton.setOnClickListener(v -> {
            if (playing && dartTimingRun) {
                toast("Press STOP before changing Auto Board");
                return;
            }
            boolean next = !SwipeStore.autoBoardEnabled(this);
            SwipeStore.prefs(this).edit()
                    .putBoolean(SwipeStore.KEY_AUTO_BOARD, next).apply();
            if (playing && next) startBoardTracking(generation);
            if (!next) {
                boardPose = null;
                boardCaptureIssue = "Auto Board disabled";
                visualTracker.reset();
            }
            refresh();
            toast(next ? "AUTO BOARD: calibrate with board visible"
                    : "AUTO BOARD OFF: replay unchanged");
        });
        LinearLayout correctionRow = settingRow();
        settingsPanel.addView(correctionRow);
        boardStrengthValue = settingLabel(correctionRow, "Aim", "−", "+",
                () -> shiftBoardStrength(-10), () -> shiftBoardStrength(10),
                () -> shiftBoardStrength(-25), () -> shiftBoardStrength(25));

        LinearLayout editLaunchRow = settingRow();
        settingsPanel.addView(editLaunchRow);
        editOpenButton = cell("✎ EDIT SWIPE", 0xFF075985);
        editOpenButton.setTextSize(11f);
        editLaunchRow.addView(editOpenButton,
                new LinearLayout.LayoutParams(0, dp(30), 1f));
        editOpenButton.setOnClickListener(v -> openSwipeEditor());
        restorePreviousButton = cell("↶ OLD", 0xFF334155);
        restorePreviousButton.setTextSize(10f);
        editLaunchRow.addView(restorePreviousButton,
                new LinearLayout.LayoutParams(dp(54), dp(30)));
        restorePreviousButton.setContentDescription(
                "Restore the recording from before the last editor save");
        restorePreviousButton.setOnClickListener(v -> {
            if (playing || recording || swipeEditor != null) {
                toast("Stop playback and close the editor first");
                return;
            }
            if (SwipeStore.restorePrevious(this)) {
                status = "Previous swipe restored";
                refresh();
            } else toast("No previous saved edit available");
        });

        // Expanded precision controls appear only while a swipe is being
        // edited. Normal PLAY/STOP overlay stays tiny.
        editorControlsPanel = createEditorControls();
        editorControlsPanel.setVisibility(View.GONE);
        panel.addView(editorControlsPanel);

        statusText = new TextView(this);
        statusText.setTextSize(9.5f);
        statusText.setSingleLine(true);
        statusText.setGravity(Gravity.CENTER);
        statusText.setTextColor(0xFF5EEAD4);
        statusText.setPadding(dp(1), dp(2), dp(1), dp(2));
        panel.addView(statusText);

        int[] screen = SwipeStore.screen(this);
        panelParams = new WindowManager.LayoutParams(
                Math.max(dp(154), Math.min(dp(178), screen[0] - dp(8))),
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
            showSettings();
            refresh();
        } catch (RuntimeException e) {
            panel = null;
            toast("Floating panel could not open");
            stopSelf();
        }
    }

    /** Full editing controls appear only while editing; the small floating
     * PLAY / STOP control is unchanged when the editor is closed. */
    private LinearLayout createEditorControls() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        TextView heading = cell("Edit recorded swipe · unsaved", 0xFF1A2535);
        heading.setTextSize(10f);
        root.addView(heading, new LinearLayout.LayoutParams(-1, dp(25)));

        // These three actions are pinned at the top, like Darts Snap 3.5.
        LinearLayout actions = settingRow();
        root.addView(actions);
        editorTestButton = editorButton(actions, "▶ TEST", 0xFF0369A1,
                () -> testEditedSwipe());
        editorSaveButton = editorButton(actions, "✓ SAVE", 0xFF166534,
                () -> finishSwipeEdit(true));
        editorButton(actions, "× CANCEL", 0xFF7F1D1D,
                () -> finishSwipeEdit(false));

        LinearLayout modeRow = settingRow();
        root.addView(modeRow);
        editorModeValue = editorButton(modeRow, "Whole", 0xFF334155,
                () -> {
                    if (swipeEditor == null || editTesting) return;
                    swipeEditor.setMode((swipeEditor.getMode() + 1) % 3);
                    refreshEditorLabels();
                });
        editorStepValue = editorButton(modeRow, "1 dp", 0xFF334155,
                () -> {
                    if (swipeEditor == null || editTesting) return;
                    editorStepIndex = (editorStepIndex + 1) % EDIT_STEPS_DP.length;
                    refreshEditorLabels();
                });
        editorButton(modeRow, "↶", 0xFF334155, () -> editAction("undo"));
        editorButton(modeRow, "Reset", 0xFF7C2D12, () -> editAction("reset"));

        LinearLayout arrows = settingRow();
        root.addView(arrows);
        editorButton(arrows, "←", 0xFF334155, () -> editAction("left"));
        editorButton(arrows, "↑", 0xFF334155, () -> editAction("up"));
        editorButton(arrows, "↓", 0xFF334155, () -> editAction("down"));
        editorButton(arrows, "→", 0xFF334155, () -> editAction("right"));

        LinearLayout geometry = settingRow();
        root.addView(geometry);
        editorButton(geometry, "↶0.25°", 0xFF334155,
                () -> editAction("rotateLeft"));
        editorButton(geometry, "↷0.25°", 0xFF334155,
                () -> editAction("rotateRight"));
        editorButton(geometry, "−0.5%", 0xFF334155,
                () -> editAction("shorter"));
        editorButton(geometry, "+0.5%", 0xFF334155,
                () -> editAction("longer"));

        LinearLayout duration = settingRow();
        root.addView(duration);
        editorButton(duration, "−", 0xFF334155,
                () -> editAction("durationMinus"));
        editorDurationValue = editorButton(duration, "Duration", 0xFF1A2535,
                () -> editAction("durationStep"));
        editorButton(duration, "+", 0xFF334155,
                () -> editAction("durationPlus"));
        editorDurationStepValue = editorButton(duration, "100ms", 0xFF334155,
                () -> editAction("durationStep"));

        TextView note = cell(
                "Drag yellow line / cyan start / orange end on the game screen.",
                0xFF1A2535);
        note.setTextSize(9f);
        note.setPadding(dp(3), dp(3), dp(3), dp(3));
        note.setMaxLines(3);
        root.addView(note, new LinearLayout.LayoutParams(-1, -2));
        return root;
    }

    private TextView editorButton(LinearLayout parent, String label, int color,
                                  Runnable action) {
        TextView button = cell(label, color);
        button.setTextSize(10f);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(31), 1f);
        p.setMargins(dp(1), dp(1), dp(1), dp(1));
        parent.addView(button, p);
        button.setOnClickListener(v -> action.run());
        return button;
    }

    private void refreshEditorLabels() {
        if (swipeEditor == null || editorModeValue == null) return;
        String[] modes = {"Whole", "Start", "End"};
        editorModeValue.setText(modes[swipeEditor.getMode()]);
        editorStepValue.setText(EDIT_STEPS_DP[editorStepIndex] + "dp");
        editorDurationValue.setText(editedDurationMs + "ms");
        editorDurationStepValue.setText("±" +
                DURATION_STEPS_MS[editorDurationStepIndex] + "ms");
        editorTestButton.setAlpha(editTesting ? .45f : 1f);
        editorSaveButton.setAlpha(editTesting ? .45f : 1f);
    }

    /** Edit only this app's saved recording. No original data is changed
     * until a successful explicit SAVE. */
    private void openSwipeEditor() {
        if (playing || recording || swipeEditor != null || boardCalibration != null) {
            toast("Stop playback or recording first");
            return;
        }
        SwipeStore.Recording source = SwipeStore.load(this);
        if (source == null) {
            toast("Record a tap or swipe with REC first");
            return;
        }
        int[] screen = SwipeStore.screen(this);
        if (!SwipeStore.compatibleOrientation(source, screen[0], screen[1])) {
            toast("Screen orientation changed. Edit in the recorded orientation.");
            return;
        }
        ArrayList<PointF> path = new ArrayList<>();
        for (SwipeStore.Sample sample : source.samples)
            path.add(new PointF(sample.x, sample.y));
        editingSource = source;
        editedDurationMs = source.durationMs;
        editorStepIndex = 1;
        editorDurationStepIndex = 1;
        swipeEditor = new SwipePathEditorView(this, path, () -> {});
        swipeEditorParams = new WindowManager.LayoutParams(-1, -1,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        swipeEditorParams.gravity = Gravity.TOP | Gravity.LEFT;
        try {
            windows.addView(swipeEditor, swipeEditorParams);
            // The swipe canvas intercepts only game touches. Keep the
            // floating TEST/SAVE/CANCEL panel ABOVE the editor layer.
            windows.removeViewImmediate(panel);
            windows.addView(panel, panelParams);
            status = "Edit swipe · changes not saved";
            showSettings();
            refresh();
        } catch (RuntimeException e) {
            if (swipeEditor != null) {
                try { windows.removeViewImmediate(swipeEditor); }
                catch (RuntimeException ignored) {}
            }
            swipeEditor = null;
            swipeEditorParams = null;
            editingSource = null;
            if (panel != null && panel.getParent() == null) {
                try { windows.addView(panel, panelParams); }
                catch (RuntimeException ignored) {}
            }
            showSettings();
            toast("Swipe editor could not open");
        }
    }

    private void editAction(String action) {
        if (swipeEditor == null || editTesting) return;
        float step = EDIT_STEPS_DP[editorStepIndex];
        boolean okay = true;
        switch (action) {
            case "left": okay = swipeEditor.fineAdjust(-step, 0f, 1f, 0f); break;
            case "right": okay = swipeEditor.fineAdjust(step, 0f, 1f, 0f); break;
            case "up": okay = swipeEditor.fineAdjust(0f, -step, 1f, 0f); break;
            case "down": okay = swipeEditor.fineAdjust(0f, step, 1f, 0f); break;
            case "rotateLeft": okay = swipeEditor.fineAdjust(0f, 0f, 1f, -.25f); break;
            case "rotateRight": okay = swipeEditor.fineAdjust(0f, 0f, 1f, .25f); break;
            case "shorter": okay = swipeEditor.fineAdjust(0f, 0f, .995f, 0f); break;
            case "longer": okay = swipeEditor.fineAdjust(0f, 0f, 1.005f, 0f); break;
            case "undo": okay = swipeEditor.undo(); break;
            case "reset":
                okay = swipeEditor.reset();
                editedDurationMs = editingSource.durationMs;
                break;
            case "durationPlus":
                editedDurationMs = Math.min(30000L,
                        editedDurationMs + DURATION_STEPS_MS[editorDurationStepIndex]);
                break;
            case "durationMinus":
                editedDurationMs = Math.max(25L,
                        editedDurationMs - DURATION_STEPS_MS[editorDurationStepIndex]);
                break;
            case "durationStep":
                editorDurationStepIndex = (editorDurationStepIndex + 1) %
                        DURATION_STEPS_MS.length;
                break;
        }
        if (!okay && !"undo".equals(action))
            toast("Can't move swipe outside screen boundary");
        refreshEditorLabels();
    }

    private SwipeStore.Recording editedDraft() {
        if (swipeEditor == null || editingSource == null) return null;
        ArrayList<PointF> points = swipeEditor.getPoints();
        if (points.size() != editingSource.samples.size()) return null;
        ArrayList<SwipeStore.Sample> samples = new ArrayList<>();
        long prior = 0L;
        for (int i = 0; i < points.size(); i++) {
            PointF p = points.get(i);
            long originalMs = editingSource.samples.get(i).timeMs;
            long time = i == 0 ? 0L : Math.round(
                    originalMs * (double)editedDurationMs /
                            Math.max(1L, editingSource.durationMs));
            prior = Math.max(prior, Math.min(editedDurationMs, time));
            samples.add(new SwipeStore.Sample(p.x, p.y, prior));
        }
        return new SwipeStore.Recording(editingSource.width,
                editingSource.height, editedDurationMs, samples);
    }

    private void testEditedSwipe() {
        if (swipeEditor == null || editTesting) return;
        if (!ReplayAccessibilityService.isAvailable()) {
            toast("Enable Time Attack Accessibility replay to TEST");
            return;
        }
        int[] screen = SwipeStore.screen(this);
        if (!SwipeStore.compatibleOrientation(editingSource, screen[0], screen[1])) {
            toast("Screen orientation changed, TEST cancelled");
            return;
        }
        SwipeStore.Recording draft = editedDraft();
        if (draft == null) return;
        SwipeStore.Recording playback = SwipeStore.atSpeed(
                draft, SwipeStore.speedPercent(this));
        editTesting = true;
        int sequence = ++editTestGeneration;
        status = "TEST unsaved swipe · STOP to abort";
        setEditorTouchable(false);
        refresh();
        handler.postDelayed(() -> {
            if (!editTesting || sequence != editTestGeneration) return;
            final boolean[] delivered = {false};
            handler.postDelayed(() -> {
                if (editTesting && sequence == editTestGeneration && !delivered[0]) {
                    delivered[0] = true;
                    finishEditorTest(false, sequence);
                }
            }, playback.durationMs + 8000L);
            boolean accepted = ReplayAccessibilityService.send(
                    playback, screen[0], screen[1], success -> {
                        if (delivered[0]) return;
                        delivered[0] = true;
                        finishEditorTest(success, sequence);
                    });
            if (!accepted && !delivered[0]) {
                delivered[0] = true;
                finishEditorTest(false, sequence);
            }
        }, 140L); // Let the touch-through editor flag reach WindowManager.
    }

    private void setEditorTouchable(boolean touchable) {
        if (swipeEditor == null || swipeEditorParams == null) return;
        swipeEditorParams.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN |
                (touchable ? 0 : WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
        swipeEditorParams.alpha = touchable ? 1f : 0f;
        try { windows.updateViewLayout(swipeEditor, swipeEditorParams); }
        catch (RuntimeException ignored) {}
    }

    private void finishEditorTest(boolean success, int sequence) {
        if (!editTesting || sequence != editTestGeneration) return;
        editTesting = false;
        editTestGeneration++;
        status = success ? "TEST complete · SAVE to keep edits"
                : "TEST stopped or cancelled · edits unsaved";
        handler.postDelayed(() -> {
            if (swipeEditor != null) setEditorTouchable(true);
        }, 180L);
        refresh();
    }

    private void finishSwipeEdit(boolean save) {
        if (swipeEditor == null) return;
        if (editTesting) {
            toast("Stop or finish TEST before SAVE / CANCEL");
            return;
        }
        if (save) {
            SwipeStore.Recording result = editedDraft();
            if (result == null || !SwipeStore.saveEdited(this, result)) {
                toast("SAVE failed. Your previous recording is still safe.");
                return;
            }
        }
        try { windows.removeViewImmediate(swipeEditor); }
        catch (RuntimeException ignored) {}
        swipeEditor = null;
        swipeEditorParams = null;
        editingSource = null;
        status = save ? "✓ Edited swipe saved · old copy kept"
                : "Edit cancelled · original recording unchanged";
        showSettings();
        refresh();
    }

    private LinearLayout settingRow() {
        LinearLayout row = row();
        row.setPadding(0, dp(1), 0, dp(1));
        return row;
    }

    private TextView settingLabel(LinearLayout row, String name,
                                  String minus, String plus,
                                  Runnable decrement, Runnable increment,
                                  Runnable bigDecrement, Runnable bigIncrement) {
        TextView label = cell(name, 0xFF1A2535);
        label.setTextSize(10f);
        row.addView(label, new LinearLayout.LayoutParams(dp(48), dp(27)));
        TextView left = cell(minus, 0xFF334155);
        left.setContentDescription("Decrease " + name);
        row.addView(left, new LinearLayout.LayoutParams(dp(27), dp(27)));
        left.setOnClickListener(v -> decrement.run());
        if (bigDecrement != null)
            left.setOnLongClickListener(v -> { bigDecrement.run(); return true; });
        TextView value = cell("", 0xFF243247);
        value.setTextSize(10f);
        row.addView(value, new LinearLayout.LayoutParams(0, dp(27), 1f));
        TextView right = cell(plus, 0xFF334155);
        right.setContentDescription("Increase " + name);
        row.addView(right, new LinearLayout.LayoutParams(dp(27), dp(27)));
        right.setOnClickListener(v -> increment.run());
        if (bigIncrement != null)
            right.setOnLongClickListener(v -> { bigIncrement.run(); return true; });
        return value;
    }

    private void showSettings() {
        if (settingsPanel == null) return;
        boolean editing = swipeEditor != null;
        settingsPanel.setVisibility(!editing && settingsExpanded ? View.VISIBLE : View.GONE);
        editorControlsPanel.setVisibility(editing ? View.VISIBLE : View.GONE);
        settingsToggle.setText(editing ? "✎" : settingsExpanded ? "⚙▲" : "⚙");
        if (panelParams != null) {
            int[] size = SwipeStore.screen(this);
            panelParams.width = Math.min(size[0] - dp(8), dp(editing ? 222 : 178));
        }
        if (panel != null && panelParams != null) {
            try { windows.updateViewLayout(panel, panelParams); }
            catch (RuntimeException ignored) {}
        }
        refresh();
    }

    private void shiftDelay(int changeMs) {
        int now = SwipeStore.baseDelay(this);
        int next = Math.max(SwipeStore.MIN_DELAY_MS,
                Math.min(SwipeStore.MAX_DELAY_MS, now + changeMs));
        SwipeStore.prefs(this).edit().putInt(SwipeStore.KEY_DELAY, next).apply();
        refresh();
    }

    private void shiftRandom(int changePercent) {
        int now = SwipeStore.randomPercent(this);
        int next = Math.max(0, Math.min(50, now + changePercent));
        SwipeStore.prefs(this).edit().putInt(SwipeStore.KEY_RANDOM, next).apply();
        refresh();
    }

    private void shiftBoardStrength(int change) {
        int now = SwipeStore.boardStrength(this);
        int next = Math.max(0, Math.min(AimCorrection.MAX_STRENGTH, now + change));
        SwipeStore.prefs(this).edit()
                .putInt(SwipeStore.KEY_BOARD_STRENGTH, next).apply();
        refresh();
    }

    private void shiftSpeed(int change) {
        int now = SwipeStore.speedPercent(this);
        int next = Math.max(10, Math.min(100, now + change));
        SwipeStore.prefs(this).edit().putInt(SwipeStore.KEY_SPEED, next).apply();
        refresh();
    }

    private void cycleRepeats() {
        setRepeats(SwipeStore.nextRepeat(SwipeStore.repeats(this)));
    }

    private void setRepeats(int value) {
        SwipeStore.prefs(this).edit().putInt(SwipeStore.KEY_REPEAT, value).apply();
        if (playing) repetitions = value; // change the active run, too
        refresh();
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private LinearLayout.LayoutParams weighted(int marginLeft) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(35), 1f);
        p.setMargins(dp(marginLeft), dp(1), dp(1), dp(1));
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
        SwipeStore.Recording stored = SwipeStore.load(this);
        int base = SwipeStore.baseDelay(this);
        int jitter = SwipeStore.randomPercent(this);
        settingsText.setText(base + "ms ±" + jitter + "% · " +
                SwipeStore.repeatLabel(SwipeStore.repeats(this)));
        if (timingButton != null)
            timingButton.setText(SwipeStore.dartTiming(this) ?
                    "TIMING: DART VISIBLE (BETA)" : "TIMING: FIXED DELAY");
        if (SwipeStore.dartTiming(this))
            settingsText.setText("Dart visible · " +
                    SwipeStore.repeatLabel(SwipeStore.repeats(this)));
        if (diagnosticText != null)
            diagnosticText.setText((playing ? (liveTimingRun ? "LIVE" : dartTimingRun ? "SCREENSHOT" : "FIXED") :
                    (LiveCaptureService.active() ? "LIVE CAPTURE READY" : "Live capture off")) +
                    " · frame " + captureInterval + "ms · wait " + readyWait +
                    "ms\nSwipe " + requestedDuration + "/" + throwElapsed +
                    "ms · interval " + throwInterval + "ms");
        delayValue.setText(base + "ms");
        randomValue.setText("±" + jitter + "%");
        speedValue.setText(SwipeStore.speedPercent(this) + "%");
        boolean auto = SwipeStore.autoBoardEnabled(this);
        autoBoardButton.setText(auto ? "◎ AUTO BOARD ON" : "◎ AUTO BOARD OFF");
        if (auto && boardPose != null && playing && boardFrameFailures == 0) {
            settingsText.setText("Board " + Math.round(boardPose.scale * 100f) +
                    "% " + Math.round(boardPose.rotation) + "°  · " +
                    SwipeStore.repeatLabel(SwipeStore.repeats(this)));
        } else if (auto && playing) {
            settingsText.setText(boardCaptureIssue);
        }
        int aim = SwipeStore.boardStrength(this);
        boardStrengthValue.setText(aim == AimCorrection.NEUTRAL ? "150% base" : aim + "%");
        repeatValue.setText(SwipeStore.repeats(this) == SwipeStore.UNLIMITED
                ? "∞ Unlimited" : SwipeStore.repeats(this) + " ↻");
        statusText.setText(status + (stored == null ? " · REC first" : ""));
        playButton.setEnabled(!playing && !recording && swipeEditor == null && stored != null);
        editOpenButton.setEnabled(!playing && !recording && stored != null);
        editOpenButton.setAlpha(editOpenButton.isEnabled() ? 1f : .45f);
        restorePreviousButton.setEnabled(!playing && !recording
                && SwipeStore.hasPrevious(this));
        restorePreviousButton.setAlpha(restorePreviousButton.isEnabled() ? 1f : .45f);
        if (editorTestButton != null) {
            editorTestButton.setEnabled(swipeEditor != null && !editTesting);
            editorSaveButton.setEnabled(swipeEditor != null && !editTesting);
            refreshEditorLabels();
        }
        playButton.setAlpha(playButton.isEnabled() ? 1f : .45f);
        updateNotification();
    }

    private void startCapture() {
        if (recording || recordingConfirmation != null || panel == null || boardCalibration != null) return;
        if (swipeEditor != null) {
            toast("Use SAVE or CANCEL before recording another swipe");
            return;
        }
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
        if (captured == null) {
            status = "No valid recording; old swipe unchanged";
            refresh();
            return;
        }
        status = "Recording not saved";
        refresh();
        try {
            AlertDialog dialog = new AlertDialog.Builder(this,
                    android.R.style.Theme_Material_Dialog_Alert)
                    .setTitle(SwipeStore.load(this) == null ?
                            "Save recording?" : "Replace saved recording?")
                    .setMessage("Nothing has been replaced yet. Save this new recording? The previous recording will be backed up.")
                    .setPositiveButton("SAVE", (d, which) -> {
                        status = SwipeStore.save(this, captured) ?
                                "Saved; previous recording backed up" :
                                "Save failed; old recording unchanged";
                        refresh();
                    })
                    .setNegativeButton("CANCEL", (d, which) -> {
                        status = "Cancelled; old recording unchanged";
                        refresh();
                    }).create();
            dialog.getWindow().setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);
            dialog.setCanceledOnTouchOutside(false);
            dialog.setOnCancelListener(d -> {
                status = "Cancelled; old recording unchanged";
                refresh();
            });
            dialog.setOnDismissListener(d -> recordingConfirmation = null);
            recordingConfirmation = dialog;
            dialog.show();
        } catch (RuntimeException error) {
            recordingConfirmation = null;
            status = "Confirmation unavailable; old recording unchanged";
            refresh();
        }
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

    /** One-shot diagnostic. Uses a fresh tracker and never changes the
     * user's saved swipe, runtime calibration, or replay state. */
    /** Manual hint is only valid for this session and the board currently
     * shown. It is not saved with the recorded swipe and never throws a dart. */
    private void openBoardCalibration() {
        if (playing || recording || swipeEditor != null || boardCalibration != null) {
            toast("Press STOP and close the editor before calibration");
            return;
        }
        boardCalibration = new BoardCalibrationView(this,
                new BoardCalibrationView.Listener() {
                    @Override public void onCalibrated(
                            float cx, float cy, float radiusFraction) {
                        boardHintX = cx;
                        boardHintY = cy;
                        boardHintRadius = radiusFraction;
                        boardCaptureIssue = "Circle marked: tap TEST, then PLAY";
                        closeBoardCalibration();
                        toast("Board marked. Tap TEST; your swipe is unchanged");
                    }
                    @Override public void onCancelled() {
                        closeBoardCalibration();
                        toast("Board calibration cancelled");
                    }
                });
        boardCalibrationParams = new WindowManager.LayoutParams(-1, -1,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        boardCalibrationParams.gravity = Gravity.TOP | Gravity.LEFT;
        try {
            windows.addView(boardCalibration, boardCalibrationParams);
            if (panel != null) panel.setVisibility(View.GONE);
            toast("Tap centre of the dartboard, then the outside circle");
        } catch (RuntimeException error) {
            boardCalibration = null;
            boardCalibrationParams = null;
            if (panel != null) panel.setVisibility(View.VISIBLE);
            toast("Calibration overlay could not open");
        }
    }

    private void closeBoardCalibration() {
        if (boardCalibration != null) {
            try { windows.removeViewImmediate(boardCalibration); }
            catch (RuntimeException ignored) {}
            boardCalibration = null;
        }
        boardCalibrationParams = null;
        if (panel != null) panel.setVisibility(View.VISIBLE);
        refresh();
    }

    private void testBoardDetection() {
        if (playing || recording || swipeEditor != null) {
            toast("Stop replay and close editing before TEST BOARD");
            return;
        }
        if (!ReplayAccessibilityService.isAvailable()) {
            toast("Enable Mini Accessibility replay first");
            return;
        }
        toast("Checking visible board...");
        ReplayAccessibilityService.captureBoard((pixels, width, height, error) -> {
            if (error != null) {
                boardCaptureIssue = error;
                toast("BOARD TEST: " + error);
                return;
            }
            if (pixels == null) {
                toast("BOARD TEST: no screen pixels");
                return;
            }
            BoardVisualTracker detector = new BoardVisualTracker();
            if (boardHintRadius > 0f)
                detector.setHint(boardHintX, boardHintY, boardHintRadius);
            BoardVisualTracker.Pose test = detector.update(pixels, width, height);
            if (test == null) {
                boardCaptureIssue = "Searching for board";
                toast("BOARD TEST: board not found. Try CALIBRATE BOARD.");
            } else {
                boardCaptureIssue = "Board detected";
                toast("BOARD FOUND: " + width + "x" + height
                        + ", confidence " + Math.round(test.confidence * 100f) + "%");
            }
        });
    }

    private void startBoardTracking(int turn) {
        boardPose = null;
        boardFrameFailures = 0;
        boardCaptureIssue = "Waiting for screenshot";
        visualTracker.reset();
        if (boardHintRadius > 0f)
            visualTracker.setHint(boardHintX, boardHintY, boardHintRadius);
        boardWaitingAt = SystemClock.elapsedRealtime();
        takeBoardFrame(turn);
    }

    private void takeBoardFrame(int turn) {
        if (!playing || generation != turn || !SwipeStore.autoBoardEnabled(this))
            return;
        boolean accepted = ReplayAccessibilityService.captureBoard((pixels, width, height, error) -> {
            if (!playing || generation != turn || !SwipeStore.autoBoardEnabled(this))
                return;
            BoardVisualTracker.Pose updated = (pixels == null) ? null :
                    visualTracker.update(pixels, width, height);
            if (updated != null) {
                boardPose = updated;
                boardFrameFailures = 0;
                boardCaptureIssue = "";
                boardWaitingAt = SystemClock.elapsedRealtime();
            } else {
                boardFrameFailures++;
                boardCaptureIssue = error != null ? error :
                        "Searching for board";
                // Android explicitly denied screenshot access: show why, do
                // not keep retrying and never replay onto an unknown screen.
                if (error != null && (error.contains("(2)") ||
                        error.contains("(6)") || error.contains("required"))) {
                    toast(boardCaptureIssue);
                    stopRun("Auto Board: " + boardCaptureIssue);
                    return;
                }
            }
            if (boardFrameFailures > 7 &&
                    SystemClock.elapsedRealtime() - boardWaitingAt > 9000L) {
                toast("AUTO BOARD: " + boardCaptureIssue);
                stopRun("Auto Board: " + boardCaptureIssue);
                return;
            }
            refresh();
            handler.postDelayed(() -> takeBoardFrame(turn), 1000L);
        });
        if (!accepted && playing && generation == turn) {
            toast("AUTO BOARD: " + boardCaptureIssue);
            stopRun("Auto Board: " + boardCaptureIssue);
        }
    }

    private void startRun() {
        if (playing || recording || recordingConfirmation != null || swipeEditor != null || boardCalibration != null) return;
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
        dartTimingRun = SwipeStore.dartTiming(this);
        liveTimingRun = dartTimingRun && LiveCaptureService.active();
        lastCaptureAt=lastLiveFrameAt=captureInterval=readyWait=throwStartedAt=
                throwElapsed=requestedDuration=throwInterval=0L;
        captureLastSeenAt=SystemClock.elapsedRealtime();
        visibleSince=lastTimingUiAt=0L;
        absentFrames=0;
        recoveryUsed=false;
        readinessEvidence.reset();
        lastShapeLevel=DartPresenceDetector.NONE;
        if (dartTimingRun) {
            visualTracker.reset();
            boardPose = null;
            boardFrameFailures = 0;
            boardWaitingAt = SystemClock.elapsedRealtime();
            lastBoardCheck = 0L;
            dartArmed = true;
            if (boardHintRadius > 0f)
                visualTracker.setHint(boardHintX, boardHintY, boardHintRadius);
            planNext(turn,swipe);
            takeDartFrame(turn,swipe);
        } else {
            if (SwipeStore.autoBoardEnabled(this)) startBoardTracking(turn);
            planNext(turn, swipe);
        }
    }

    /** One timing loop. Live mode consumes only fresh frames from the
     * user-consented capture service, and stops if that session ends. */
    private void takeDartFrame(int turn, SwipeStore.Recording swipe) {
        if (!playing || generation != turn || !dartTimingRun) return;
        if (liveTimingRun) {
            if (!LiveCaptureService.active()) {
                stopRun("Live capture ended");
                return;
            }
            LiveCaptureService.Frame f=LiveCaptureService.frame();
            long now=SystemClock.elapsedRealtime();
            if(f!=null && f.at>lastLiveFrameAt && now-f.at<=500L) {
                lastLiveFrameAt=f.at;
                handleDartFrame(turn,swipe,f.pixels,f.width,f.height,null,f.at);
            } else {
                // A short gap between frames is not a recognition timeout.
                // Keep capture health independent of the ready-dart wait.
                if(now-captureLastSeenAt>3500L) {
                    stopRun("Live capture stalled; restart sharing");
                    return;
                }
                if(dartAwaiting && now-dartWaitingAt>10000L) {
                    stopRun("No new dart recognized");
                    return;
                }
                handler.postDelayed(() -> takeDartFrame(turn,swipe),45L);
            }
            return;
        }
        boolean accepted = ReplayAccessibilityService.captureBoard((pixels,w,h,error) ->
                handleDartFrame(turn,swipe,pixels,w,h,error,SystemClock.elapsedRealtime()));
        if (!accepted && playing && generation == turn)
            stopRun("Dart timing: screenshot unavailable");
    }

    private void handleDartFrame(int turn,SwipeStore.Recording swipe,
                                 int[] pixels,int w,int h,String error,long frameAt) {
        if (!playing || generation != turn || !dartTimingRun) return;
        long now=SystemClock.elapsedRealtime();
        if (error != null && (error.contains("(2)") ||
                error.contains("(6)") || error.contains("required"))) {
            stopRun("Dart timing: " + error);
            return;
        }
        if (pixels != null) {
            captureLastSeenAt=now;
            if(lastCaptureAt>0L) captureInterval=frameAt-lastCaptureAt;
            lastCaptureAt=frameAt;
            if (lastBoardCheck==0L || now-lastBoardCheck >= 1000L) {
                lastBoardCheck=now;
                BoardVisualTracker.Pose updated=visualTracker.update(pixels,w,h);
                if (updated!=null) {
                    boardPose=updated;
                    boardFrameFailures=0;
                    boardWaitingAt=now;
                    boardCaptureIssue="";
                } else {
                    boardFrameFailures++;
                    boardCaptureIssue="Searching for board";
                }
            }
            lastShapeLevel=DartPresenceDetector.classify(pixels,w,h);
            boolean visible=readinessEvidence.observe(lastShapeLevel,frameAt,liveTimingRun);
            boolean possible=liveTimingRun && lastShapeLevel==DartPresenceDetector.POSSIBLE;
            if (!visible && !possible) {
                visibleSince=0L;
                absentFrames++;
                // Require a genuine departure in live mode, rather than
                // a single colour-animation flicker. Screenshot fallback
                // retains its existing single-observation behavior.
                if(absentFrames>=(liveTimingRun?2:1)) {
                    dartArmed=true;
                    recoveryUsed=false;
                }
            } else {
                absentFrames=0;
                if(!visible) visibleSince=0L;
                else if(visibleSince==0L) visibleSince=frameAt;
            }
            boolean freshBoard=boardPose!=null && boardFrameFailures==0 &&
                    SystemClock.elapsedRealtime()-boardPose.whenMs<=3000L;
            boolean freshFrame=!liveTimingRun ||
                    SystemClock.elapsedRealtime()-frameAt<=500L;
            // Android completion can mean the game ignored a gesture.
            // If the same dart is still visible, permit ONE recovery after
            // a settled observation. Do not retry blindly on missing frames.
            if (visible && !dartArmed && !recoveryUsed && dartAwaiting &&
                    freshBoard && freshFrame && now-dartWaitingAt>=900L &&
                    frameAt-visibleSince>=500L) {
                recoveryUsed=true;
                dartArmed=true;
            }
            if (visible && dartArmed && dartAwaiting && freshBoard && freshFrame) {
                executeNext(turn,swipe);
            }
        }
        if (!playing || generation!=turn) return;
        if (dartAwaiting && now-dartWaitingAt>10000L) {
            stopRun("Dart timing: no new ready dart found");
            return;
        }
        if (dartAwaiting && now-lastTimingUiAt>=200L) {
            lastTimingUiAt=now;
            long wait=Math.max(0L,now-dartWaitingAt);
            String seconds=(wait/1000L)+"."+(wait%1000L/100L)+"s";
            status=boardPose==null || boardFrameFailures>0 ?
                    "Board wait "+seconds :
                    lastShapeLevel==DartPresenceDetector.POSSIBLE && liveTimingRun ?
                    "Shape check "+seconds : dartArmed ?
                    "Dart wait "+seconds : recoveryUsed ?
                    "Retry wait "+seconds : "Next dart "+seconds;
            refresh();
        }
        handler.postDelayed(() -> takeDartFrame(turn,swipe),liveTimingRun?45L:350L);
    }

    private void planNext(int turn, SwipeStore.Recording swipe) {
        if (!playing || generation != turn) return;
        if (dartTimingRun) {
            dartAwaiting = true;
            dartWaitingAt = SystemClock.elapsedRealtime();
            status = "Waiting for dart";
            refresh();
            return;
        }
        int base = SwipeStore.baseDelay(this);
        int amplitude = base * SwipeStore.randomPercent(this) / 100;
        int jitter = amplitude == 0 ? 0 : random.nextInt(2 * amplitude + 1) - amplitude;
        // 0 ms is intentional: dispatch the next gesture as soon as Android
        // reports the previous gesture completed (no artificial floor).
        int delay = Math.max(0, base + jitter);
        status = "Next " + (completed + 1) + "/" +
                (repetitions == SwipeStore.UNLIMITED ? "∞" : repetitions) +
                " in " + delay + "ms";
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
        // If tracking is selected, never inject on an unknown/hidden board.
        // On match result screens this also prevents accidental menu taps.
        BoardVisualTracker.Pose detected = boardPose;
        if ((SwipeStore.autoBoardEnabled(this) || dartTimingRun) &&
                (detected == null || boardFrameFailures > 0 ||
                SystemClock.elapsedRealtime() - detected.whenMs > 3000L)) {
            if (SystemClock.elapsedRealtime() - boardWaitingAt > 9000L) {
                toast("AUTO BOARD: " + boardCaptureIssue);
                stopRun("Auto Board: " + boardCaptureIssue);
            } else {
                status = "Detecting: " + boardCaptureIssue;
                refresh();
                if (!dartTimingRun)
                    handler.postDelayed(() -> executeNext(turn, swipe), 170L);
            }
            return;
        }
        if (dartTimingRun) {
            if (!dartAwaiting || !dartArmed) return;
            readyWait = SystemClock.elapsedRealtime()-dartWaitingAt;
            dartAwaiting = false;
            dartArmed = false;
            absentFrames=0;
            visibleSince=0L;
            readinessEvidence.reset();
        }
        status = "Playing " + (completed + 1) + "/" +
                (repetitions == SwipeStore.UNLIMITED ? "∞" : repetitions);
        // Unlike earlier builds, NEVER hide or disable the floating controls
        // during PLAY. STOP stays visible and responsive, even on ∞ mode.
        refresh();
        handler.post(() -> {
            if (!playing || generation != turn) return;
            final boolean[] delivered = {false};
            SwipeStore.Recording draft = swipe;
            if (SwipeStore.autoBoardEnabled(this)) {
                draft = BoardVisualTracker.compensate(swipe, boardPose,
                        SwipeStore.boardStrength(this));
            }
            final SwipeStore.Recording playback = SwipeStore.atSpeed(draft,
                    SwipeStore.speedPercent(this));
            long now=SystemClock.elapsedRealtime();
            if(throwStartedAt>0L) throwInterval=now-throwStartedAt;
            throwStartedAt=now;
            requestedDuration=playback.durationMs;
            // Safety recovery if Android never reports a gesture result.
            handler.postDelayed(() -> {
                if (playing && generation == turn && !delivered[0]) {
                    delivered[0] = true;
                    finishOne(turn, swipe, false);
                }
            }, playback.durationMs + 8000L);
            ReplayAccessibilityService.send(playback, display[0], display[1],
                    success -> {
                        if (delivered[0]) return;
                        delivered[0] = true;
                        finishOne(turn, swipe, success);
                    });
        });
    }

    private void finishOne(int turn, SwipeStore.Recording swipe, boolean success) {
        if (!playing || generation != turn) return;
        if (throwStartedAt>0L) throwElapsed=SystemClock.elapsedRealtime()-throwStartedAt;
        // Android has already completed the injected gesture, so don't add
        // an extra 140 ms artificial pause before scheduling the next one.
        if (!success) {
            stopRun("Gesture was cancelled or rejected");
            return;
        }
        if (completed < Integer.MAX_VALUE) completed++;
        if (repetitions != SwipeStore.UNLIMITED && completed >= repetitions)
            stopRun("Finished " + completed + " actions");
        else planNext(turn, swipe);
    }

    private void stopRun(String message) {
        if (editTesting) finishEditorTest(false, editTestGeneration);
        playing = false;
        dartTimingRun = false;
        liveTimingRun = false;
        dartAwaiting = false;
        dartArmed = false;
        readinessEvidence.reset();
        boardPose = null;
        boardFrameFailures = 0;
        visualTracker.reset();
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
        stopService(new Intent(this,LiveCaptureService.class));
        if (recordingConfirmation != null) recordingConfirmation.dismiss();
        playing = false;
        recording = false;
        generation++;
        handler.removeCallbacksAndMessages(null);
        if (boardCalibration != null) {
            try { windows.removeViewImmediate(boardCalibration); }
            catch (RuntimeException ignored) {}
            boardCalibration = null;
        }
        if (capture != null) {
            try { windows.removeViewImmediate(capture); }
            catch (RuntimeException ignored) {}
            capture = null;
        }
        if (swipeEditor != null) {
            try { windows.removeViewImmediate(swipeEditor); }
            catch (RuntimeException ignored) {}
            swipeEditor = null;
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
