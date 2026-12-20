package com.strikerpath.timer;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.graphics.Color;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

public class AlertActivity extends Activity {
    @Override public void onCreate(Bundle b){super.onCreate(b);
        boolean preview=getIntent().getBooleanExtra("short_preview",false);
        setShowWhenLocked(true);setTurnScreenOn(true);
        // Never unlock the device; show only this temporary alarm screen over the keyguard.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON|WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED|WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);l.setGravity(Gravity.CENTER);
        l.setPadding(35,35,35,35);
        l.setBackgroundColor(preview?Color.rgb(37,76,68):Color.rgb(85,16,30));
        TextView t=new TextView(this);t.setText(getIntent().getStringExtra("title"));t.setTextSize(34);
        t.setTextColor(Color.WHITE);t.setGravity(Gravity.CENTER);l.addView(t);
        if(preview){
            TextView subtitle=new TextView(this);subtitle.setText("T−1:00 · tatsächliches Timerende");
            subtitle.setTextColor(Color.WHITE);subtitle.setGravity(Gravity.CENTER);subtitle.setTextSize(17);l.addView(subtitle);
        }
        Button dismiss=new Button(this);dismiss.setText(preview?"Schließen":"ALARM BESTÄTIGEN");
        dismiss.setOnClickListener(v->finish());l.addView(dismiss);
        setContentView(l);
        // Screen preview ends automatically. Android controls when its display sleeps again.
        if(preview)new Handler(Looper.getMainLooper()).postDelayed(()->{
            if(!isFinishing()&&!isDestroyed())finish();
        },7000L);
    }
}
