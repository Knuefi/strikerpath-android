package com.strikerpath.timer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.os.Build;
import android.os.PowerManager;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.service.notification.StatusBarNotification;
import org.json.JSONArray;
import org.json.JSONObject;

/** Alarm notifications are brief; the single live countdown stays persistent. */
public class AlarmReceiver extends BroadcastReceiver {
    // Android mirrors NOTIFICATION alerts to Garmin; direct phone vibration alone
    // is not a watch alert. Distinct channel IDs preserve separate sound/vibration
    // combinations because Android channels are immutable after first creation.
    public static final String CHANNEL_TONE_VIBRATE="sp_alarm_tone_vibrate_v3";
    public static final String CHANNEL_TONE_ONLY="sp_alarm_tone_only_v3";
    public static final String CHANNEL_VIBRATE_ONLY="sp_alarm_vibrate_only_v3";
    public static final String CHANNEL_QUIET="sp_alarm_quiet_v3";
    public static final String SCREEN_CHANNEL="sp_screen_preview_v1";
    private static final String LEGACY_CHANNEL="sp_alarm_v1";
    private static final long[] PULSE={0,450,180,450,180,650};
    private static final String DELIVERED_PREFS="sp_alert_delivered_v16";
    static boolean alreadyDelivered(Context c,String key,String phase,long start,long due){
        String fingerprint=start+":"+due;
        return fingerprint.equals(c.getSharedPreferences(DELIVERED_PREFS,Context.MODE_PRIVATE)
            .getString(key+"/"+phase,""));
    }
    private static void markDelivered(Context c,String key,String phase,long start,long due){
        c.getSharedPreferences(DELIVERED_PREFS,Context.MODE_PRIVATE).edit()
            .putString(key+"/"+phase,start+":"+due).commit();
    }

    private static void createAlarmChannel(NotificationManager nm,String id,String name,boolean sound,boolean vibrate){
        NotificationChannel channel=new NotificationChannel(id,name,NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription("Timerwarnungen. Alarmton und Benachrichtigungsvibration unabhängig einstellbar.");
        if(sound)channel.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
            new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
        else channel.setSound(null,null);
        channel.enableVibration(vibrate);
        if(vibrate)channel.setVibrationPattern(PULSE);
        channel.enableLights(true);channel.setLightColor(Color.RED);
        channel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(channel);
    }

    static void ensureChannel(Context c){
        NotificationManager nm=(NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE);
        if(nm==null)return;
        createAlarmChannel(nm,CHANNEL_TONE_VIBRATE,"SP Timer · Ton und Vibration",true,true);
        createAlarmChannel(nm,CHANNEL_TONE_ONLY,"SP Timer · Nur Ton",true,false);
        createAlarmChannel(nm,CHANNEL_VIBRATE_ONLY,"SP Timer · Vibration ohne Ton",false,true);
        createAlarmChannel(nm,CHANNEL_QUIET,"SP Timer · Stumm",false,false);
        NotificationChannel preview=new NotificationChannel(SCREEN_CHANNEL,"StrikerPath T−1 Min Bildschirm",NotificationManager.IMPORTANCE_HIGH);
        preview.setDescription("Kurze Sperrbildschirmvorschau genau eine Minute vor Timerende");
        preview.setSound(null,null);preview.enableVibration(false);
        preview.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(preview);
        // Retire outdated channels; only these v3 channels are used for new alarms.
        nm.deleteNotificationChannel(LEGACY_CHANNEL);
        nm.deleteNotificationChannel("sp_alarm_tone_v2");
        nm.deleteNotificationChannel("sp_alarm_silent_v2");
    }

    /**
     * Remove all notifications currently posted by SP Timer except the live
     * foreground countdown. Cancel the historic alarm IDs as a fallback too:
     * Android may still be showing an alert posted by an older app version.
     * This only affects OUR package; notifications posted by ntfy are separate.
     */
    public static void clearOldAlerts(Context context){
        NotificationManager nm=(NotificationManager)context.getSystemService(Context.NOTIFICATION_SERVICE);
        if(nm==null)return;
        // Unlike a fixed list of request codes, this also catches old tagged IDs
        // and any future transient channel our application may introduce.
        try{
            for(StatusBarNotification active:nm.getActiveNotifications()){
                if(active.getId()==TimerService.NOTICE)continue; // keep the single countdown
                nm.cancel(active.getTag(),active.getId());
            }
        }catch(RuntimeException ignored){/* fall back to known IDs below */}
        for(String key:TimerModel.SLOTS)
            for(String phase:new String[]{"warning","finish","ready","screen"})
                nm.cancel(AlarmScheduler.requestCode(key,phase));
    }

    /** Hide any already visible T-1 preview when screen waking is switched off. */
    public static void clearScreenPreviews(Context context){
        NotificationManager nm=(NotificationManager)context.getSystemService(Context.NOTIFICATION_SERVICE);
        if(nm==null)return;
        for(String key:TimerModel.SLOTS)
            nm.cancel(AlarmScheduler.requestCode(key,"screen"));
    }

    /** A new session for any account clears old hints, even if its timer type differs. */
    static boolean hasNewStart(JSONObject before,JSONObject after){
        if(after==null)return false;
        for(String key:TimerModel.SLOTS){
            JSONArray previous=before==null?null:TimerModel.slot(before,key);
            JSONArray current=TimerModel.slot(after,key);
            long oldStart=TimerModel.numeric(previous,1),newStart=TimerModel.numeric(current,1);
            if(newStart>0&&newStart>oldStart)return true;
        }
        return false;
    }

    /**
     * When a new session starts for an account, old warning/finish/screen
     * broadcasts for that same account are obsolete even if they belong to a
     * different timer slot. A separate cooldown-readiness event may still be
     * relevant, so it is intentionally not suppressed here.
     */
    static boolean supersededForAlerts(JSONObject state,String key,long start){
        // Recoveries and boosters can coexist with newer sessions. Their own
        // still-running recovery warning must NEVER be suppressed just because
        // a different timer (including a booster) was started later.
        if(state==null||start<=0||!TimerModel.base(key).equals("q1"))return false;
        int account=TimerModel.account(key);
        for(String otherKey:TimerModel.SLOTS){
            if(otherKey.equals(key)||TimerModel.account(otherKey)!=account)continue;
            String base=TimerModel.base(otherKey);
            if(!(base.equals("q1")||base.startsWith("r")))continue;
            if(TimerModel.numeric(TimerModel.slot(state,otherKey),1)>start)return true;
        }
        return false;
    }

    /** Direct hardware vibration when alert sound is off, or for the manual test.
      * Does not replace the real notification (which Garmin Connect can forward).
      * Android's global vibration and DND settings still take precedence. */
    public static boolean vibrate(Context context){
        try{
            Vibrator v;
            if(Build.VERSION.SDK_INT>=31){
                VibratorManager vm=(VibratorManager)context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
                v=vm==null?null:vm.getDefaultVibrator();
            }else v=(Vibrator)context.getSystemService(Context.VIBRATOR_SERVICE);
            if(v==null||!v.hasVibrator())return false;
            VibrationEffect effect=VibrationEffect.createWaveform(PULSE,-1);
            if(Build.VERSION.SDK_INT>=33)
                v.vibrate(effect,new VibrationAttributes.Builder().setUsage(VibrationAttributes.USAGE_ALARM).build());
            else
                v.vibrate(effect,new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
            return true;
        }catch(Exception e){return false;}
    }

    @Override public void onReceive(Context context,Intent intent){
        LocalStore store=new LocalStore(context);JSONObject state=store.shown();if(state==null)return;
        String key=intent.getStringExtra("key"),phase=intent.getStringExtra("phase");if(key==null||phase==null)return;
        // A canceled T-1 alarm might still be delivered: never wake after the user disabled it.
        if(phase.equals("screen")&&!store.enableScreenWake())return;
        JSONArray row=TimerModel.slot(state,key);if(row==null||TimerModel.numeric(row,1)!=intent.getLongExtra("start",-1))return;
        long actual=phase.equals("warning")?TimerModel.numeric(row,2)*1000:
            phase.equals("finish")?TimerModel.numeric(row,3)*1000:
            phase.equals("screen")?TimerModel.numeric(row,3)*1000-60000L:TimerModel.numeric(row,8)*1000;
        if(actual<=0||Math.abs(actual-intent.getLongExtra("due",-1))>1000)return; // canceled/replaced alarm
        long serverNow=store.now();
        if(serverNow+1800<actual){
            // Never drop a warning solely because a clock correction made the OS
            // dispatch early. Re-arm it for the corrected server-time deadline.
            AlarmScheduler.retryEarly(context,key,phase,TimerModel.numeric(row,1),actual,serverNow);
            return;
        }
        if(phase.equals("warning")&&serverNow>=TimerModel.numeric(row,3)*1000-1500L)return;
        if(!phase.equals("ready")&&supersededForAlerts(state,key,TimerModel.numeric(row,1)))return;
        if(alreadyDelivered(context,key,phase,TimerModel.numeric(row,1),actual))return;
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
                .putExtra("start",TimerModel.numeric(row,1)).putExtra("phase",phase).putExtra("short_preview",isScreen)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent full=PendingIntent.getActivity(context,AlarmScheduler.requestCode(key,phase)+2000000,view,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
            boolean sound=store.enableSound(),vibration=store.enableVibration();
            String channel=isScreen?SCREEN_CHANNEL:sound?
                (vibration?CHANNEL_TONE_VIBRATE:CHANNEL_TONE_ONLY):
                (vibration?CHANNEL_VIBRATE_ONLY:CHANNEL_QUIET);
            // Full-screen intents must respect the user's app-level display toggle.
            boolean wakeScreen=store.enableScreenWake();
            Notification.Builder builder=new Notification.Builder(context,channel)
                .setSmallIcon(com.strikerpath.timer.R.drawable.ic_timer).setContentTitle(title)
                .setContentText(isScreen?"In 60 Sekunden fertig · kurze Bildschirmvorschau":"StrikerPath · lokaler Android-Alarm")
                .setCategory(Notification.CATEGORY_ALARM).setPriority(Notification.PRIORITY_MAX)
                .setAutoCancel(true).setContentIntent(full)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                // Alarm messages are transient. Only the live countdown remains permanently.
                .setTimeoutAfter(isScreen?9000L:phase.equals("finish")?180000L:45000L);
            if(wakeScreen)builder.setFullScreenIntent(full,true);
            NotificationManager nm=(NotificationManager)context.getSystemService(Context.NOTIFICATION_SERVICE);
            // Recheck immediately before posting: a new timer may have started
            // while Android was building the notification.
            JSONObject currentState=new LocalStore(context).shown();
            JSONArray currentRow=TimerModel.slot(currentState,key);
            long originalStart=TimerModel.numeric(row,1);
            boolean valid=currentRow!=null&&TimerModel.numeric(currentRow,1)==originalStart;
            if(!phase.equals("ready")&&supersededForAlerts(currentState,key,originalStart))valid=false;
            if(alreadyDelivered(context,key,phase,originalStart,actual))valid=false;
            boolean posted=false;
            try{
                if(nm!=null&&valid&&nm.areNotificationsEnabled()){
                    nm.notify(AlarmScheduler.requestCode(key,phase),builder.build());
                    markDelivered(context,key,phase,originalStart,actual);
                    posted=true;
                }
            }catch(SecurityException ignored){}
            // A soundless Android notification channel is NOT a reliable guarantee of
            // vibration (especially if the user muted the channel in system settings).
            // Keep posting a real notification for Garmin Connect, but independently
            // vibrate the phone when sound is disabled or the channel is silent.
            // Do not vibrate for T-1 screen previews or when notifications are blocked.
            if(posted&&!isScreen&&vibration){
                NotificationChannel activeChannel=nm.getNotificationChannel(channel);
                int importance=activeChannel==null?NotificationManager.IMPORTANCE_NONE:activeChannel.getImportance();
                boolean mutedChannel=activeChannel!=null &&
                    (activeChannel.getSound()==null || !activeChannel.shouldVibrate() ||
                     importance<NotificationManager.IMPORTANCE_DEFAULT);
                if(importance>NotificationManager.IMPORTANCE_NONE && (!sound || mutedChannel)){
                    vibrate(context); // hardware fallback, independent of channel sound
                }
            }
            if(phase.equals("finish")){
                Intent refresh=new Intent(context,TimerService.class).setAction(TimerService.ACTION_REFRESH);
                try{context.startForegroundService(refresh);}catch(Exception ignored){}
            }
        }finally{if(wake!=null&&wake.isHeld())wake.release();}
    }
}
