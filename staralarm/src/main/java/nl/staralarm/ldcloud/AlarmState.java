package nl.staralarm.ldcloud;

import android.app.*;
import android.content.*;
import android.os.Build;

final class AlarmState {
    static final String TARGET="com.ld.cph.gl";
    static final long DELAY=7*60*1000L;
    static final String MONITOR="star_monitor", RING="star_ring_silent_v2";
    static final int MONITOR_ID=41,RING_ID=42;
    static final String STOP="nl.staralarm.STOP", FIRE="nl.staralarm.FIRE";
    static android.content.SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("alarm",Context.MODE_PRIVATE);
    }
    static boolean exact(Context c) {
        return Build.VERSION.SDK_INT<31 || c.getSystemService(AlarmManager.class).canScheduleExactAlarms();
    }
    static boolean vibrationOnly(Context c) {
        return prefs(c).getBoolean("vibration_only",true);
    }
    static long due(Context c) { return prefs(c).getLong("due",0L); }
    static long ringDue(Context c) { return prefs(c).getLong("ring_due",0L); }
    static boolean claimRing(Context c,long due) {
        if(due<=0 || due!=due(c))return false;
        prefs(c).edit().remove("due").putLong("ring_due",due).commit();
        return true;
    }
    static void releaseRing(Context c,long due) {
        if(due>0 && ringDue(c)==due)prefs(c).edit().remove("ring_due").commit();
    }
    static PendingIntent open(Context c) {
        return PendingIntent.getActivity(c,1,new Intent(c,MainActivity.class),
            PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    }
    static PendingIntent fire(Context c,long due) {
        return PendingIntent.getBroadcast(c,2,new Intent(c,AlarmReceiver.class)
            .setAction(FIRE).putExtra("due",due),
            PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    }
    static void channels(Context c) {
        NotificationManager n=c.getSystemService(NotificationManager.class);
        n.createNotificationChannel(new NotificationChannel(MONITOR,"LDCloud monitoring",NotificationManager.IMPORTANCE_LOW));
        NotificationChannel a=new NotificationChannel(RING,"Star alarm ringing",NotificationManager.IMPORTANCE_HIGH);
        a.setSound(null,null);
        a.enableVibration(false);
        n.createNotificationChannel(a);
    }
    static boolean schedule(Context c,long exitAt) {
        cancel(c);
        if(!exact(c)) return false;
        long at=Math.max(System.currentTimeMillis()+1000,exitAt+DELAY);
        prefs(c).edit().putLong("due",at).commit();
        try {
            c.getSystemService(AlarmManager.class).setAlarmClock(
                new AlarmManager.AlarmClockInfo(at,open(c)),fire(c,at));
            return true;
        } catch(SecurityException e) {
            prefs(c).edit().remove("due").commit();
            return false;
        }
    }
    static void cancel(Context c) {
        PendingIntent p=PendingIntent.getBroadcast(c,2,new Intent(c,AlarmReceiver.class).setAction(FIRE),
            PendingIntent.FLAG_NO_CREATE|PendingIntent.FLAG_IMMUTABLE);
        if(p!=null) {
            c.getSystemService(AlarmManager.class).cancel(p);
            p.cancel();
        }
        prefs(c).edit().remove("due").remove("ring_due").commit();
        RingService.silenceNow();
        c.stopService(new Intent(c,RingService.class));
        c.getSystemService(NotificationManager.class).cancel(RING_ID);
    }
}
