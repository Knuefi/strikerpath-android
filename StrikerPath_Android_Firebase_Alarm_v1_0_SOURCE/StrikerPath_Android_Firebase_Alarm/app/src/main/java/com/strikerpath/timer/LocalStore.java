package com.strikerpath.timer;

import android.content.Context;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONObject;

/** Private local cache and durable offline queue; never writes credentials to app source files. */
public class LocalStore {
    private static final String MASTER="strikerpath.firebase.auth.v1";
    private final SharedPreferences p;
    private final long anchoredElapsed;
    private final long anchoredWall;
    public LocalStore(Context context){
        p=context.getApplicationContext().getSharedPreferences("strikerpath_timer_v1",Context.MODE_PRIVATE);
        anchoredElapsed=SystemClock.elapsedRealtime();anchoredWall=System.currentTimeMillis();
        // If the user previously turned off sound in Android's old SP Timer channel,
        // retain that preference rather than unexpectedly playing sound after upgrade.
        if(!p.contains("alarmSound"))try{
            NotificationManager nm=(NotificationManager)context.getSystemService(Context.NOTIFICATION_SERVICE);
            NotificationChannel old=nm==null?null:nm.getNotificationChannel("sp_alarm_v1");
            if(old!=null)p.edit().putBoolean("alarmSound",old.getSound()!=null).commit();
        }catch(Exception ignored){}
    }
    public synchronized long now(){return anchoredWall+(SystemClock.elapsedRealtime()-anchoredElapsed)+p.getLong("clockOffset",0);}
    public synchronized void offset(long candidate){long old=p.getLong("clockOffset",0);p.edit().putLong("clockOffset",Math.abs(old-candidate)>2000?candidate:(old*3+candidate)/4).commit();}
    public synchronized long offset(){return p.getLong("clockOffset",0);}
    public synchronized String uid(){return p.getString("uid","");}
    public synchronized String email(){return p.getString("email","");}
    public synchronized void saveUser(String uid,String email){
        if(!uid.equals(uid())){
            if(hasPending())throw new IllegalStateException("Anderer Firebase-User: erst Offline-Änderungen sichern und synchronisieren.");
            // Never reuse another user's cached timer state with a different login.
            p.edit().remove("confirmed").remove("pendingBase").remove("latch").remove("latchEnd").remove("latchStart").commit();
        }
        p.edit().putString("uid",uid).putString("email",email).commit();
    }
    public synchronized JSONObject confirmed(){return json(p.getString("confirmed",""));}
    public synchronized JSONObject pending(){return json(p.getString("pending",""));}
    public synchronized JSONObject pendingBase(){return json(p.getString("pendingBase",""));}
    private JSONObject json(String str){try{return str==null||str.isEmpty()?null:new JSONObject(str);}catch(Exception e){return null;}}
    public synchronized JSONObject shown(){JSONObject pend=pending();return pend==null?confirmed():pend;}
    public synchronized boolean hasPending(){return pending()!=null;}
    public synchronized void saveRemote(JSONObject data){
        if(hasPending())return;
        p.edit().putString("confirmed",data.toString()).putLong("syncedAt",System.currentTimeMillis()).commit();
    }
    public synchronized void saveDraft(JSONObject data){
        if(confirmed()==null)throw new IllegalStateException("Vor der ersten Änderung ist ein erfolgreicher Firebase-Abgleich nötig.");
        SharedPreferences.Editor ed=p.edit();
        if(!hasPending())ed.putString("pendingBase",confirmed().toString());
        if(!ed.putString("pending",data.toString()).commit())throw new IllegalStateException("Lokale Speicherung fehlgeschlagen");
    }
    public synchronized void finishSync(JSONObject data){
        if(!p.edit().putString("confirmed",data.toString()).remove("pending").remove("pendingBase").putLong("syncedAt",System.currentTimeMillis()).commit())throw new IllegalStateException("Synchronisation lokal nicht sicher gespeichert");
    }
    public synchronized void backupConflict(JSONObject base,JSONObject local,JSONObject remote,String desc){
        // Do not upload or discard conflict backup; available from app-private shared preferences.
        try{p.edit().putString("conflict_backup",new JSONObject().put("description",desc).put("base",base).put("local",local).put("remote",remote).toString()).commit();}catch(Exception ignored){}
    }
    public synchronized String conflicts(){JSONObject d=json(p.getString("conflict_backup",""));return d==null?"":d.optString("description","");}
    public synchronized void setInfo(String s){p.edit().putString("status",s).apply();}
    public synchronized String info(){return p.getString("status","Nicht synchronisiert");}
    public synchronized long lastSynced(){return p.getLong("syncedAt",0);}
    public synchronized String latch(){return p.getString("latch","");}
    public synchronized long latchEnd(){return p.getLong("latchEnd",0);}
    public synchronized long latchStart(){return p.getLong("latchStart",0);}
    public synchronized void setLatch(String k,long start,long end){p.edit().putString("latch",k).putLong("latchStart",start).putLong("latchEnd",end).commit();}
    public synchronized void clearLatch(){p.edit().remove("latch").remove("latchStart").remove("latchEnd").commit();}
    public synchronized void refreshLatch(JSONObject state){
        if(state==null)return;
        String key=latch();long end=latchEnd();
        if(key.isEmpty())return;
        int a=TimerModel.account(key);
        for(String k:TimerModel.SLOTS){if(TimerModel.account(k)!=a)continue;org.json.JSONArray row=TimerModel.slot(state,k);
            if(row!=null && TimerModel.numeric(row,1)>end){clearLatch();return;}}
    }
    public synchronized boolean enableWarning(){return p.getBoolean("early",true);}
    public synchronized boolean enableFinish(){return p.getBoolean("finish",true);}
    // Sound and vibration are app-level independent preferences. Channel sound is never
    // used as a proxy for vibration (Android may silence both in its system settings).
    public synchronized boolean enableSound(){return p.getBoolean("alarmSound",true);}
    public synchronized boolean enableVibration(){return p.getBoolean("alarmVibrate",true);}
    public synchronized void configureAlertOutput(boolean sound,boolean vibration){
        p.edit().putBoolean("alarmSound",sound).putBoolean("alarmVibrate",vibration).commit();
    }
    // Opt-in: displaying a lockscreen preview is separate from the audible warning.
    public synchronized boolean enableScreenWake(){return p.getBoolean("screenWake60",false);}
    public synchronized void configureScreenWake(boolean yes){p.edit().putBoolean("screenWake60",yes).commit();}
    public synchronized void configureAlarms(boolean early,boolean finish){p.edit().putBoolean("early",early).putBoolean("finish",finish).commit();}
    public synchronized boolean active(){return p.getBoolean("active",false);}
    public synchronized void active(boolean yes){p.edit().putBoolean("active",yes).commit();}
    public synchronized String refreshToken(){return decrypt(p.getString("refreshAuth",""));}
    public synchronized void saveRefreshToken(String refresh){p.edit().putString("refreshAuth",encrypt(refresh)).commit();}
    public synchronized void clearCredentials(){p.edit().remove("refreshAuth").remove("uid").remove("email").putBoolean("active",false).commit();}
    private SecretKey master() throws Exception {
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(ks.containsAlias(MASTER))return ((KeyStore.SecretKeyEntry)ks.getEntry(MASTER,null)).getSecretKey();
        KeyGenerator kg=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        kg.init(new KeyGenParameterSpec.Builder(MASTER,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
        return kg.generateKey();
    }
    private String encrypt(String value){
        try{Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,master());byte[] iv=c.getIV(),body=c.doFinal(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return Base64.encodeToString(iv,Base64.NO_WRAP)+"."+Base64.encodeToString(body,Base64.NO_WRAP);
        }catch(Exception e){throw new IllegalStateException("Sicheres Token-Speichern nicht möglich",e);}
    }
    private String decrypt(String value){
        if(value==null||value.isEmpty())return "";
        try{String[] parts=value.split("\\.");if(parts.length!=2)return "";Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,master(),new GCMParameterSpec(128,Base64.decode(parts[0],Base64.NO_WRAP)));
            return new String(c.doFinal(Base64.decode(parts[1],Base64.NO_WRAP)),java.nio.charset.StandardCharsets.UTF_8);
        }catch(Exception e){return "";}
    }
}
