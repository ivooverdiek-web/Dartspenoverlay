package nl.dartspen.timeattack;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public final class MainActivity extends Activity {
    private TextView status;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll=new ScrollView(this);
        scroll.setBackgroundColor(0xFF0F172A);
        LinearLayout root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20),dp(32),dp(20),dp(32));
        scroll.addView(root);

        addText(root,"🎯 TIME ATTACK REMOTE",23,Color.WHITE);
        addText(root,"Standalone timed tap / swipe controller. It does NOT replace Quick Play or use its saved throws.",
                15,0xFFCBD5E1);

        status=addText(root,"",13,0xFF67E8F9);

        Button overlay=addButton(root,"1. Allow floating overlay",0xFF334155);
        overlay.setOnClickListener(v -> {
            Intent intent=new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:"+getPackageName()));
            startActivity(intent);
        });

        Button accessibility=addButton(root,"2. Enable Time Attack Accessibility",0xFF334155);
        accessibility.setOnClickListener(v -> {
            Intent intent=new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            startActivity(intent);
        });

        Button start=addButton(root,"3. OPEN FLOATING REMOTE",0xFF0F766E);
        start.setOnClickListener(v -> launchRemote());

        Button stop=addButton(root,"STOP / REMOVE REMOTE",0xFF7F1D1D);
        stop.setOnClickListener(v -> {
            stopService(new Intent(this,AttackOverlayService.class));
            Toast.makeText(this,"Remote stopped",Toast.LENGTH_SHORT).show();
        });

        addText(root,"HOW TO USE",16,0xFFFACC15);
        addText(root,"1. Enable both permissions.\n\n"
                +"2. Open the floating remote and switch to Darts Club.\n\n"
                +"3. Press RECORD, then tap one spot or draw one swipe on the game screen.\n\n"
                +"4. Set base delay and variation. Example: 650 ± 150 ms means 500–800 ms after each completed gesture.\n\n"
                +"5. Press TEST 1× to try one gesture or PLAY to repeat it. Press STOP to finish.\n\n"
                +"6. You can also stop it from the persistent Android notification.\n\n"
                +"The app does not recognise game screens or automatically search for matches. "
                +"It simply repeats the one gesture you chose. Disable the Quick Play capture overlay while recording here. "
                +"Android requires you to approve Accessibility access.",14,0xFFE2E8F0);
        setContentView(scroll);
    }

    private void launchRemote() {
        if(!Settings.canDrawOverlays(this)) {
            Toast.makeText(this,"Allow display over other apps first",Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:"+getPackageName())));
            return;
        }
        if(Build.VERSION.SDK_INT>=33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        !=PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},10);
            return;
        }
        try {
            startForegroundService(new Intent(this,AttackOverlayService.class));
            Toast.makeText(this,"Remote opened. Switch to Darts Club.",Toast.LENGTH_LONG).show();
        } catch(RuntimeException e) {
            Toast.makeText(this,"Could not start overlay: "+e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    @Override public void onRequestPermissionsResult(int code,String[] perm,int[] grants) {
        super.onRequestPermissionsResult(code,perm,grants);
        if(code==10) {
            // Notification permission is optional for the remote itself.
            // Do not repeatedly prompt if the user declines.
            try {
                startForegroundService(new Intent(this,AttackOverlayService.class));
            } catch(RuntimeException e) {
                Toast.makeText(this,"Could not start remote",Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if(status!=null)status.setText("Overlay permission: "+
                (Settings.canDrawOverlays(this)?"ready":"needed")+
                "   |   Accessibility: "+
                (AttackAccessibilityService.isReady()?"ready":"enable in Settings"));
    }

    private TextView addText(LinearLayout root,String value,int size,int color) {
        TextView t=new TextView(this);
        t.setText(value);
        t.setTextColor(color);
        t.setTextSize(size);
        t.setPadding(0,0,0,dp(16));
        root.addView(t);
        return t;
    }

    private Button addButton(LinearLayout root,String label,int color) {
        Button b=new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(color));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(50));
        lp.bottomMargin=dp(12);
        root.addView(b,lp);
        b.setGravity(Gravity.CENTER);
        return b;
    }

    private int dp(float v) { return Math.round(v*getResources().getDisplayMetrics().density); }
}
