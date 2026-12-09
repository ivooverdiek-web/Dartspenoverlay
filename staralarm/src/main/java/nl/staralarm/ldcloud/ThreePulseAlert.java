package nl.staralarm.ldcloud;

import android.content.Context;
import android.media.AudioAttributes;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;

/** Three separate one-shot requests rather than a device-dependent waveform. */
final class ThreePulseAlert {
    private static final long PULSE_MS=300L, GAP_MS=450L;
    private final Handler h=new Handler(Looper.getMainLooper());
    private final Vibrator vibrator;
    private final AudioAttributes attributes=new AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM).build();
    private int count;
    private boolean active;
    private Runnable done;
    ThreePulseAlert(Context c){
        if(Build.VERSION.SDK_INT>=31){
            VibratorManager manager=c.getSystemService(VibratorManager.class);
            vibrator=manager==null?null:manager.getDefaultVibrator();
        }else vibrator=c.getSystemService(Vibrator.class);
    }
    boolean start(Runnable onDone){
        if(active || vibrator==null || !vibrator.hasVibrator())return false;
        done=onDone;count=0;active=true;next();return true;
    }
    private void next(){
        if(!active)return;
        if(count==3){
            active=false;
            Runnable callback=done;done=null;
            if(callback!=null)callback.run();
            return;
        }
        count++;
        try{
            vibrator.vibrate(VibrationEffect.createOneShot(PULSE_MS,
                VibrationEffect.DEFAULT_AMPLITUDE),attributes);
        }catch(RuntimeException ignored){}
        h.postDelayed(this::next,PULSE_MS+(count==3?150L:GAP_MS));
    }
    void cancel(){
        boolean wasActive=active;
        active=false;done=null;h.removeCallbacksAndMessages(null);
        if(wasActive && vibrator!=null){
            try{vibrator.cancel();}catch(RuntimeException ignored){}
        }
    }
}
