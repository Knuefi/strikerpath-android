package com.strikerpath.timer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.media.RingtoneManager;
import android.os.Build;
import android.os.PowerManager;
import org.json.JSONArray;
import org.json.JSONObject;

public class AlarmReceiver extends BroadcastReceiver {
    public static final String CHANNEL="sp_alarm_v1";
    public static final String SCREEN_CHANNEL="sp_screen_preview_v1";
    static void ensureChannel(Context c){
        NotificationManager nm=(NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE);
        NotificationChannel ch=new NotificationChannel(CHANNEL,"StrikerPath Timer-Alarme",NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("Lokale Training-, Recovery- und Abschlussalarme");ch.enableVibration(true);
        ch.setVibrationPattern(new long[]{0,450,180,450,180,650});
        ch.enableLights(true);ch.setLightColor(Color.RED);
        ch.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_ALARM).build());
        nm.createNotificationChannel(ch);
        NotificationChannel preview=new NotificationChannel(SCREEN_CHANNEL,"StrikerPath T−1 Min Bildschirm",NotificationManager.IMPORTANCE_HIGH);
        preview.setDescription("Kurze Sperrbildschirmvorschau genau eine Minute vor Timerende");
        preview.setSound(null,null);preview.enableVibration(false);
        preview.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(preview);
    }
    @Override public void onReceive(Context context,Intent intent){
        LocalStore store=new LocalStore(context);JSONObject state=store.shown();if(state==null)return;
        String key=intent.getStringExtra("key"),phase=intent.getStringExtra("phase");if(key==null||phase==null)return;
        JSONArray row=TimerModel.slot(state,key);if(row==null||TimerModel.numeric(row,1)!=intent.getLongExtra("start",-1))return;
        long actual=phase.equals("warning")?TimerModel.numeric(row,2)*1000:
            phase.equals("finish")?TimerModel.numeric(row,3)*1000:
            phase.equals("screen")?TimerModel.numeric(row,3)*1000-60000L:TimerModel.numeric(row,8)*1000;
        if(actual<=0||Math.abs(actual-intent.getLongExtra("due",-1))>1000)return; // canceled/replaced alarm
        long serverNow=store.now();if(serverNow+3000<actual)return;
        PowerManager.WakeLock wake=null;
        try{PowerManager pm=(PowerManager)context.getSystemService(Context.POWER_SERVICE);wake=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"StrikerPath:alarm");wake.acquire(6000);}catch(Exception ignored){}
        try{
            if(phase.equals("finish"))store.setLatch(key,TimerModel.numeric(row,1),actual);
            ensureChannel(context);
            String task=TimerModel.base(key).toUpperCase()+" · A"+TimerModel.account(key);
            boolean isScreen=phase.equals("screen");
            String title=isScreen?"Noch 1 Minute: "+task:
                phase.equals("warning")?"Bald fertig: "+task:phase.equals("ready")?"Bereit: "+task:"Fertig: "+task;
            Intent view=new Intent(context,AlertActivity.class).putExtra("title",title).putExtra("key",key)
                .putExtra("short_preview",isScreen).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent full=PendingIntent.getActivity(context,AlarmScheduler.requestCode(key,phase)+2000000,view,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder builder=new Notification.Builder(context,isScreen?SCREEN_CHANNEL:CHANNEL)
                .setSmallIcon(com.strikerpath.timer.R.drawable.ic_timer).setContentTitle(title)
                .setContentText(isScreen?"In 60 Sekunden fertig · kurze Bildschirmvorschau":"StrikerPath · lokaler Android-Alarm")
                .setCategory(Notification.CATEGORY_ALARM).setPriority(Notification.PRIORITY_MAX)
                .setAutoCancel(true).setContentIntent(full).setFullScreenIntent(full,true)
                .setVisibility(Notification.VISIBILITY_PUBLIC);
            if(isScreen)builder.setTimeoutAfter(9000L);
            Notification notification=builder.build();
            NotificationManager nm=(NotificationManager)context.getSystemService(Context.NOTIFICATION_SERVICE);
            try{nm.notify(AlarmScheduler.requestCode(key,phase),notification);}catch(SecurityException ignored){}
            if(phase.equals("finish")){
                Intent refresh=new Intent(context,TimerService.class).setAction(TimerService.ACTION_REFRESH);
                try{context.startForegroundService(refresh);}catch(Exception ignored){}
            }
        }finally{if(wake!=null&&wake.isHeld())wake.release();}
    }
}
