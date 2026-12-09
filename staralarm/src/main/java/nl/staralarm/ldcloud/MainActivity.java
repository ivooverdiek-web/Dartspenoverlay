package nl.staralarm.ldcloud;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;

public final class MainActivity extends Activity {
    private TextView state,permissions;
    private ThreePulseAlert preview;
    private final Handler h=new Handler(Looper.getMainLooper());
    private final Runnable refresh=new Runnable(){public void run(){update();h.postDelayed(this,500);}};
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        AlarmState.channels(this);
        getWindow().setStatusBarColor(0xff101827);getWindow().setNavigationBarColor(0xff101827);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);
        LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setPadding(dp(22),dp(40),dp(22),dp(24));l.setBackgroundColor(0xff101827);scroll.addView(l);setContentView(scroll);
        add(l,"STAR ALARM",30,0xfff8fafc);
        add(l,"7:00 • LDCloud mining reminder",19,0xfffbbf24);
        add(l,"Open LDCloud, start mining, then leave the app. A new seven-minute alarm starts automatically. Returning stops the countdown, sound and vibration. Leaving again starts a fresh seven minutes.",15,0xffcbd5e1);
        state=add(l,"",23,0xff5eead4);
        permissions=add(l,"",14,0xffcbd5e1);
        button(l,"1. ALLOW USAGE ACCESS",()->startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
        button(l,"2. ALLOW EXACT ALARMS",()->{
            if(Build.VERSION.SDK_INT>=31 && !AlarmState.exact(this))
                startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,Uri.parse("package:"+getPackageName())));
            else toast("Exact alarms ready");
        });
        button(l,"3. ALLOW NOTIFICATIONS",()->{
            if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},7);
            else startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()));
        });
        Switch quiet=new Switch(this);
        quiet.setText("Vibration only • 3 short pulses");
        quiet.setTextSize(16f);
        quiet.setTextColor(0xfff8fafc);
        quiet.setPadding(0,dp(12),0,dp(12));
        quiet.setChecked(AlarmState.vibrationOnly(this));
        quiet.setOnCheckedChangeListener((v,checked)->{
            AlarmState.prefs(this).edit().putBoolean("vibration_only",checked).apply();
            toast(checked?"Three short vibrations, no sound":"Repeating sound and vibration");
        });
        l.addView(quiet,new LinearLayout.LayoutParams(-1,-2));
        button(l,"TEST 3 VIBRATIONS",()->{
            if(RingService.ringing){toast("An alarm is already active");return;}
            if(preview!=null)preview.cancel();
            preview=new ThreePulseAlert(this);
            if(!preview.start(()->toast("Vibration test complete")))
                toast("No vibrator available");
        });
        button(l,"ENABLE AUTO ALARM",()->{
            if(!MonitorService.allowed(this)||!AlarmState.exact(this)||!notifications()){toast("Enable all three permissions first");return;}
            startForegroundService(new Intent(this,MonitorService.class));toast("Monitoring enabled. Open LDCloud next.");update();
        });
        button(l,"OPEN LDCLOUD",()->{
            Intent i=getPackageManager().getLaunchIntentForPackage(AlarmState.TARGET);
            if(i==null)toast("LDCloud not installed (Google Play version expected)");
            else startActivity(i);
        });
        button(l,"DISMISS / CANCEL ALARM",()->{AlarmState.cancel(this);update();});
        button(l,"DISABLE MONITORING",()->{
            AlarmState.cancel(this);stopService(new Intent(this,MonitorService.class));update();
        });
        add(l,"Uses local app-usage events only. No screenshots, game input, accounts or network access. Re-enable monitoring after reboot or force-stop. Vibration-only mode uses three short pulses and then stops. Turn it off for the original alarm sound and repeating vibration (up to two minutes).",12,0xff94a3b8);
    }
    private boolean notifications(){
        return getSystemService(NotificationManager.class).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT<33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED);
    }
    private void update(){
        if(state==null)return;
        long remain=AlarmState.due(this)-System.currentTimeMillis();
        String timer=remain>0?String.format(java.util.Locale.US,"%02d:%02d",(remain+999)/60000,((remain+999)/1000)%60):"";
        state.setText(RingService.ringing?"ALARM ACTIVE":remain>0?"Next alarm: "+timer:MonitorService.running?"Monitoring active":"Monitoring off");
        permissions.setText("Usage access: "+(MonitorService.allowed(this)?"ready":"needed")+" • Exact alarms: "+(AlarmState.exact(this)?"ready":"needed")+" • Notifications: "+(notifications()?"ready":"needed"));
    }
    @Override protected void onResume(){super.onResume();h.removeCallbacks(refresh);refresh.run();}
    @Override protected void onPause(){
        h.removeCallbacks(refresh);
        if(preview!=null){preview.cancel();preview=null;}
        super.onPause();
    }
    private int dp(int d){return Math.round(d*getResources().getDisplayMetrics().density);}
    private TextView add(LinearLayout l,String s,int sp,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(sp);t.setTextColor(color);t.setPadding(0,dp(9),0,dp(9));l.addView(t);return t;}
    private void button(LinearLayout l,String name,Runnable action){Button b=new Button(this);b.setText(name);b.setAllCaps(false);b.setOnClickListener(v->action.run());l.addView(b,new LinearLayout.LayoutParams(-1,-2));}
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
}
