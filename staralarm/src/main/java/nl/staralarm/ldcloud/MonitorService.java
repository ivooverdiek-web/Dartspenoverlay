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
    private long lastEventAt=-1L, lastTargetEntryAt=-1L, departureAt=-1L;
    private static final long HISTORY_MS=60000L;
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
                long now=System.currentTimeMillis();
                if(tracker.inside() && departureAt>=0)
                    apply(tracker.observe(false,Math.min(departureAt,now),false));
                apply(tracker.observe(false,now,true));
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
        // Restore the event watermark when Android restarts the monitor.
        // On a fresh enable, ignore LDCloud visits before the service began.
        lastTargetEntryAt=AlarmState.prefs(this).getLong("last_target_entry",System.currentTimeMillis()-1L);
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
            AlarmState.cancel(this);
            AlarmState.prefs(this).edit().remove("last_target_entry").apply();
            stopSelf();return START_NOT_STICKY;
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
        if(now<lastEventAt){lastEventAt=-1L;departureAt=-1L;}
        if(now<lastTargetEntryAt)lastTargetEntryAt=now-1L;
        try{
            UsageEvents events=usage.queryEvents(now-HISTORY_MS,now+1L);
            if(events==null)return;
            UsageTimeline history=new UsageTimeline(AlarmState.TARGET);
            UsageEvents.Event e=new UsageEvents.Event();
            while(events.hasNextEvent()){
                events.getNextEvent(e);
                int type=e.getEventType();
                if(type==UsageEvents.Event.MOVE_TO_FOREGROUND ||
                        type==UsageEvents.Event.MOVE_TO_BACKGROUND)
                    history.accept(e.getPackageName(),e.getClassName(),e.getTimeStamp(),
                            type==UsageEvents.Event.MOVE_TO_FOREGROUND);
            }
            // Detect a new entry even if the user has already left LDCloud
            // by the time this batch is read, and even if another app's
            // newer event was delivered by Android first.
            if(history.newEntry(lastTargetEntryAt)){
                lastTargetEntryAt=history.targetEntryAt;
                AlarmState.prefs(this).edit().putLong("last_target_entry",lastTargetEntryAt).apply();
                departureAt=history.departureAt;
                tracker.observe(true,lastTargetEntryAt,false);
                cancelForEntry();
            }
            if(history.foregroundAt>=lastEventAt && history.foreground!=null){
                lastEventAt=history.foregroundAt;
                foreground=history.foreground;
            }
            if(history.targetEntryAt==lastTargetEntryAt && history.departureAt>=0 &&
                    (departureAt<0 || history.departureAt<departureAt))
                departureAt=history.departureAt;
            if(AlarmState.TARGET.equals(foreground))departureAt=-1L;
        }catch(RuntimeException ignored){}
    }
    private void observeForeground(long now){
        boolean target=AlarmState.TARGET.equals(foreground);
        // Use the first departure event, not the later polling/debounce time.
        if(!target && tracker.inside() && departureAt>=0)
            apply(tracker.observe(false,Math.min(departureAt,now),false));
        apply(tracker.observe(target,now,false));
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
        if(!AlarmState.TARGET.equals(s.foreground)){
            s.observeForeground(System.currentTimeMillis());
            return false;
        }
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
            long exit=tracker.lastExitAt();
            status=AlarmState.schedule(this,exit>=0?exit:System.currentTimeMillis())?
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
            observeForeground(System.currentTimeMillis());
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
