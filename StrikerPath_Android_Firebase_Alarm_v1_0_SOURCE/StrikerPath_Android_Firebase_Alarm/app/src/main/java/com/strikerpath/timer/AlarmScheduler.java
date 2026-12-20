package com.strikerpath.timer;

import android.app.AlarmManager;
import android.app.NotificationManager;
import android.app.NotificationChannel;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import org.json.JSONArray;
import org.json.JSONObject;
import java.text.DateFormat;
import java.util.Date;

/** Local alarms are scheduled per timer. Unchanged alarms must not be canceled during Firebase updates. */
public final class AlarmScheduler {
    private AlarmScheduler(){}
    private static final String PREFS="sp_planned_alarm_events_v15";
    private static final String[] PHASES={"warning","finish","ready","screen"};
    static int requestCode(String key,String phase){return 4000+Math.abs((key+":"+phase).hashCode()%1000000);}
    static PendingIntent intent(Context context,String key,String phase,long start,long due,boolean create){
        Intent i=new Intent(context,AlarmReceiver.class).setAction("com.strikerpath.timer.ALARM."+key+"."+phase)
            .putExtra("key",key).putExtra("phase",phase).putExtra("start",start).putExtra("due",due);
        int flags=PendingIntent.FLAG_IMMUTABLE|(create?PendingIntent.FLAG_UPDATE_CURRENT:PendingIntent.FLAG_NO_CREATE);
        return PendingIntent.getBroadcast(context,requestCode(key,phase),i,flags);
    }
    public static boolean exactAllowed(Context context){
        AlarmManager am=(AlarmManager)context.getSystemService(Context.ALARM_SERVICE);
        return am!=null&&(Build.VERSION.SDK_INT<31||am.canScheduleExactAlarms());
    }
    private static String prefKey(String key,String phase){return key+"/"+phase;}
    private static String fingerprint(long start,long due){return start+":"+due;}
    private static void cancel(Context context,AlarmManager am,String key,String phase){
        PendingIntent old=intent(context,key,phase,0,0,false);
        if(old!=null){am.cancel(old);old.cancel();}
    }
    /**
     * After a reboot Android loses all AlarmManager events, but app preferences survive.
     * Invalidate the preference cache to force a fresh OS schedule.
     */
    public static void invalidateAfterBoot(Context context){
        context.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().clear().commit();
    }
    /**
     * Reschedule only altered events. The former cancel-all policy could erase an
     * imminent recovery warning during an unrelated Firebase update; the new
     * schedule would then refuse to recreate it because its due time was close.
     */
    public static synchronized void scheduleAll(Context context,LocalStore store,JSONObject state){
        AlarmManager am=(AlarmManager)context.getSystemService(Context.ALARM_SERVICE);if(am==null)return;
        SharedPreferences plan=context.getSharedPreferences(PREFS,Context.MODE_PRIVATE);
        long serverNow=store.now(),systemNow=System.currentTimeMillis();
        for(String key:TimerModel.SLOTS){
            JSONArray row=state==null?null:TimerModel.slot(state,key);
            long start=TimerModel.numeric(row,1);
            long end=TimerModel.numeric(row,3)*1000;
            for(String phase:PHASES){
                long due=0;
                if(start>0){
                    if(phase.equals("warning")&&store.enableWarning())due=TimerModel.numeric(row,2)*1000;
                    else if(phase.equals("finish")&&store.enableFinish())due=end;
                    else if(phase.equals("screen")&&store.enableScreenWake()&&end>0)due=end-60000L;
                    else if(phase.equals("ready")&&(TimerModel.base(key).startsWith("r")||TimerModel.base(key).startsWith("b")))due=TimerModel.numeric(row,8)*1000;
                }
                String pkey=prefKey(key,phase),previous=plan.getString(pkey,"");
                // Keep an already-scheduled event when it's close to due, even if an
                // unrelated sync takes place. Do not cancel alarms being dispatched.
                boolean future=due>serverNow && due<serverNow+3L*86400000L;
                // Leave overdue alarms alone briefly: Android may still be delivering
                // them after Doze. Never re-arm a warning whose due time has passed,
                // otherwise a sync could emit the same notification twice.
                boolean dueInFlight=due>0 && due<=serverNow && due>=serverNow-30000L
                    && fingerprint(start,due).equals(previous);
                if(dueInFlight)continue;
                if(!future){
                    if(!previous.isEmpty()||intent(context,key,phase,0,0,false)!=null){
                        cancel(context,am,key,phase);plan.edit().remove(pkey).remove("trigger/"+pkey).commit();
                    }
                    continue;
                }
                String wanted=fingerprint(start,due);
                if(wanted.equals(previous) && intent(context,key,phase,0,0,false)!=null){
                    // If Firebase later corrects the device's time offset by a few
                    // seconds, move alarms that are not imminent; never churn an
                    // alarm in its last 15 seconds before dispatch.
                    long expectedTrigger=systemNow+(due-serverNow);
                    long storedTrigger=plan.getLong("trigger/"+pkey,0L);
                    if(due-serverNow<=15000L || (storedTrigger!=0L && Math.abs(storedTrigger-expectedTrigger)<3000L))continue;
                }
                cancel(context,am,key,phase);
                if(scheduleSingle(context,am,key,phase,start,due,serverNow,systemNow))
                    plan.edit().putString(pkey,wanted).putLong("trigger/"+pkey,systemNow+Math.max(100L,due-serverNow)).commit();
                else plan.edit().remove(pkey).remove("trigger/"+pkey).commit();
            }
        }
    }
    private static boolean scheduleSingle(Context context,AlarmManager am,String key,String phase,long start,long due,long serverNow,long systemNow){
        if(due<serverNow-30000L||due>serverNow+3L*86400000L)return false;
        // If a schedule was temporarily interrupted very near its deadline,
        // recover it rather than silently dropping the warning.
        long trigger=systemNow+Math.max(100L,due-serverNow);
        PendingIntent pi=intent(context,key,phase,start,due,true);
        try{
            if(exactAllowed(context))am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,trigger,pi);
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,trigger,pi);
            return true;
        }catch(SecurityException ex){
            try{am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,trigger,pi);return true;}
            catch(RuntimeException ignored){return false;}
        }catch(RuntimeException ex){return false;}
    }
    /**
     * Foreground-service safety net for a missed/delayed OS alarm. Most of the time
     * AlarmManager fires first; the receiver's durable delivered-record prevents
     * duplicate notifications. This also handles a PC timer received through
     * Firebase after its warning timestamp but before its real finish.
     *
     * It cannot keep firing if Android stops the foreground service: the OS alarm
     * remains the independent fallback for that situation.
     */
    public static void deliverDueWhileRunning(Context context,LocalStore store,JSONObject state){
        if(state==null)return;
        NotificationManager notificationManager=(NotificationManager)context.getSystemService(Context.NOTIFICATION_SERVICE);
        if(notificationManager==null||!notificationManager.areNotificationsEnabled())return;
        long now=store.now();
        for(String key:TimerModel.SLOTS){
            JSONArray row=TimerModel.slot(state,key);
            if(row==null)continue;
            long start=TimerModel.numeric(row,1),end=TimerModel.numeric(row,3)*1000;
            if(start<=0||end<=0)continue;
            for(String phase:new String[]{"warning","finish","ready"}){
                long due=phase.equals("warning")?TimerModel.numeric(row,2)*1000:
                    phase.equals("finish")?end:TimerModel.numeric(row,8)*1000;
                if(due<=0||due>now||due<now-120000L)continue;
                if(phase.equals("warning")&&(!store.enableWarning()||end<=now+2000L))continue;
                if(phase.equals("finish")&&!store.enableFinish())continue;
                if(phase.equals("ready")&&!(TimerModel.base(key).startsWith("r")||TimerModel.base(key).startsWith("b")))continue;
                if(AlarmReceiver.alreadyDelivered(context,key,phase,start,due))continue;
                Intent deliver=new Intent(context,AlarmReceiver.class)
                    .setAction("com.strikerpath.timer.ALARM."+key+"."+phase)
                    .putExtra("key",key).putExtra("phase",phase)
                    .putExtra("start",start).putExtra("due",due);
                context.sendBroadcast(deliver);
            }
        }
    }

    /** Alarm can wake a little early after clock correction: re-arm, never silently discard. */
    static void retryEarly(Context context,String key,String phase,long start,long due,long serverNow){
        AlarmManager am=(AlarmManager)context.getSystemService(Context.ALARM_SERVICE);
        if(am==null)return;
        // Guard against accidental loops on a faulty clock or corrupt state.
        if(due>serverNow+500L && due<serverNow+120000L)
            scheduleSingle(context,am,key,phase,start,due,serverNow,System.currentTimeMillis());
    }
    public static String diagnose(Context context,LocalStore store,JSONObject state){
        NotificationManager nm=(NotificationManager)context.getSystemService(Context.NOTIFICATION_SERVICE);
        StringBuilder message=new StringBuilder();
        message.append("Vorwarnung: ").append(store.enableWarning()?"AN":"AUS").append('\n');
        if(state!=null)message.append("Vorwarnzeit: ").append(Math.abs(state.optInt("b",-20)))
            .append(" Sekunden ").append(state.optInt("b",-20)<=0?"vor":"nach").append(" Ende\n");
        message.append("Benachrichtigungen: ").append(nm!=null&&nm.areNotificationsEnabled()?"erlaubt":"BLOCKIERT").append('\n');
        message.append("Alarmton: ").append(store.enableSound()?"AN":"AUS").append(" · Vibration: ")
            .append(store.enableVibration()?"AN":"AUS").append('\n');
        message.append("Exakte Alarme: ").append(exactAllowed(context)?"erlaubt":"NICHT erlaubt (Warnung kann verspätet sein)").append('\n');
        if(nm!=null){
            String channelId=store.enableSound()?(store.enableVibration()?AlarmReceiver.CHANNEL_TONE_VIBRATE:AlarmReceiver.CHANNEL_TONE_ONLY):
                (store.enableVibration()?AlarmReceiver.CHANNEL_VIBRATE_ONLY:AlarmReceiver.CHANNEL_QUIET);
            NotificationChannel channel=nm.getNotificationChannel(channelId);
            message.append("Alarmkanal: ").append(channel==null?"noch nicht eingerichtet":
                channel.getImportance()==NotificationManager.IMPORTANCE_NONE?"BLOCKIERT":
                channel.getImportance()<=NotificationManager.IMPORTANCE_LOW?"LAUTLOS/NIEDRIG – prüfen":"aktiv").append('\n');
        }
        long now=store.now();long best=Long.MAX_VALUE;String found="";
        for(String key:TimerModel.SLOTS){
            if(!TimerModel.base(key).startsWith("r"))continue;
            JSONArray row=state==null?null:TimerModel.slot(state,key);
            long warning=TimerModel.numeric(row,2)*1000,end=TimerModel.numeric(row,3)*1000;
            if(warning>now && end>now && warning<best){best=warning;found=key;}
        }
        if(state!=null&&state.optInt("b",-20)>=0)
            message.append("ACHTUNG: Puffer >= 0. Die Warnung liegt nicht VOR dem Timerende!\n");
        if(found.isEmpty())message.append("Kein noch ausstehender Recovery-Vorwarntermin gespeichert.");
        else{
            boolean pending=intent(context,found,"warning",0,0,false)!=null;
            message.append("Nächste Recovery-Vorwarnung: ").append(found.toUpperCase()).append(" um ")
                .append(DateFormat.getTimeInstance(DateFormat.MEDIUM).format(new Date(best))).append('\n');
            message.append("Android-Alarm eingeplant: ").append(pending?"JA":"NEIN");
        }
        message.append("\n\nFalls exakte Alarme oder Benachrichtigungen blockiert sind, bitte die Android-Alarmberechtigungen öffnen. Prüfe auch Nicht stören und Akku-Einschränkungen.");
        return message.toString();
    }
}
