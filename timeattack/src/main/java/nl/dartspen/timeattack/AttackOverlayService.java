package nl.dartspen.timeattack;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Random;

/**
 * Floating remote with explicit PLAY / STOP, a one-time gesture recorder and
 * human-configured randomized PAUSES BETWEEN gestures (not speed modification).
 * Never discovers game UI or starts a match without a user-recorded action.
 */
public final class AttackOverlayService extends Service {
    private static final String CHANNEL = "time_attack_remote_v1";
    private static final String ACTION_STOP = "nl.dartspen.timeattack.STOP";
    private static final int NOTICE_ID = 42;
    private static final int MAX_REPEATS = 100;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private WindowManager windows;
    private WindowManager.LayoutParams remoteParams,captureParams;
    private GestureCaptureView captureView;
    private LinearLayout remote;
    private TextView playButton,recordButton,testButton,delayText,variationText,status;
    private GestureStore store;
    private GestureStore.Gesture gesture;
    private boolean running, capturing, singleTest, inFlight;
    private int generation,repeatCount,baseDelayMs,variationMs;

    @Override public void onCreate() {
        super.onCreate();
        windows=(WindowManager)getSystemService(WINDOW_SERVICE);
        store=new GestureStore(this);
        gesture=store.load();
        baseDelayMs=Math.max(250,Math.min(5000,store.baseDelay()));
        variationMs=Math.max(0,Math.min(1000,store.variation()));
    }

    @Override public int onStartCommand(Intent intent,int flags,int startId) {
        if(intent!=null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        try {
            startForegroundNow();
            if(remote==null)showRemote();
        } catch(RuntimeException e) {
            Toast.makeText(this,"Remote could not start: "+e.getMessage(),
                    Toast.LENGTH_LONG).show();
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void startForegroundNow() {
        NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
        if(Build.VERSION.SDK_INT>=26) {
            NotificationChannel channel=new NotificationChannel(CHANNEL,
                    "Time Attack Remote",NotificationManager.IMPORTANCE_LOW);
            nm.createNotificationChannel(channel);
        }
        Intent stopIntent=new Intent(this,AttackOverlayService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent stop=PendingIntent.getService(this,1,stopIntent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Intent openIntent=new Intent(this,MainActivity.class);
        PendingIntent open=PendingIntent.getActivity(this,2,openIntent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification notification=new Notification.Builder(this,CHANNEL)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("Time Attack Remote")
                .setContentText("Timed gesture remote active · STOP available")
                .setOngoing(true)
                .setContentIntent(open)
                .addAction(android.R.drawable.ic_delete,"STOP REMOTE",stop)
                .build();
        if(Build.VERSION.SDK_INT>=34)
            startForeground(NOTICE_ID,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(NOTICE_ID,notification);
    }

    private void showRemote() {
        remote=new LinearLayout(this);
        remote.setOrientation(LinearLayout.VERTICAL);
        remote.setPadding(dp(7),dp(7),dp(7),dp(7));
        GradientDrawable background=new GradientDrawable();
        background.setColor(0xF5111E2E);
        background.setCornerRadius(dp(12));
        background.setStroke(dp(1),0xFF64748B);
        remote.setBackground(background);

        LinearLayout header=row();
        remote.addView(header);
        TextView drag=button("↕",0xFF334155);
        header.addView(drag,new LinearLayout.LayoutParams(dp(36),dp(34)));
        drag.setTextSize(20);
        drag.setOnTouchListener(new View.OnTouchListener() {
            float x,y;
            @Override public boolean onTouch(View v,MotionEvent event) {
                if(event.getActionMasked()==MotionEvent.ACTION_DOWN) {
                    x=event.getRawX(); y=event.getRawY();
                    return true;
                }
                if(event.getActionMasked()==MotionEvent.ACTION_MOVE) {
                    int dx=Math.round(event.getRawX()-x);
                    int dy=Math.round(event.getRawY()-y);
                    x=event.getRawX(); y=event.getRawY();
                    moveRemote(dx,dy);
                    return true;
                }
                return true;
            }
        });
        TextView title=button("🎯 TIME ATTACK",0xFF17263A);
        header.addView(title,new LinearLayout.LayoutParams(0,dp(34),1f));
        title.setTextSize(13);
        TextView close=button("×",0xFF7F1D1D);
        close.setTextSize(19);
        header.addView(close,new LinearLayout.LayoutParams(dp(34),dp(34)));
        close.setOnClickListener(v -> stopSelf());

        status=new TextView(this);
        status.setTextColor(0xFFE2E8F0);
        status.setTextSize(11);
        status.setPadding(dp(3),dp(7),dp(3),dp(6));
        status.setMaxLines(3);
        remote.addView(status);

        LinearLayout recordRow=row();
        remote.addView(recordRow);
        recordButton=button("● RECORD",0xFF334155);
        recordRow.addView(recordButton,new LinearLayout.LayoutParams(0,dp(39),1f));
        recordButton.setOnClickListener(v -> beginCapture());
        testButton=button("▶ TEST 1×",0xFF075985);
        LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(0,dp(39),1f);
        tp.leftMargin=dp(4);
        recordRow.addView(testButton,tp);
        testButton.setOnClickListener(v -> beginPlayback(true));

        playButton=button("▶ PLAY",0xFF15803D);
        LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(-1,dp(44));
        pp.topMargin=dp(5);
        remote.addView(playButton,pp);
        playButton.setTextSize(17);
        playButton.setOnClickListener(v -> {
            if(running)stopPlayback();
            else beginPlayback(false);
        });

        delayText=smallLabel();
        remote.addView(delayText);
        SeekBar delaySlider=new SeekBar(this);
        delaySlider.setMax(95);  // 250...5000 ms, each step 50ms
        delaySlider.setProgress((baseDelayMs-250)/50);
        delaySlider.setContentDescription("Delay after each gesture, 250 to 5000 milliseconds");
        remote.addView(delaySlider,new LinearLayout.LayoutParams(-1,dp(32)));
        delaySlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s,int progress,boolean user) {
                if(user) {
                    baseDelayMs=250+progress*50;
                    store.setBaseDelay(baseDelayMs);
                    refreshLabels();
                }
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });

        variationText=smallLabel();
        remote.addView(variationText);
        SeekBar randomSlider=new SeekBar(this);
        randomSlider.setMax(40);  // 0...1000 ms, each step 25ms
        randomSlider.setProgress(variationMs/25);
        randomSlider.setContentDescription("Random delay variation from zero to one thousand milliseconds");
        remote.addView(randomSlider,new LinearLayout.LayoutParams(-1,dp(32)));
        randomSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s,int progress,boolean user) {
                if(user) {
                    variationMs=progress*25;
                    store.setVariation(variationMs);
                    refreshLabels();
                }
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        TextView info=smallLabel();
        info.setText("Delay starts after each gesture · max 100 repeats");
        info.setTextColor(0xFF94A3B8);
        info.setTextSize(10);
        remote.addView(info);

        remoteParams=new WindowManager.LayoutParams(dp(254),-2,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        remoteParams.gravity=Gravity.TOP|Gravity.START;
        remoteParams.x=dp(10);
        remoteParams.y=dp(110);
        windows.addView(remote,remoteParams);
        refreshLabels();
        refreshControls();
    }

    private LinearLayout row() {
        LinearLayout r=new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    private TextView smallLabel() {
        TextView t=new TextView(this);
        t.setTextColor(0xFFE2E8F0);
        t.setTextSize(12);
        t.setPadding(dp(5),dp(6),dp(5),0);
        return t;
    }

    private TextView button(String title,int color) {
        TextView button=new TextView(this);
        button.setText(title);
        button.setTextColor(Color.WHITE);
        button.setTextSize(12);
        button.setGravity(Gravity.CENTER);
        GradientDrawable shape=new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(7));
        button.setBackground(shape);
        return button;
    }

    private void setButtonColor(TextView button,int color) {
        if(button!=null && button.getBackground() instanceof GradientDrawable)
            ((GradientDrawable)button.getBackground()).setColor(color);
    }

    private void refreshLabels() {
        if(delayText==null)return;
        delayText.setText("Base delay: "+baseDelayMs+" ms");
        variationText.setText("Random: ±"+variationMs+" ms   ("
                +Math.max(100,baseDelayMs-variationMs)+"–"
                +Math.max(100,baseDelayMs+variationMs)+" ms)");
    }

    private void refreshControls() {
        if(playButton==null)return;
        playButton.setText(running?"■ STOP":"▶ PLAY");
        setButtonColor(playButton,running?0xFFB91C1C:0xFF15803D);
        recordButton.setAlpha(running||capturing?0.45f:1f);
        testButton.setAlpha(running||capturing||gesture==null?0.45f:1f);
        if(running)
            status.setText((singleTest?"Testing":"Playing")
                    +" · "+repeatCount+" gesture(s) sent. STOP from notification anytime.");
        else if(capturing)status.setText("Capture is open. Tap or swipe on the game screen.");
        else if(gesture==null)status.setText("No gesture recorded. Tap RECORD first.");
        else status.setText("Ready: "+(gesture.isTap()?"TAP":"SWIPE")
                +" ("+gesture.durationMs+" ms). TEST or PLAY when ready.");
    }

    private void moveRemote(int dx,int dy) {
        if(remote==null||remoteParams==null)return;
        DisplayMetrics dm=new DisplayMetrics();
        windows.getDefaultDisplay().getRealMetrics(dm);
        remoteParams.x=Math.max(0,Math.min(dm.widthPixels-dp(60),remoteParams.x+dx));
        remoteParams.y=Math.max(0,Math.min(dm.heightPixels-dp(60),remoteParams.y+dy));
        try {windows.updateViewLayout(remote,remoteParams);}catch(RuntimeException ignored){ }
    }

    private void setRemoteTouchable(boolean enabled) {
        if(remote==null||remoteParams==null)return;
        remoteParams.flags=WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN |
                (enabled?0:WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
        remoteParams.alpha=enabled?1f:0f;
        try {windows.updateViewLayout(remote,remoteParams);}catch(RuntimeException ignored){ }
    }

    private void beginCapture() {
        if(capturing)return;
        if(running)stopPlayback();
        capturing=true;
        refreshControls();
        setRemoteTouchable(false);
        captureView=new GestureCaptureView(this,new GestureCaptureView.Listener() {
            @Override public void onCaptured(GestureStore.Gesture recorded) {
                endCapture();
                if(store.save(recorded)) {
                    gesture=store.load();
                    toast((recorded.isTap()?"Tap":"Swipe")
                            +" saved for Time Attack");
                } else toast("Could not save this gesture. Please record again.");
                refreshControls();
            }
            @Override public void onCancelled() {
                endCapture();
                toast("Recording cancelled");
            }
        });
        captureParams=new WindowManager.LayoutParams(-1,-1,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        captureParams.gravity=Gravity.TOP|Gravity.START;
        try {
            windows.addView(captureView,captureParams);
            handler.postDelayed(() -> {
                if(capturing) {
                    endCapture();
                    toast("Capture timed out. Please try again.");
                }
            },35000L);
        } catch(RuntimeException e) {
            endCapture();
            toast("Could not open touch capture. Check overlay permission.");
        }
    }

    private void endCapture() {
        if(captureView!=null) {
            try{windows.removeViewImmediate(captureView);}catch(RuntimeException ignored){ }
            captureView=null;
        }
        captureParams=null;
        capturing=false;
        setRemoteTouchable(true);
        refreshControls();
    }

    private boolean sameScreen(GestureStore.Gesture g) {
        DisplayMetrics dm=new DisplayMetrics();
        windows.getDefaultDisplay().getRealMetrics(dm);
        boolean portrait=dm.heightPixels>=dm.widthPixels;
        boolean recordedPortrait=g.height>=g.width;
        return portrait==recordedPortrait &&
                Math.abs(dm.widthPixels-g.width)<=dp(130) &&
                Math.abs(dm.heightPixels-g.height)<=dp(180);
    }

    private void beginPlayback(boolean once) {
        if(capturing||running)return;
        if(gesture==null){toast("Record a tap or swipe first");return;}
        if(!AttackAccessibilityService.isReady()) {
            toast("Enable Time Attack Accessibility in Android settings");
            Intent intent=new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
            return;
        }
        if(!sameScreen(gesture)) {
            toast("Screen size or rotation changed. Please record again here.");
            return;
        }
        singleTest=once;
        running=true;
        inFlight=false;
        repeatCount=0;
        int id=++generation;
        refreshControls();
        handler.postDelayed(() -> sendOne(id),180L);
    }

    private void sendOne(int id) {
        if(!running||generation!=id||inFlight)return;
        if(!sameScreen(gesture)) {
            stopPlayback();
            toast("Screen changed. Recording a new gesture is safer.");
            return;
        }
        inFlight=true;
        setRemoteTouchable(false);
        // Android needs a moment to apply NOT_TOUCHABLE before injection.
        handler.postDelayed(() -> {
            if(!running||generation!=id)return;
            boolean ok=AttackAccessibilityService.replay(
                    gesture,success -> afterGesture(id,success));
            if(!ok)afterGesture(id,false);
        },140L);
        // A timeout belongs only to THIS dispatch. Older timeouts must not
        // accidentally stop a later gesture within the same autoplay batch.
        final int sentBeforeThisGesture=repeatCount;
        handler.postDelayed(() -> {
            if(running && generation==id && inFlight &&
                    repeatCount==sentBeforeThisGesture) {
                stopPlayback();
                toast("Gesture callback timed out. Recheck Accessibility.");
            }
        },gesture.durationMs+5000L);
    }

    private void afterGesture(int id,boolean success) {
        if(!running||generation!=id||!inFlight)return;
        inFlight=false;
        if(!success) {
            stopPlayback();
            toast("Gesture was rejected/cancelled by Android.");
            return;
        }
        repeatCount++;
        if(singleTest||repeatCount>=MAX_REPEATS) {
            stopPlayback();
            toast(singleTest?"Test gesture sent":
                    "100 repeats reached. Tap PLAY to start another batch.");
            return;
        }
        setRemoteTouchable(true);
        long pause=Math.max(100L,baseDelayMs +
                (variationMs==0?0:random.nextInt(variationMs*2+1)-variationMs));
        refreshControls();
        status.setText("Sent "+repeatCount+" · next after "+pause+" ms"
                +" · press STOP to end");
        handler.postDelayed(() -> sendOne(id),pause);
    }

    private void stopPlayback() {
        running=false;
        inFlight=false;
        generation++;
        handler.removeCallbacksAndMessages(null);
        if(!capturing)setRemoteTouchable(true);
        refreshControls();
    }

    private void toast(String message) {
        Toast.makeText(this,message,Toast.LENGTH_SHORT).show();
    }

    private int dp(float v) { return Math.round(v*getResources().getDisplayMetrics().density); }

    @Override public void onDestroy() {
        stopPlayback();
        if(captureView!=null)endCapture();
        if(remote!=null) {
            try{windows.removeViewImmediate(remote);}catch(RuntimeException ignored){ }
            remote=null;
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
