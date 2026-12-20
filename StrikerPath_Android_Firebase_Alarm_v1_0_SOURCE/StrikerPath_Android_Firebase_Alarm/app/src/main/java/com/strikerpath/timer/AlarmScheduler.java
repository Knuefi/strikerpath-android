package com.strikerpath.timer;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import org.json.JSONArray;
import org.json.JSONObject;

/** Android OS alarms survive loss of internet and an ordinary app-process kill. */
public final class AlarmScheduler {
    private AlarmScheduler(){}
    static int requestCode(String key,String phase){return 4000+Math.abs((key+":"+phase).hashCode()%1000000);}
    static PendingIntent intent(Context context,String key,String phase,long start,long due,boolean create){
        Intent i=new Intent(context,AlarmReceiver.class).setAction("com.strikerpath.timer.ALARM."+key+"."+phase)
            .putExtra("key",key).putExtra("phase",phase).putExtra("start",start).putExtra("due",due);
        int flags=PendingIntent.FLAG_IMMUTABLE|(create?PendingIntent.FLAG_UPDATE_CURRENT:PendingIntent.FLAG_NO_CREATE);
        return PendingIntent.getBroadcast(context,requestCode(key,phase),i,flags);
    }
    public static boolean exactAllowed(Context context){AlarmManager am=(AlarmManager)context.getSystemService(Context.ALARM_SERVICE);return Build.VERSION.SDK_INT<31||am.canScheduleExactAlarms();}
    public static void scheduleAll(Context context,LocalStore store,JSONObject state){
        AlarmManager am=(AlarmManager)context.getSystemService(Context.ALARM_SERVICE);if(am==null)return;
        for(String key:TimerModel.SLOTS)for(String phase:new String[]{"warning","finish","ready","screen"}){
            PendingIntent old=intent(context,key,phase,0,0,false);
            if(old!=null){am.cancel(old);old.cancel();}
        }
        if(state==null)return;
        long serverNow=store.now(),systemNow=System.currentTimeMillis();
        for(String key:TimerModel.SLOTS){JSONArray row=TimerModel.slot(state,key);if(row==null)continue;long start=TimerModel.numeric(row,1);
            if(start<=0)continue;
            if(store.enableWarning())arm(context,am,key,"warning",start,TimerModel.numeric(row,2)*1000,serverNow,systemNow);
            long actualEnd=TimerModel.numeric(row,3)*1000;
            if(store.enableFinish())arm(context,am,key,"finish",start,actualEnd,serverNow,systemNow);
            // Exactly T-60s before the real session end (not before the ntfy warning).
            // Skips timers that have under one minute remaining when received.
            if(store.enableScreenWake() && actualEnd>0)
                arm(context,am,key,"screen",start,actualEnd-60000L,serverNow,systemNow);
            if(TimerModel.base(key).startsWith("r")||TimerModel.base(key).startsWith("b")){
                long ready=TimerModel.numeric(row,8)*1000;
                if(ready>0)arm(context,am,key,"ready",start,ready,serverNow,systemNow);
            }
        }
    }
    private static void arm(Context context,AlarmManager am,String key,String phase,long start,long due,long serverNow,long systemNow){
        if(due<=serverNow+1500||due>serverNow+3L*86400000L)return;
        long trigger=systemNow+(due-serverNow);
        PendingIntent pi=intent(context,key,phase,start,due,true);
        try{
            if(exactAllowed(context))am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,trigger,pi);
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,trigger,pi); // fallback is not minute-precise
        }catch(SecurityException ex){am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,trigger,pi);}
    }
}
