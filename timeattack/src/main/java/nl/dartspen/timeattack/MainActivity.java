package nl.dartspen.timeattack;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.media.projection.MediaProjectionManager;
import android.media.projection.MediaProjectionConfig;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Standalone timing configuration. Playback controls live in an opt-in
 * draggable overlay so Darts Club stays visible while PLAY is pressed.
 */
public final class MainActivity extends Activity {
    private static final int BACKGROUND = 0xFF101725;
    private static final int SURFACE = 0xFF1E293B;
    private static final int CYAN = 0xFF0F766E;
    private static final int GREEN = 0xFF166534;

    private TextView delayLabel, randomLabel, rangeLabel, repeatsLabel;
    private TextView recordingStatus, permissionsStatus;
    private SeekBar delaySlider, randomSlider;
    private int repeatsIndex;
    private static final int CAPTURE_REQUEST = 4202;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().setStatusBarColor(BACKGROUND);
        getWindow().setNavigationBarColor(BACKGROUND);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(BACKGROUND);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(18), dp(18), dp(26));
        root.setFitsSystemWindows(true);
        scroll.addView(root);
        setContentView(scroll);

        TextView heading = label("TIME ATTACK", 25, 0xFFF8FAFC, true);
        root.addView(heading);
        TextView subheading = label(
                "Compact floating PLAY / STOP with adjustable random timing",
                13, 0xFF94A3B8, false);
        root.addView(subheading);
        divider(root);

        delayLabel = label("Base delay: 600 ms", 17, 0xFFF8FAFC, true);
        root.addView(delayLabel);
        TextView delayHelp = label("0–4000 ms in 5 ms steps. 0 ms adds no extra waiting",
                12, 0xFFCBD5E1, false);
        root.addView(delayHelp);
        delaySlider = new SeekBar(this);
        delaySlider.setMax((SwipeStore.MAX_DELAY_MS - SwipeStore.MIN_DELAY_MS) / 5);
        delaySlider.setProgress((SwipeStore.baseDelay(this) - SwipeStore.MIN_DELAY_MS) / 5);
        root.addView(delaySlider);
        delaySlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser) {
                    SwipeStore.prefs(MainActivity.this).edit()
                            .putInt(SwipeStore.KEY_DELAY,
                                    SwipeStore.MIN_DELAY_MS + progress * 5).apply();
                    updateLabels();
                }
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });

        randomLabel = label("Random variation: ±20%", 17, 0xFFF8FAFC, true);
        root.addView(randomLabel);
        TextView jitterHelp = label("Choose 0% for fixed timing, or ±5–50% for variation",
                12, 0xFFCBD5E1, false);
        root.addView(jitterHelp);
        randomSlider = new SeekBar(this);
        randomSlider.setMax(10);
        randomSlider.setProgress(SwipeStore.randomPercent(this) / 5);
        root.addView(randomSlider);
        randomSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser) {
                    SwipeStore.prefs(MainActivity.this).edit()
                            .putInt(SwipeStore.KEY_RANDOM, progress * 5).apply();
                    updateLabels();
                }
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });

        rangeLabel = label("", 13, 0xFF5EEAD4, false);
        root.addView(rangeLabel);
        divider(root);

        TextView repeatHeader = label("Number of actions", 17, 0xFFF8FAFC, true);
        root.addView(repeatHeader);
        int repeatCount = SwipeStore.repeats(this);
        for (int i = 0; i < SwipeStore.REPEAT_COUNTS.length; i++) {
            if (SwipeStore.REPEAT_COUNTS[i] == repeatCount) repeatsIndex = i;
        }
        repeatsLabel = label("", 16, 0xFFF8FAFC, true);
        repeatsLabel.setGravity(Gravity.CENTER);
        repeatsLabel.setPadding(dp(8), dp(14), dp(8), dp(14));
        coloredBackground(repeatsLabel, SURFACE);
        root.addView(repeatsLabel, marginParams(0, 7, 0, 10));
        repeatsLabel.setOnClickListener(v -> {
            repeatsIndex = (repeatsIndex + 1) % SwipeStore.REPEAT_COUNTS.length;
            SwipeStore.prefs(this).edit().putInt(SwipeStore.KEY_REPEAT,
                    SwipeStore.REPEAT_COUNTS[repeatsIndex]).apply();
            updateLabels();
        });
        root.addView(label("Tap to cycle through 1 / 3 / 6 / 9 / 12 / 30 / 60 / ∞. "
                + "Unlimited repeats until you press STOP or Android stops the service. "
                + "The floating ⚙ controls can also change these settings without leaving the game.",
                12, 0xFFCBD5E1, false));

        divider(root);
        root.addView(label("PERMISSIONS", 14, 0xFF94A3B8, true));
        permissionsStatus = label("", 13, 0xFFCBD5E1, false);
        root.addView(permissionsStatus);
        Button overlayPermission = button("1. ENABLE DISPLAY OVER OTHER APPS", SURFACE);
        root.addView(overlayPermission, marginParams(0, 8, 0, 0));
        overlayPermission.setOnClickListener(v -> {
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION);
            intent.setData(Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        });

        Button accessibilityPermission = button("2. ENABLE ACCESSIBILITY REPLAY", SURFACE);
        root.addView(accessibilityPermission, marginParams(0, 8, 0, 0));
        accessibilityPermission.setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));

        divider(root);
        recordingStatus = label("", 13, 0xFFCBD5E1, false);
        root.addView(recordingStatus);

        Button startCapture = button("ENABLE LIVE SCREEN CAPTURE (OPTIONAL)", CYAN);
        root.addView(startCapture, marginParams(0,8,0,0));
        startCapture.setOnClickListener(v -> {
            if (LiveCaptureService.active()) {
                Toast.makeText(this,"Live capture is already enabled",Toast.LENGTH_SHORT).show();
                return;
            }
            MediaProjectionManager manager=getSystemService(MediaProjectionManager.class);
            Intent request=Build.VERSION.SDK_INT>=34 ?
                    manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay()) :
                    manager.createScreenCaptureIntent();
            startActivityForResult(request,CAPTURE_REQUEST);
        });
        Button endCapture = button("STOP SCREEN SHARING", 0xFF7F1D1D);
        root.addView(endCapture,marginParams(0,8,0,0));
        endCapture.setOnClickListener(v ->
                stopService(new Intent(this,LiveCaptureService.class)));
        root.addView(label("Optional live mode uses Android screen-sharing permission. Frames stay in memory, never saved or uploaded. End sharing with the button or Android's screen-sharing notification.",12,0xFFCBD5E1,false));
        Button openOverlay = button("SHOW FLOATING PLAY CONTROL", CYAN);
        root.addView(openOverlay, marginParams(0, 8, 0, 0));
        openOverlay.setOnClickListener(v -> openFloatingControls());

        Button stop = button("STOP REPLAY", 0xFF7F1D1D);
        root.addView(stop, marginParams(0, 8, 0, 0));
        stop.setOnClickListener(v -> {
            if (ControlOverlayService.isActive()) {
                startService(new Intent(this, ControlOverlayService.class)
                        .setAction(ControlOverlayService.ACTION_STOP));
            }
        });

        root.addView(label(
                "Switch to the game and use the floating REC button once to capture "
                + "a tap/swipe. Then press floating PLAY. The captured gesture "
                + "is stored separately from your finished Quick Play app.",
                12, 0xFF94A3B8, false), marginParams(0, 15, 0, 0));
        updateLabels();
    }

    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request==CAPTURE_REQUEST && result==RESULT_OK && data!=null) {
            Intent service=new Intent(this,LiveCaptureService.class)
                    .putExtra(LiveCaptureService.GRANT,data);
            try {
                startForegroundService(service);
                Toast.makeText(this,"Screen sharing requested. Open the floating control.",Toast.LENGTH_LONG).show();
            } catch(RuntimeException e) {
                Toast.makeText(this,"Live capture could not start",Toast.LENGTH_LONG).show();
            }
        }
    }

    private void updateLabels() {
        int base = SwipeStore.baseDelay(this);
        int variation = SwipeStore.randomPercent(this);
        int range = base * variation / 100;
        delayLabel.setText("Base delay: " + base + " ms");
        randomLabel.setText("Random variation: ±" + variation + "%");
        rangeLabel.setText("Possible delay: " + Math.max(0, base - range) +
                "–" + (base + range) + " ms per action");
        repeatsLabel.setText("↻  " +
                SwipeStore.repeatLabel(SwipeStore.REPEAT_COUNTS[repeatsIndex])
                + " (tap to change)");
    }

    private void openFloatingControls() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Enable display-over-apps permission first",
                    Toast.LENGTH_LONG).show();
            return;
        }
        try {
            Intent intent = new Intent(this, ControlOverlayService.class)
                    .setAction(ControlOverlayService.ACTION_SHOW);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                startForegroundService(intent);
            else startService(intent);
            Toast.makeText(this, "Switch to Darts Club and use the floating panel",
                    Toast.LENGTH_LONG).show();
        } catch (RuntimeException e) {
            Toast.makeText(this, "Couldn't start overlay: " + e.getClass().getSimpleName(),
                    Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (permissionsStatus == null || recordingStatus == null) return;
        boolean overlay = Settings.canDrawOverlays(this);
        boolean accessibility = ReplayAccessibilityService.isAvailable();
        permissionsStatus.setText("Overlay: " + (overlay ? "ready" : "not granted")
                + "   •   Replay service: " + (accessibility ? "ready" : "not enabled"));
        SwipeStore.Recording recording = SwipeStore.load(this);
        recordingStatus.setText(recording == null
                ? "No recorded tap/swipe. Use floating REC in the game."
                : "Saved gesture: " + recording.durationMs + " ms, "
                  + recording.samples.size() + " samples.");
    }

    private Button button(String text, int color) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(13f);
        b.setTextColor(Color.WHITE);
        b.setAllCaps(false);
        coloredBackground(b, color);
        b.setMinHeight(dp(45));
        return b;
    }

    private TextView label(String value, int sizeSp, int color, boolean bold) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(sizeSp);
        text.setTextColor(color);
        if (bold) text.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return text;
    }

    private void coloredBackground(View view, int color) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(10));
        view.setBackground(bg);
    }

    private void divider(LinearLayout parent) {
        View line = new View(this);
        line.setBackgroundColor(0xFF334155);
        parent.addView(line, marginParams(1, 18, 12, 14));
    }

    private LinearLayout.LayoutParams marginParams(int heightDp,
            int top, int right, int bottom) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                heightDp == 0 ? LinearLayout.LayoutParams.WRAP_CONTENT : dp(heightDp));
        p.setMargins(0, dp(top), dp(right), dp(bottom));
        return p;
    }

    private int dp(float pixels) {
        return Math.round(pixels * getResources().getDisplayMetrics().density);
    }
}
