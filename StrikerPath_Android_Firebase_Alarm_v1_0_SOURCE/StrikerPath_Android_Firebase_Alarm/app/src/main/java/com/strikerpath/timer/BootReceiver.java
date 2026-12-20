package com.strikerpath.timer;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context,Intent intent){
        LocalStore store=new LocalStore(context);
        if(!store.active())return;
        AlarmScheduler.invalidateAfterBoot(context);
        AlarmScheduler.scheduleAll(context,store,store.shown());
        // Starting a foreground service from BOOT_COMPLETED may be restricted by
        // the Android version/manufacturer. Local OS alarms still run independently.
        try{context.startForegroundService(new Intent(context,TimerService.class));}catch(Exception ignored){}
    }
}
