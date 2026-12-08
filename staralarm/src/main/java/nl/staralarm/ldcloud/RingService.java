package nl.staralarm.ldcloud;
import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.media.*;
import android.os.*;

public final class RingService extends Service {
    static volatile boolean ringing;
    private Ringtone tone;
    private Vibrator vibrator;
    private PowerManager.WakeLock wake;
    private final Handler h=new Handler(Looper.getMainLooper());
    @Override public IBinder onBind(Intent i){return null;}
    @Override public int onStartCommand(Intent i,int flags,int id){
        if(i!=null && AlarmState.STOP.equals(i.getAction())){stopSelf();return START_NOT_STICKY;}
        if(ringing)return START_NOT_STICKY;
        AlarmState.channels(this);
        PendingIntent stop=PendingIntent.getService(this,4,new Intent(this,RingService.class).setAction(AlarmState.STOP),
            PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Notification n=new Notification.Builder(this,AlarmState.RING)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentTitle("Check your shooting star!")
            .setContentText("7 minutes since leaving LDCloud").setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC).setOngoing(true).setContentIntent(AlarmState.open(this))
            .addAction(android.R.drawable.ic_menu_close_clear_cancel,"Dismiss alarm",stop).build();
        if(Build.VERSION.SDK_INT>=29) startForeground(AlarmState.RING_ID,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        else startForeground(AlarmState.RING_ID,n);
        ringing=true;
        wake=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"StarAlarm:ring");
        wake.acquire(120000L);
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
            if(vibrator!=null && vibrator.hasVibrator())vibrator.vibrate(VibrationEffect.createWaveform(new long[]{0,450,650},0),
                new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
        }catch(RuntimeException ignored){}
        h.postDelayed(this::stopSelf,120000);
        return START_NOT_STICKY;
    }
    @Override public void onDestroy(){
        ringing=false;h.removeCallbacksAndMessages(null);
        if(tone!=null)tone.stop();
        if(vibrator!=null)vibrator.cancel();
        if(wake!=null && wake.isHeld())wake.release();
        stopForeground(true);super.onDestroy();
    }
}
