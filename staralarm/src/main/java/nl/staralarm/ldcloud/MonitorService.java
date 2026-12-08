package nl.staralarm.ldcloud;

import android.app.*;
import android.app.usage.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.os.*;
import android.provider.Settings;

public final class MonitorService extends Service {
    static volatile boolean running;
    static volatile String status="Monitoring disabled";
    private final Handler h=new Handler(Looper.getMainLooper());
    private final ExitTracker tracker=new ExitTracker();
    private UsageStatsManager usage;
    private long lastEventAt;
    private static MonitorService current;
    private String foreground="";
    private boolean screenOff,registered;
    private final BroadcastReceiver screen=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){
            if(Intent.ACTION_SCREEN_OFF.equals(i.getAction())){
                pollEvents();
                screenOff=true;
                // Retain the last foreground package for phones that resume
                // the same activity without publishing a new resume event.
                apply(tracker.observe(false,System.currentTimeMillis(),true));
            } else {
                tick();
            }
        }
    };
    static boolean allowed(Context c){
        AppOpsManager a=c.getSystemService(AppOpsManager.class);
        return a.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
            android.os.Process.myUid(),c.getPackageName())==AppOpsManager.MODE_ALLOWED;
    }
    @Override public IBinder onBind(Intent i){return null;}
    @Override public void onCreate(){
        super.onCreate();
        AlarmState.channels(this);
        usage=getSystemService(UsageStatsManager.class);
        current=this;
        screenOff=!getSystemService(PowerManager.class).isInteractive();
        IntentFilter f=new IntentFilter(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_USER_PRESENT);
        f.addAction(Intent.ACTION_SCREEN_ON);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(screen,f,Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(screen,f);
        registered=true;
    }
    @Override public int onStartCommand(Intent i,int flags,int id){
        if(i!=null && AlarmState.STOP.equals(i.getAction())){
            AlarmState.cancel(this);stopSelf();return START_NOT_STICKY;
        }
        if(!running){
            if(!allowed(this)||!AlarmState.exact(this)){stopSelf();return START_NOT_STICKY;}
            running=true;
            status=AlarmState.due(this)>0?"Alarm scheduled":"Waiting for LDCloud";
            if(Build.VERSION.SDK_INT>=34)
                startForeground(AlarmState.MONITOR_ID,notification(),ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(AlarmState.MONITOR_ID,notification());
            tick();
        }
        return START_STICKY;
    }
    private void pollEvents(){
        long now=System.currentTimeMillis();
        if(now<lastEventAt) lastEventAt=0L;
        try{
            // UsageEvents can arrive after their timestamp. Query an
            // overlapping window rather than skipping delayed events.
            UsageEvents events=usage.queryEvents(now-10000L,now+1L);
            if(events==null) return;
            UsageEvents.Event e=new UsageEvents.Event();
            while(events.hasNextEvent()){
                events.getNextEvent(e);
                if(e.getTimeStamp()<lastEventAt) continue;
                String pkg=e.getPackageName();
                if(e.getEventType()==UsageEvents.Event.MOVE_TO_FOREGROUND){
                    foreground=pkg==null?"":pkg;
                    lastEventAt=e.getTimeStamp();
                }else if(e.getEventType()==UsageEvents.Event.MOVE_TO_BACKGROUND && pkg!=null && pkg.equals(foreground)){
                    foreground="";
                    lastEventAt=e.getTimeStamp();
                }
            }
        }catch(RuntimeException ignored){}
    }
    private boolean unlocked(){
        return getSystemService(PowerManager.class).isInteractive() &&
            !getSystemService(KeyguardManager.class).isKeyguardLocked();
    }
    /** Recheck foreground before a queued alarm begins. All callbacks
     * run on the app's main thread, so cancellation is serialized. */
    static boolean cancelIfTargetVisible(){
        MonitorService s=current;
        if(s==null||!running||!allowed(s)||!s.unlocked())return false;
        s.screenOff=false;
        s.pollEvents();
        if(!AlarmState.TARGET.equals(s.foreground))return false;
        s.tracker.observe(true,System.currentTimeMillis(),false);
        s.cancelForEntry();
        return true;
    }
    private void cancelForEntry(){
        AlarmState.cancel(this);
        status="LDCloud open — alarm cancelled";
        update();
    }
    private void apply(int action){
        if(action==ExitTracker.ENTER){
            cancelForEntry();
        }else if(action==ExitTracker.EXIT){
            status=AlarmState.schedule(this,System.currentTimeMillis())?
                "Mining reminder in 7 minutes":"Exact alarm permission missing";
            update();
        }
    }
    private final Runnable loop=this::tick;
    private void tick(){
        h.removeCallbacks(loop);
        if(!running)return;
        if(!allowed(this)){
            status="Usage access revoked";stopSelf();return;
        }
        screenOff=!unlocked();
        if(!screenOff){
            pollEvents();
            boolean target=AlarmState.TARGET.equals(foreground);
            apply(tracker.observe(target,System.currentTimeMillis(),false));
            // Cancel even if the entry transition was already observed
            // or an alarm was delivered while LDCloud was resuming.
            if(target && (AlarmState.due(this)>0 || AlarmState.ringDue(this)>0 || RingService.ringing))
                cancelForEntry();
        }else{
            apply(tracker.observe(false,System.currentTimeMillis(),true));
        }
        h.postDelayed(loop,(AlarmState.due(this)>0 || RingService.ringing || AlarmState.ringDue(this)>0)?250L:500L);
    }
    private Notification notification(){
        PendingIntent stop=PendingIntent.getService(this,3,new Intent(this,MonitorService.class).setAction(AlarmState.STOP),
            PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b=new Notification.Builder(this,AlarmState.MONITOR)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentTitle("Star Alarm • LDCloud")
            .setContentText(status).setContentIntent(AlarmState.open(this)).setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel,"Disable",stop);
        long due=AlarmState.due(this);
        if(due>System.currentTimeMillis())b.setWhen(due).setUsesChronometer(true).setChronometerCountDown(true).setShowWhen(true);
        return b.build();
    }
    private void update(){getSystemService(NotificationManager.class).notify(AlarmState.MONITOR_ID,notification());}
    @Override public void onDestroy(){
        running=false;if(current==this)current=null;h.removeCallbacksAndMessages(null);
        if(registered)unregisterReceiver(screen);
        stopForeground(true);super.onDestroy();
    }
}
