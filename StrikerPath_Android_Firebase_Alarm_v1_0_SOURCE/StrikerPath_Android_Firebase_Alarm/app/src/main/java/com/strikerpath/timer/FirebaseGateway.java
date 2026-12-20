package com.strikerpath.timer;

import android.os.SystemClock;
import org.json.JSONObject;
import org.json.JSONArray;
import java.io.ByteArrayOutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

/** Firebase Authentication + Firestore REST, with optimistic concurrency control. */
public class FirebaseGateway {
    private static final String API_KEY="AIzaSyA8Wh-BLM6EzQtmlRxXlL7QhRT2sapH018";
    private static final String PROJECT="timer-f75ba";
    private static final String ROOT="https://firestore.googleapis.com/v1/projects/"+PROJECT+"/databases/(default)/documents";
    private final LocalStore store;
    private String bearer="";
    private long expireAt=0;
    public FirebaseGateway(LocalStore store){this.store=store;}
    public static class Snapshot {
        public JSONObject value;
        public String updateTime;
        public Snapshot(JSONObject v,String t){value=v;updateTime=t;}
    }
    public static class Conflict extends Exception {public Conflict(){super("Firestore wurde während des Schreibens geändert; erneuter Abgleich nötig.");}}
    private static class Response {final int code;final String body;Response(int c,String b){code=c;body=b;}}
    private static Response http(String url,String method,JSONObject payload,String jwt) throws Exception {
        HttpURLConnection conn=(HttpURLConnection)new URL(url).openConnection();
        conn.setConnectTimeout(12000);conn.setReadTimeout(12000);conn.setRequestMethod(method);conn.setRequestProperty("Accept","application/json");
        if(jwt!=null&&!jwt.isEmpty())conn.setRequestProperty("Authorization","Bearer "+jwt);
        if(payload!=null){conn.setDoOutput(true);conn.setRequestProperty("Content-Type","application/json; charset=utf-8");byte[] bytes=payload.toString().getBytes(StandardCharsets.UTF_8);try(java.io.OutputStream stream=conn.getOutputStream()){stream.write(bytes);}}
        int status=conn.getResponseCode();java.io.InputStream stream=status>=400?conn.getErrorStream():conn.getInputStream();
        String text="";if(stream!=null)try(java.io.InputStream in=stream;ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[4096];int r;while((r=in.read(buf))!=-1){out.write(buf,0,r);if(out.size()>80000)throw new IllegalStateException("Firebase-Antwort zu groß");}text=out.toString("UTF-8");
        }finally{conn.disconnect();}
        return new Response(status,text);
    }
    public synchronized void login(String email,String password) throws Exception {
        JSONObject input=new JSONObject().put("email",email).put("password",password).put("returnSecureToken",true);
        Response r=http("https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key="+API_KEY,"POST",input,null);
        if(r.code!=200)throw new Exception("Firebase-Anmeldung fehlgeschlagen (HTTP "+r.code+"). Prüfe E-Mail und Passwort.");
        JSONObject data=new JSONObject(r.body);String uid=data.getString("localId");
        if(!store.uid().isEmpty()&&!store.uid().equals(uid)&&store.hasPending())throw new Exception("Andere Firebase-ID! Alte Offline-Änderungen erst synchronisieren, bevor du den Benutzer wechselst.");
        store.saveRefreshToken(data.getString("refreshToken"));store.saveUser(uid,email);bearer=data.getString("idToken");expireAt=System.currentTimeMillis()+Long.parseLong(data.optString("expiresIn","3600"))*1000-90000;
    }
    private synchronized String auth() throws Exception {
        if(!bearer.isEmpty()&&System.currentTimeMillis()<expireAt)return bearer;
        String refresh=store.refreshToken();if(refresh.isEmpty())throw new Exception("Bitte in der App bei Firebase anmelden.");
        // Secure Token REST endpoint is form-encoded. Build the body without putting tokens in URLs.
        HttpURLConnection c=(HttpURLConnection)new URL("https://securetoken.googleapis.com/v1/token?key="+API_KEY).openConnection();
        c.setRequestMethod("POST");c.setDoOutput(true);c.setConnectTimeout(12000);c.setReadTimeout(12000);c.setRequestProperty("Content-Type","application/x-www-form-urlencoded");
        byte[] raw=("grant_type=refresh_token&refresh_token="+URLEncoder.encode(refresh,"UTF-8")).getBytes(StandardCharsets.UTF_8);
        try(java.io.OutputStream out=c.getOutputStream()){out.write(raw);}
        int code=c.getResponseCode();if(code!=200){c.disconnect();throw new Exception("Firebase-Sitzung abgelaufen (HTTP "+code+"). Bitte neu anmelden.");}
        String data;try(java.io.InputStream input=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[1024];int n;while((n=input.read(b))!=-1)out.write(b,0,n);data=out.toString("UTF-8");}finally{c.disconnect();}
        JSONObject js=new JSONObject(data);if(!js.optString("user_id").equals(store.uid()))throw new Exception("Firebase-Nutzer-ID stimmt nicht überein");
        bearer=js.getString("id_token");expireAt=System.currentTimeMillis()+Long.parseLong(js.optString("expires_in","3600"))*1000-90000;
        store.saveRefreshToken(js.getString("refresh_token"));return bearer;
    }
    private String docName(){return "projects/"+PROJECT+"/databases/(default)/documents/users/"+store.uid()+"/sync/state";}
    public synchronized Snapshot read() throws Exception {
        String jwt=auth();
        long midWall=System.currentTimeMillis(),startElapsed=SystemClock.elapsedRealtime();
        JSONObject request=new JSONObject().put("documents",new JSONArray().put(docName()));
        Response r=http(ROOT+":batchGet","POST",request,jwt);
        long elapsed=SystemClock.elapsedRealtime()-startElapsed;
        if(r.code!=200)throw new Exception("Firestore Lesen HTTP "+r.code+": "+r.body.substring(0,Math.min(130,r.body.length())));
        // Single-document batchGet responses are JSON or newline-delimited JSON.
        String data=r.body.trim();JSONObject obj;
        if(data.startsWith("[")){JSONArray a=new JSONArray(data);obj=a.getJSONObject(a.length()-1);}
        else if(data.startsWith("{"))obj=new JSONObject(data);
        else throw new Exception("Firestore: leere Serverantwort");
        String rt=obj.optString("readTime","");
        if(!rt.isEmpty()&&elapsed<8000){try{long serverEpoch=Instant.parse(rt).toEpochMilli();long candidate=serverEpoch-(midWall+elapsed/2);
            if(Math.abs(candidate)<86400000)store.offset(candidate);
        }catch(Exception ignored){}}
        JSONObject found=obj.optJSONObject("found");if(found==null)throw new Exception("Firebase-Timerdaten fehlen. Windows muss die bestehende Datenbank zunächst initialisieren.");
        JSONObject fields=found.optJSONObject("fields");if(fields==null)throw new Exception("Firestore-Dokument enthält keine Timerfelder");
        String wire=fields.getJSONObject("payload").getString("stringValue");
        return new Snapshot(TimerModel.decode(wire),found.getString("updateTime"));
    }
    public synchronized void write(JSONObject state,String updateTime) throws Exception {
        if(updateTime==null||updateTime.isEmpty())throw new Exception("Keine geprüfte Firestore-Version: Schreiben gesperrt.");
        JSONObject payload=new JSONObject().put("fields",new JSONObject()
            .put("payload",new JSONObject().put("stringValue",TimerModel.encode(state)))
            .put("event_id",new JSONObject().put("stringValue",state.optString("e"))));
        String url=ROOT+"/users/"+store.uid()+"/sync/state?currentDocument.updateTime="+URLEncoder.encode(updateTime,"UTF-8");
        Response response=http(url,"PATCH",payload,auth());
        if(response.code==409||response.code==412||response.code==400&&response.body.contains("FAILED_PRECONDITION"))throw new Conflict();
        if(response.code!=200)throw new Exception("Firestore Schreiben HTTP "+response.code+": "+response.body.substring(0,Math.min(120,response.body.length())));
    }
}
