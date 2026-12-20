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
    private final Handler monitor=new Handler(Looper.getMainLooper());
    private final Runnable staleCheck=new Runnable(){@Override public void run(){
        if(isFinishing()||isDestroyed())return;
        String key=getIntent().getStringExtra("key");
        if(key==null){finish();return;}
        long start=getIntent().getLongExtra("start",-1);
        LocalStore store=new LocalStore(AlertActivity.this);
        org.json.JSONArray row=TimerModel.slot(store.shown(),key);
        if(row==null||TimerModel.numeric(row,1)!=start){finish();return;}
        // A newly started timer of ANY type makes older full-screen warnings obsolete.
        for(String timerKey:TimerModel.SLOTS){
            org.json.JSONArray other=TimerModel.slot(store.shown(),timerKey);
            if(TimerModel.numeric(other,1)>start){finish();return;}
        }
        monitor.postDelayed(this,1500L);
    }};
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
        // Close old full-screen popups when a newer timer replaces their session.
        monitor.postDelayed(staleCheck,1500L);
        String phase=getIntent().getStringExtra("phase");
        if("warning".equals(phase)||"ready".equals(phase))
            monitor.postDelayed(()->{if(!isFinishing()&&!isDestroyed())finish();},12000L);
        if(preview)monitor.postDelayed(()->{
            if(!isFinishing()&&!isDestroyed())finish();
        },7000L);
    }
    @Override public void onDestroy(){monitor.removeCallbacksAndMessages(null);super.onDestroy();}
}
