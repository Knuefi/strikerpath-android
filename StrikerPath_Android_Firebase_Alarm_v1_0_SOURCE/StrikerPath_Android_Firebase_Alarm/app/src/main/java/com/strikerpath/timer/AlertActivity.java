package com.strikerpath.timer;

import android.app.Activity;
import android.os.Bundle;
import android.graphics.Color;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

public class AlertActivity extends Activity {
    @Override public void onCreate(Bundle b){super.onCreate(b);
        setShowWhenLocked(true);setTurnScreenOn(true);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON|WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED|WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);l.setGravity(Gravity.CENTER);l.setPadding(35,35,35,35);l.setBackgroundColor(Color.rgb(85,16,30));
        TextView t=new TextView(this);t.setText(getIntent().getStringExtra("title"));t.setTextSize(34);t.setTextColor(Color.WHITE);t.setGravity(Gravity.CENTER);l.addView(t);
        Button dismiss=new Button(this);dismiss.setText("ALARM BESTÄTIGEN");dismiss.setOnClickListener(v->finish());l.addView(dismiss);
        setContentView(l);
    }
}
