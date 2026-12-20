package com.strikerpath.timer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import org.json.JSONObject;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.auth.FirebaseUser;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class TimerService extends Service {
    public static final String ACTION_REFRESH="com.strikerpath.timer.SYNC";
    private static final String CH="sp_countdown_v1";
    static final int NOTICE=100;
    private Handler handler;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final AtomicBoolean polling=new AtomicBoolean(false);
    private LocalStore store;
    private boolean running=false;
    private ListenerRegistration realtime;
    private String listeningUid="";
    private String previousNotification="";
    private String previousAlarmSnapshot="";
    private long lastNotificationAt=0;
    private final Runnable tick=new Runnable(){@Override public void run(){
        if(!running)return;
        try{refreshNotification(false);
            // Redundant on-device check while our visible countdown service runs.
            // Suppresses duplicate notifications via AlarmReceiver's delivered ledger.
            AlarmScheduler.deliverDueWhileRunning(TimerService.this,store,store.shown());
        }catch(Exception e){Log.w("SP-Timer","Anzeige/Alarm: "+e.getClass().getSimpleName());}
        handler.postDelayed(this,1000);
    }};
    private final Runnable sync=new Runnable(){@Override public void run(){
        if(!running)return;ensureRealtimeListener();syncOnce();handler.postDelayed(this,FirebaseLive.available()?120000:10000);
    }};
    @Override public void onCreate(){super.onCreate();FirebaseLive.init(this);store=new LocalStore(this);handler=new Handler(Looper.getMainLooper());ensureChannel();running=true;AlarmScheduler.scheduleAll(this,store,store.shown());}
    private void ensureChannel(){
        NotificationChannel channel=new NotificationChannel(CH,"StrikerPath Live-Countdown",NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("Aktueller Timer. Android zählt die Sekunden selbst herunter.");channel.setSound(null,null);channel.enableVibration(false);
        ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(channel);
        AlarmReceiver.ensureChannel(this);
    }
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        if(!store.active()){stopSelf();return START_NOT_STICKY;}
        Notification n=createNotification();
        try{if(Build.VERSION.SDK_INT>=29)startForeground(NOTICE,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(NOTICE,n);
        }catch(Exception e){stopSelf();return START_NOT_STICKY;}
        handler.removeCallbacks(tick);handler.post(tick);
        handler.removeCallbacks(sync);handler.post(sync);
        ensureRealtimeListener();
        return START_STICKY;
    }
    private void ensureRealtimeListener(){
        if(!FirebaseLive.available())return; // verified REST sync fallback, no invalid web App ID
        FirebaseUser user=FirebaseLive.auth().getCurrentUser();
        if(user==null){store.setInfo("Firebase Echtzeit-Sitzung fehlt – App öffnen und erneut anmelden.");return;}
        String uid=user.getUid();
        if(!uid.equals(store.uid())){store.setInfo("Firebase-Nutzer-ID stimmt nicht überein. Kein Remote-Abgleich.");return;}
        if(realtime!=null&&uid.equals(listeningUid))return;
        if(realtime!=null)realtime.remove();
        listeningUid=uid;
        realtime=FirebaseLive.db().collection("users").document(uid).collection("sync").document("state")
            .addSnapshotListener((snapshot,error)->{
                if(error!=null){store.setInfo("⚠ Firebase Listener: "+error.getMessage());return;}
                if(snapshot==null||!snapshot.exists())return;
                if(snapshot.getMetadata().isFromCache())return; // do not treat stale cached state as verified
                // An actual remote change or reconnection triggers a CAS-safe REST read.
                syncOnce();
            });
    }
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public void onDestroy(){running=false;if(handler!=null){handler.removeCallbacks(tick);handler.removeCallbacks(sync);}if(realtime!=null){realtime.remove();realtime=null;}worker.shutdownNow();super.onDestroy();}
    private Notification createNotification(){
        JSONObject state=store.shown();long now=store.now();TimerModel.Next next=TimerModel.nearest(state,now);
        String latch=store.latch();boolean red=!latch.isEmpty();String key=red?latch:next==null?"":next.key;
        String title=red?"FERTIG · "+TimerModel.base(key).toUpperCase()+" A"+TimerModel.account(key):
             next==null?"StrikerPath · kein laufender Timer":"StrikerPath · "+TimerModel.base(key).toUpperCase()+" A"+TimerModel.account(key);
        PendingIntent open=PendingIntent.getActivity(this,1000,new Intent(this,MainActivity.class),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder n=new Notification.Builder(this,CH).setSmallIcon(R.drawable.ic_timer).setContentTitle(title)
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PUBLIC).setColor(red?Color.RED:Color.rgb(24,145,112))
            .setContentText(red?"00:00 · Neuen Timer für denselben Account starten":next==null?"Warte auf Timer · Firebase verbunden":"Restzeit bis zum tatsächlichen Ende")
            .setShowWhen(false);
        if(next!=null&&!red){
            // setWhen is a local-wall value. Adjust from common server-based clock.
            long localDeadline=System.currentTimeMillis()+(next.endMs-now);
            n.setWhen(localDeadline).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true);
        }
        return n.build();
    }
    private void refreshNotification(boolean force){
        JSONObject st=store.shown();TimerModel.Next next=TimerModel.nearest(st,store.now());
        String fingerprint=store.latch()+"/"+(next==null?"none":next.key+"/"+next.startMs+"/"+next.endMs)+"/"+store.offset()/1000;
        long now=android.os.SystemClock.elapsedRealtime();
        // Android chronometer updates itself; avoid rewriting notification every second.
        if(force||!fingerprint.equals(previousNotification)||now-lastNotificationAt>60000){
            previousNotification=fingerprint;lastNotificationAt=now;
            ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).notify(NOTICE,createNotification());
        }
    }
    public void syncOnce(){if(!polling.compareAndSet(false,true))return;
        worker.execute(()->{
            try{
                if(store.uid().isEmpty())return;
                FirebaseGateway api=new FirebaseGateway(store);
                FirebaseGateway.Snapshot remote=api.read();
                JSONObject before=store.shown();
                JSONObject pending=store.pending();
                if(pending!=null){
                    JSONObject base=store.pendingBase();if(base==null){store.setInfo("Offline-Änderungen ohne Basis – nicht überschreiben");return;}
                    List<String> conflicts=new ArrayList<>();
                    JSONObject merge=TimerModel.merge(base,pending,remote.value,conflicts,store.now());
                    if(!conflicts.isEmpty()){store.backupConflict(base,pending,remote.value,String.join(", ",conflicts));}
                    // Confirmed event already equal to local? Avoid unnecessary CAS write.
                    if(remote.value.optString("e").equals(pending.optString("e"))){store.finishSync(remote.value);}
                    else {try{api.write(merge,remote.updateTime);store.finishSync(merge);}catch(FirebaseGateway.Conflict ex){store.setInfo("Gleichzeitige Firebase-Änderung; neuer Versuch läuft");return;}}
                    store.setInfo(conflicts.isEmpty()?"✓ Offline-Änderungen synchronisiert":"⚠ Synchronisiert mit Konflikt-Backup: "+String.join(", ",conflicts));
                }else {
                    JSONObject old=store.confirmed();
                    if(old==null||!old.optString("e").equals(remote.value.optString("e")))store.saveRemote(remote.value);
                    store.setInfo("✓ Firebase synchronisiert");
                }
                JSONObject after=store.shown();
                if(AlarmReceiver.hasNewStart(before,after))AlarmReceiver.clearOldAlerts(this);
                store.refreshLatch(after);
                if(!store.hasPending()){
                    JSONObject st=store.shown();String signature=st==null?"":st.toString()+"/"+store.enableWarning()+"/"+store.enableFinish()+"/"+Math.round(store.offset()/500d);
                    if(!signature.equals(previousAlarmSnapshot)){
                        AlarmScheduler.scheduleAll(this,store,st);previousAlarmSnapshot=signature;
                    }
                }
                handler.post(()->refreshNotification(true));
            }catch(Exception e){store.setInfo("⚠ Lokal gespeichert · "+e.getMessage());}
            finally{polling.set(false);}
        });
    }
}
