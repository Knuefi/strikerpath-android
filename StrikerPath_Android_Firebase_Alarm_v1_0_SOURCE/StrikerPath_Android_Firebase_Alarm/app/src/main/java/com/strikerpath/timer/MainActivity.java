package com.strikerpath.timer;

import android.Manifest;
import android.app.Activity;
import android.app.AlarmManager;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.Switch;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.app.AlertDialog;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Complete independent Android controls for the same three-account Firebase timer state. */
public class MainActivity extends Activity {
    private static final int BG=0xff111a29, CARD=0xff1d2b42, TEXT=0xffe6f4f3, MUTED=0xffb3c9d0, GREEN=0xff1a795b,BLUE=0xff3d6096, RED=0xff952d39;
    private final Handler uiHandler=new Handler(Looper.getMainLooper());
    private final ExecutorService loginWorker=Executors.newSingleThreadExecutor();
    private LocalStore store;
    private LinearLayout body,accountContainer;
    private TextView headline,subline,syncStatus;
    private EditText email,password;
    private LinearLayout loginBox;
    private int selected=1;
    private TextView[] clockLabels=new TextView[8], durationLabels=new TextView[8];
    private Button[] accountTabs=new Button[3];
    private boolean built=false;
    private static final int EXPORT_BACKUP=77;
    @Override public void onCreate(Bundle saved){super.onCreate(saved);FirebaseLive.init(this);store=new LocalStore(this);build();
        if(store.active()&&!store.refreshToken().isEmpty())startServiceSafe();
        checkNotificationPermission();
        uiHandler.post(update);
    }
    @Override public void onDestroy(){uiHandler.removeCallbacks(update);loginWorker.shutdownNow();super.onDestroy();}
    private final Runnable update=new Runnable(){@Override public void run(){refreshLabels();uiHandler.postDelayed(this,1000);}};
    private static GradientDrawable bg(int color,int border){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(20);d.setStroke(1,border);return d;}
    private TextView text(String s,int size,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);return t;}
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private int dp(int d){return (int)(getResources().getDisplayMetrics().density*d+.5f);}
    private LinearLayout.LayoutParams lp(int w,int h){return new LinearLayout.LayoutParams(w<0?w:dp(w),h<0?h:dp(h));}
    private Button button(String name,int color){Button b=new Button(this);b.setText(name);b.setAllCaps(false);b.setTextColor(Color.WHITE);b.setTextSize(13);b.setMinHeight(0);b.setMinimumHeight(0);b.setBackground(bg(color,0xff415d6b));return b;}
    private void addGap(LinearLayout parent,int h){View gap=new View(this);parent.addView(gap,lp(1,h));}
    private void build(){
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(BG);
        body=column();body.setPadding(dp(13),dp(15),dp(13),dp(24));scroll.addView(body);setContentView(scroll);
        TextView title=text("STRIKERPATH · TIMER",22,TEXT);title.setTypeface(null,Typeface.BOLD);body.addView(title);
        TextView detail=text("Android · Firebase · lokale Alarme",12,MUTED);body.addView(detail);
        addGap(body,12);
        LinearLayout banner=column();banner.setPadding(dp(15),dp(10),dp(15),dp(10));banner.setBackground(bg(CARD,0xff365271));body.addView(banner,lp(-1,-2));
        headline=text("Kein laufender Timer",17,MUTED);headline.setTypeface(Typeface.MONOSPACE,Typeface.BOLD);banner.addView(headline);
        subline=text("Nächste tatsächliche Fertigstellung",12,MUTED);banner.addView(subline);
        addGap(body,8);
        syncStatus=text("Firebase wird geprüft…",12,MUTED);body.addView(syncStatus);
        LinearLayout actionBar=row();body.addView(actionBar,lp(-1,-2));
        Button sync=button("↻ Jetzt synchronisieren",BLUE);actionBar.addView(sync,new LinearLayout.LayoutParams(0,dp(43),1));sync.setOnClickListener(v->{startServiceSafe();store.setInfo("Synchronisation angefordert…");refreshLabels();});
        Button reset=button("› Weiter",0xff444d60);LinearLayout.LayoutParams rp=lp(92,43);rp.leftMargin=dp(6);actionBar.addView(reset,rp);reset.setOnClickListener(v->{store.clearLatch();refreshLabels();});
        addGap(body,10);
        LinearLayout tabs=row();body.addView(tabs,lp(-1,46));
        for(int i=1;i<=3;i++){final int index=i;Button b=button("A"+i,i==selected?GREEN:BLUE);tabs.addView(b,new LinearLayout.LayoutParams(0,-1,1));LinearLayout.LayoutParams p=(LinearLayout.LayoutParams)b.getLayoutParams();p.rightMargin=dp(4);b.setLayoutParams(p);accountTabs[i-1]=b;b.setOnClickListener(v->{selected=index;drawAccount();});}
        addGap(body,6);
        accountContainer=column();body.addView(accountContainer);
        addGap(body,18);
        Button perms=button("Android-Alarmberechtigungen",BLUE);body.addView(perms,lp(-1,44));perms.setOnClickListener(v->permissionDialog());
        Button checkWarnings=button("Recovery-Vorwarnung prüfen",BLUE);body.addView(checkWarnings,lp(-1,43));
        checkWarnings.setOnClickListener(v->show(AlarmScheduler.diagnose(this,store,store.shown())));
        addGap(body,8);
        CheckBox early=new CheckBox(this);early.setText("Vorwarnung zum eingestellten Pufferzeitpunkt");early.setTextColor(TEXT);early.setChecked(store.enableWarning());body.addView(early);
        CheckBox finish=new CheckBox(this);finish.setText("Alarm beim tatsächlichen Timerende");finish.setTextColor(TEXT);finish.setChecked(store.enableFinish());body.addView(finish);
        // User controls the alarm sound and the vibrator separately. Do not instruct users
        // to set the Android notification channel itself to "Silent": that can suppress haptics.
        CheckBox sound=new CheckBox(this);
        sound.setText("Alarmton abspielen");sound.setTextColor(TEXT);sound.setChecked(store.enableSound());body.addView(sound);
        CheckBox vibration=new CheckBox(this);
        vibration.setText("Vibration (auch ohne Alarmton)");vibration.setTextColor(TEXT);vibration.setChecked(store.enableVibration());body.addView(vibration);
        sound.setOnCheckedChangeListener((box,checked)->store.configureAlertOutput(checked,vibration.isChecked()));
        vibration.setOnCheckedChangeListener((box,checked)->store.configureAlertOutput(sound.isChecked(),checked));
        Button testVibration=button("Vibration testen",BLUE);
        body.addView(testVibration,lp(-1,43));
        testVibration.setOnClickListener(v->{
            if(!AlarmReceiver.vibrate(this))show("Keine Vibration möglich. Bitte Vibration in den Android-Systemeinstellungen aktivieren und 'Nicht stören' prüfen.");
        });
        TextView vibrationHelp=text("Für Vibrationsalarm OHNE Ton: hier 'Alarmton abspielen' AUS und 'Vibration' AN. Benachrichtigungskanäle in Android nicht auf 'Lautlos' setzen; das kann auch Vibrationen blockieren. 'Nicht stören' und globale Vibrationsregeln gelten weiterhin.",12,MUTED);
        body.addView(vibrationHelp);
        addGap(body,8);
        Switch screen=new Switch(this);
        screen.setText("Bildschirm einschalten bei Alarmen / T−1 Min");
        screen.setTextColor(TEXT);screen.setChecked(store.enableScreenWake());body.addView(screen);
        screen.setOnCheckedChangeListener((box,isChecked)->{
            store.configureScreenWake(isChecked);
            AlarmScheduler.scheduleAll(this,store,store.shown());
            if(!isChecked)AlarmReceiver.clearScreenPreviews(this);
            if(isChecked && !AlarmScheduler.exactAllowed(this))
                show("Bildschirm AN: Für pünktliche Vorschau 'Wecker & Erinnerungen' und Vollbildbenachrichtigungen erlauben.");
        });
        TextView screenHelp=text("AUS: keine Vollbild-Bildschirmaktivierung durch SP Timer; Vibration, Ton und normale Benachrichtigungen bleiben erhalten. AN: auch die separate T−1-Minuten-Vorschau wird aktiviert. Android kann die Bildschirmaktivierung trotzdem einschränken.",12,MUTED);
        body.addView(screenHelp);
        early.setOnCheckedChangeListener((box,isChecked)->{store.configureAlarms(isChecked,finish.isChecked());AlarmScheduler.scheduleAll(this,store,store.shown());});
        finish.setOnCheckedChangeListener((box,isChecked)->{store.configureAlarms(early.isChecked(),isChecked);AlarmScheduler.scheduleAll(this,store,store.shown());});
        TextView displayNote=text("Android 14: Die schmale Statusleiste zeigt nur das App-Symbol. Die ablaufende Restzeit steht in der ausgeklappten Benachrichtigung und auf dem Sperrbildschirm, soweit zugelassen.",12,MUTED);body.addView(displayNote);
        Button backup=button("Lokales Timer-Backup exportieren",BLUE);body.addView(backup,lp(-1,43));
        backup.setOnClickListener(v->{Intent create=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"strikerpath_android_backup.json");startActivityForResult(create,EXPORT_BACKUP);});
        addGap(body,8);
        Button med=button("Medical Center Level bearbeiten",BLUE);body.addView(med,lp(-1,44));med.setOnClickListener(v->changeMedical());
        addGap(body,10);
        LinearLayout authCard=column();authCard.setPadding(dp(14),dp(12),dp(14),dp(14));authCard.setBackground(bg(CARD,0xff345173));body.addView(authCard,lp(-1,-2));
        TextView authTitle=text("Firebase-Konto",18,TEXT);authTitle.setTypeface(null,Typeface.BOLD);authCard.addView(authTitle);addGap(authCard,8);
        loginBox=column();authCard.addView(loginBox);
        email=new EditText(this);email.setHint("E-Mail");email.setSingleLine(true);email.setInputType(android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);email.setTextColor(TEXT);email.setHintTextColor(MUTED);email.setText(store.email());loginBox.addView(email,lp(-1,48));
        password=new EditText(this);password.setHint("Passwort (wird nicht gespeichert)");password.setSingleLine(true);password.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);password.setTextColor(TEXT);password.setHintTextColor(MUTED);loginBox.addView(password,lp(-1,48));
        Button login=button("Bei Firebase anmelden",GREEN);loginBox.addView(login,lp(-1,48));login.setOnClickListener(v->login());
        Button logout=button("Firebase-Verbindung beenden",0xff544053);authCard.addView(logout,lp(-1,45));logout.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("Verbindung beenden?")
            .setMessage("Offline-Daten bleiben gespeichert, aber die Hintergrund-Synchronisierung stoppt. Vorher ungesendete Änderungen synchronisieren.")
            .setPositiveButton("Beenden",(d,w)->{if(store.hasPending())show("Noch ungesendete Offline-Änderungen – zuerst synchronisieren!");else{if(FirebaseLive.available())FirebaseLive.auth().signOut();store.clearCredentials();stopService(new Intent(this,TimerService.class));renderLogin();refreshLabels();}})
            .setNegativeButton("Abbrechen",null).show());
        TextView notes=text("Die Windows-App darf weiterlaufen. Start am Handy funktioniert auch bei ausgeschaltetem PC. Lokale Android-Alarme funktionieren für bereits empfangene Timer offline. Die ntfy-App ist dafür nicht erforderlich.",12,MUTED);notes.setPadding(0,dp(10),0,0);authCard.addView(notes);
        renderLogin();drawAccount();built=true;
    }
    private void renderLogin(){if(loginBox!=null)loginBox.setVisibility(store.active()&&(!FirebaseLive.available()||FirebaseLive.auth().getCurrentUser()!=null)?View.GONE:View.VISIBLE);}
    private void drawAccount(){
        if(accountContainer==null)return;
        accountContainer.removeAllViews();
        for(int i=0;i<3;i++)accountTabs[i].setBackground(bg(selected==i+1?GREEN:BLUE,0xff415d6b));
        JSONObject st=store.shown();
        TextView hdr=text("Account "+selected+" · Timer starten",17,TEXT);hdr.setTypeface(null,Typeface.BOLD);accountContainer.addView(hdr);
        addGap(accountContainer,7);
        for(int i=0;i<TimerModel.BASE.length;i++){
            final String key=TimerModel.key(TimerModel.BASE[i],selected), base=TimerModel.BASE[i];
            LinearLayout panel=column();panel.setPadding(dp(9),dp(8),dp(9),dp(8));panel.setBackground(bg(CARD,0xff344962));accountContainer.addView(panel,lp(-1,-2));addGap(accountContainer,6);
            LinearLayout head=row();panel.addView(head);
            String label=base.equals("q1")?"Quick":base.startsWith("r")?base.toUpperCase():base.equals("b1")?"Booster":"Booster 2";
            TextView desc=text(label,16,TEXT);desc.setTypeface(null,Typeface.BOLD);head.addView(desc,new LinearLayout.LayoutParams(0,dp(26),1));
            TextView remaining=text("",14,0xff82e2bd);remaining.setTypeface(Typeface.MONOSPACE,Typeface.BOLD);head.addView(remaining);clockLabels[i]=remaining;
            TextView dur=text("",12,MUTED);panel.addView(dur);durationLabels[i]=dur;
            LinearLayout actions=row();panel.addView(actions);
            Button normal=button("▶ Start",GREEN);actions.addView(normal,new LinearLayout.LayoutParams(0,dp(41),2));normal.setOnClickListener(v->start(key,false));
            if(base.equals("q1")){
                Button alternate=button("▶ Alt Q",BLUE);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(41),2);p.leftMargin=dp(4);actions.addView(alternate,p);alternate.setOnClickListener(v->start(key,true));
            }
            Button edit=button("✎",0xff4c5467);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(41),1);p.leftMargin=dp(4);actions.addView(edit,p);edit.setOnClickListener(v->editDuration(key,false));
            Button clear=button("×",0xff6d3747);LinearLayout.LayoutParams q=new LinearLayout.LayoutParams(0,dp(41),1);q.leftMargin=dp(4);actions.addView(clear,q);clear.setOnClickListener(v->cancel(key));
        }
        refreshLabels();
    }
    private void refreshLabels(){
        if(headline==null)return;
        JSONObject state=store.shown();long now=store.now();store.refreshLatch(state);
        String latch=store.latch();TimerModel.Next next=TimerModel.nearest(state,now);
        if(!latch.isEmpty()){
            headline.setText("00:00  ·  FERTIG  "+TimerModel.base(latch).toUpperCase()+" A"+TimerModel.account(latch));
            headline.setTextColor(0xffffb1ad);
            subline.setText("Neuen Timer desselben Accounts starten oder › Weiter wählen");
        }else if(next!=null){
            long left=TimerModel.remaining(next.endMs,now);
            headline.setText(TimerModel.clock(left)+"  ·  "+TimerModel.base(next.key).toUpperCase()+" A"+TimerModel.account(next.key));
            headline.setTextColor(left<600?0xff61edb3:0xffe5f4ec);
            subline.setText("Tatsächliches Ende · nicht die Vorwarnung");
        }else{headline.setText("Kein laufender Timer");headline.setTextColor(MUTED);subline.setText("Start über die Buttons unten");}
        String status=store.info();
        syncStatus.setText((store.hasPending()?"⚠ Auf dem Handy gespeichert – Übertragung ausstehend · ":"● ")+status);
        syncStatus.setTextColor(store.hasPending()?0xffffc47b:0xffa3e4c9);
        if(!built)return;
        for(int i=0;i<TimerModel.BASE.length;i++){
            String key=TimerModel.key(TimerModel.BASE[i],selected);JSONArray row=state==null?null:TimerModel.slot(state,key);
            int sec=state==null?0:TimerModel.duration(state,key,false);
            if(durationLabels[i]!=null)durationLabels[i].setText("Dauer: "+TimerModel.clock(sec)+(i==0?" · Alt: "+TimerModel.clock(state==null?0:TimerModel.duration(state,key,true)):""));
            if(clockLabels[i]==null)continue;
            long end=row==null?0:TimerModel.numeric(row,3)*1000;
            String line=row==null?"Bereit":end>now?TimerModel.clock(TimerModel.remaining(end,now)):"00:00";
            clockLabels[i].setText(line);
            clockLabels[i].setTextColor(row!=null&&end<=now?0xffffa3a3:0xff82e2bd);
        }
    }
    private void show(String msg){new AlertDialog.Builder(this).setMessage(msg).setPositiveButton("OK",null).show();}
    private void startServiceSafe(){
        if(!store.active())return;
        try{startForegroundService(new Intent(this,TimerService.class).setAction(TimerService.ACTION_REFRESH));}
        catch(Exception e){store.setInfo("Hintergrunddienst konnte nicht gestartet werden: "+e.getMessage());}
    }
    private void localEdit(String key,boolean alt,int seconds,int operation){
        JSONObject st=store.shown();if(st==null){show("Zuerst Firebase anmelden und einen Serverstand laden. Es werden keine Timer auf Verdacht überschrieben.");return;}
        try{
            JSONObject next=operation==1?TimerModel.start(st,key,alt,store.now()):operation==2?TimerModel.cancel(st,key,store.now()):TimerModel.editDuration(st,key,alt,seconds,store.now());
            store.saveDraft(next);store.refreshLatch(next);
            if(operation==1)AlarmReceiver.clearOldAlerts(this); // new timer replaces stale "Bald fertig" notices
            AlarmScheduler.scheduleAll(this,store,next);startServiceSafe();refreshLabels();
        }catch(Exception e){show("Änderung nicht gespeichert: "+e.getMessage());}
    }
    private void start(String key,boolean alt){localEdit(key,alt,0,1);}
    private void cancel(String key){
        new AlertDialog.Builder(this).setTitle("Timer löschen?").setMessage(key+" auf Account "+selected+" wirklich abbrechen?")
            .setPositiveButton("Löschen",(dialog,which)->localEdit(key,false,0,2)).setNegativeButton("Zurück",null).show();
    }
    private void editDuration(String key,boolean alt){
        JSONObject st=store.shown();if(st==null){show("Erst bei Firebase anmelden");return;}
        EditText val=new EditText(this);val.setSingleLine(true);val.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        val.setText(String.format(java.util.Locale.GERMANY,"%.2f",TimerModel.duration(st,key,alt)/60d));
        new AlertDialog.Builder(this).setTitle("Dauer "+key+(alt?" (Alt Quick)":"")+" in Minuten")
            .setView(val).setPositiveButton("Speichern",(dialog,which)->{
                try{int seconds=(int)Math.round(Double.parseDouble(val.getText().toString().trim().replace(',','.'))*60);localEdit(key,alt,seconds,3);}catch(Exception e){show("Bitte gültige Minuten eingeben");}
            }).setNegativeButton("Abbrechen",null).setNeutralButton(TimerModel.base(key).equals("q1")&&!alt?"Alt Q Dauer":null,(dialog,which)->editDuration(key,true)).show();
    }
    private void changeMedical(){
        JSONObject st=store.shown();if(st==null){show("Zuerst Firebase synchronisieren");return;}
        EditText entry=new EditText(this);entry.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);entry.setSingleLine(true);entry.setText(String.valueOf(st.optJSONArray("l").optInt(selected-1)));
        new AlertDialog.Builder(this).setTitle("A"+selected+" · Medical Center Level (0–100)")
            .setMessage("Ändert die Dauer zukünftiger Recoveries und deren Cooldowns. Aktive Timer bleiben unverändert.")
            .setView(entry).setPositiveButton("Speichern",(d,w)->{
                try{JSONObject changed=TimerModel.editMedical(store.shown(),selected,Integer.parseInt(entry.getText().toString()),store.now());store.saveDraft(changed);startServiceSafe();refreshLabels();}
                catch(Exception e){show("Medical Level nicht gespeichert: "+e.getMessage());}
            }).setNegativeButton("Abbrechen",null).show();
    }
    private void login(){String address=email.getText().toString().trim(),pass=password.getText().toString();
        if(address.isEmpty()||pass.isEmpty()){show("E-Mail und Passwort eingeben");return;}
        store.setInfo("Firebase-Anmeldung läuft…");refreshLabels();
        loginWorker.execute(()->{
            try{
                new FirebaseGateway(store).login(address,pass);
                runOnUiThread(()->{
                    if(!FirebaseLive.available()){
                        store.active(true);password.setText("");renderLogin();startServiceSafe();
                        show("Angemeldet. Firebase REST-Abgleich ist aktiv (ca. alle 10 Sekunden). Für Echtzeit-Updates kann optional die Android-App bei Firebase registriert werden (siehe Anleitung).");
                        return;
                    }
                    FirebaseLive.auth().signInWithEmailAndPassword(address,pass).addOnCompleteListener(this,task->{
                    if(!task.isSuccessful()){
                        show("Firebase SDK Echtzeit-Anmeldung fehlgeschlagen: "+(task.getException()==null?"Unbekannter Fehler":task.getException().getMessage()));
                        return;
                    }
                    if(FirebaseLive.auth().getCurrentUser()==null||!store.uid().equals(FirebaseLive.auth().getCurrentUser().getUid())){
                        show("Firebase-Nutzer-IDs stimmen nicht überein. Kein Timer wird überschrieben.");
                        return;
                    }
                    store.active(true);password.setText("");renderLogin();startServiceSafe();
                    show("Angemeldet. Deine Windows-Timer werden per Firebase-Echtzeitlistener übernommen. Bitte zuerst ✓ Firebase synchronisiert prüfen.");
                });
                });
            }catch(Exception ex){runOnUiThread(()->show("Firebase: "+ex.getMessage()));}
        });
    }
    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){
        super.onActivityResult(requestCode,resultCode,data);
        if(requestCode!=EXPORT_BACKUP||resultCode!=RESULT_OK||data==null||data.getData()==null)return;
        try{
            JSONObject value=new JSONObject().put("exportedAt",java.time.Instant.now().toString()).put("uid",store.uid())
                .put("confirmed",store.confirmed()).put("pending",store.pending()).put("pendingBase",store.pendingBase()).put("conflicts",store.conflicts());
            try(java.io.OutputStream out=getContentResolver().openOutputStream(data.getData())){
                if(out==null)throw new IllegalStateException("Datei konnte nicht geöffnet werden");
                out.write(value.toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            show("Backup gespeichert. Es enthält deine Timerdaten, aber keine Firebase-Zugangsdaten.");
        }catch(Exception e){show("Backup fehlgeschlagen: "+e.getMessage());}
    }
    private void checkNotificationPermission(){
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},12);
    }
    private void permissionDialog(){
        String info="1. Benachrichtigungen erlauben.\n2. Alarme & Erinnerungen / exakte Alarme erlauben.\n3. Vollbildbenachrichtigungen für SP Timer zulassen.\n4. Batterie: Unbeschränkt für SP Timer auswählen.\n5. 'Bildschirm bei Alarm einschalten' aktivieren.\n\nBei Android 14 gibt es keinen laufenden Zahlen-Countdown in der schmalen Statusleiste. Die Bildschirmvorschau kann durch Android/Sony blockiert werden.";
        new AlertDialog.Builder(this).setTitle("Alarme auf Xperia aktivieren").setMessage(info)
            .setPositiveButton("Exakte Alarme",(d,w)->{
                try{startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).setData(android.net.Uri.parse("package:"+getPackageName())));}catch(Exception e){show(e.getMessage());}
            })
            .setNeutralButton("Vollbild / App-Info",(d,w)->{
                try{Intent i=new Intent(Build.VERSION.SDK_INT>=34?Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT:Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData(android.net.Uri.parse("package:"+getPackageName()));startActivity(i);}catch(Exception e){show(e.getMessage());}
            })
            .setNegativeButton("Schließen",null).show();
    }
}
