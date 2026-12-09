package nl.staralarm.ldcloud;
import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.media.*;
import android.os.*;

public final class RingService extends Service {
    static volatile boolean ringing;
    private static RingService current;
    private long token;
    static void silenceNow(){
        RingService s=current;
        if(s!=null)s.stopAudio();
    }
    @Override public void onCreate(){super.onCreate();current=this;}
    private ThreePulseAlert pulses;
    private Ringtone tone;
    private Vibrator vibrator;
    private PowerManager.WakeLock wake;
    private final Handler h=new Handler(Looper.getMainLooper());
    @Override public IBinder onBind(Intent i){return null;}
    @Override public int onStartCommand(Intent i,int flags,int id){
        if(i!=null && AlarmState.STOP.equals(i.getAction())){
            AlarmState.releaseRing(this,token);
            stopAudio();stopSelf();return START_NOT_STICKY;
        }
        long requested=i==null?0L:i.getLongExtra("due",0L);
        if(requested<=0 || requested!=AlarmState.ringDue(this) || MonitorService.cancelIfTargetVisible()){
            stopSelf();return START_NOT_STICKY;
        }
        if(ringing)return START_NOT_STICKY;
        token=requested;
        boolean vibrationOnly=AlarmState.vibrationOnly(this);
        AlarmState.channels(this);
        PendingIntent stop=PendingIntent.getService(this,4,new Intent(this,RingService.class).setAction(AlarmState.STOP),
            PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Notification n=new Notification.Builder(this,AlarmState.RING)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentTitle("Check your shooting star!")
            .setContentText("7 minutes since leaving LDCloud").setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC).setOngoing(true).setContentIntent(AlarmState.open(this))
            .addAction(android.R.drawable.ic_menu_close_clear_cancel,"Dismiss alarm",stop).build();
        if(Build.VERSION.SDK_INT>=34 && vibrationOnly)
            startForeground(AlarmState.RING_ID,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE);
        else if(Build.VERSION.SDK_INT>=29) startForeground(AlarmState.RING_ID,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        else startForeground(AlarmState.RING_ID,n);
        ringing=true;
        wake=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"StarAlarm:ring");
        wake.acquire(vibrationOnly?10000L:120000L);
        if(vibrationOnly){
            pulses=new ThreePulseAlert(this);
            if(!pulses.start(this::stopSelf))stopSelf();
            else h.postDelayed(this::stopSelf,9000L);
            return START_NOT_STICKY;
        }
        try{
            android.net.Uri uri=RingtoneManager.getActualDefaultRingtoneUri(this,RingtoneManager.TYPE_ALARM);
            if(uri==null)uri=RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
            tone=RingtoneManager.getRingtone(this,uri);
            if(tone!=null){
                tone.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
                tone.setLooping(true);tone.play();
            }
        }catch(RuntimeException ignored){}
        try{
            vibrator=(Vibrator)getSystemService(VIBRATOR_SERVICE);
            if(vibrator!=null && vibrator.hasVibrator()){
                VibrationEffect effect=VibrationEffect.createWaveform(new long[]{0,450,650},0);
                vibrator.vibrate(effect,new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM).build());
            }
        }catch(RuntimeException ignored){}
        h.postDelayed(this::stopSelf,120000L);
        return START_NOT_STICKY;
    }
    private void stopAudio(){
        ringing=false;h.removeCallbacksAndMessages(null);
        if(pulses!=null){pulses.cancel();pulses=null;}
        if(tone!=null){tone.stop();tone=null;}
        if(vibrator!=null){vibrator.cancel();vibrator=null;}
        if(wake!=null && wake.isHeld())wake.release();
        wake=null;
    }
    @Override public void onDestroy(){
        stopAudio();
        AlarmState.releaseRing(this,token);
        if(current==this)current=null;
        stopForeground(true);super.onDestroy();
    }
}
