package nl.staralarm.ldcloud;
import android.content.*;
public final class AlarmReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c,Intent i){
        if(!AlarmState.FIRE.equals(i.getAction()))return;
        long due=i.getLongExtra("due",-1);
        if(due<=0 || due!=AlarmState.due(c))return;
        AlarmState.prefs(c).edit().remove("due").commit();
        MonitorService.status="Mining alarm due";
        try{c.startForegroundService(new Intent(c,RingService.class));}
        catch(RuntimeException e){
            AlarmState.channels(c);
            c.getSystemService(android.app.NotificationManager.class).notify(AlarmState.RING_ID,
                new android.app.Notification.Builder(c,AlarmState.RING)
                    .setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentTitle("Check your shooting star")
                    .setContentText("Seven minutes have passed").setContentIntent(AlarmState.open(c)).setAutoCancel(true).build());
        }
    }
}
