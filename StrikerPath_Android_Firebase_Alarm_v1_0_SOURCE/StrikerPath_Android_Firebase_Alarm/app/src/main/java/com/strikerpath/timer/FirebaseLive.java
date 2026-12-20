package com.strikerpath.timer;

import android.content.Context;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.FirebaseFirestore;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import org.json.JSONArray;
import org.json.JSONObject;

/** Optional Android SDK realtime listener, requires registered Firebase Android app config.
 * Without google-services.json the working Firebase REST sync remains available. */
public final class FirebaseLive {
    private FirebaseLive(){}
    private static boolean ready=false;
    private static boolean checked=false;
    public static synchronized boolean init(Context context){
        if(checked)return ready;
        checked=true;
        try{
            // App package com.strikerpath.timer must be registered under Firebase project timer-f75ba.
            // Copy downloaded google-services.json to app/src/main/assets before building.
            String raw;
            try(InputStream in=context.getAssets().open("google-services.json");ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1)out.write(b,0,n);raw=out.toString("UTF-8");
            }
            JSONObject settings=new JSONObject(raw),project=settings.getJSONObject("project_info");
            JSONArray clients=settings.getJSONArray("client");JSONObject chosen=null;
            for(int i=0;i<clients.length();i++){
                JSONObject candidate=clients.getJSONObject(i);
                JSONObject android=candidate.getJSONObject("client_info").optJSONObject("android_client_info");
                if(android!=null&&"com.strikerpath.timer".equals(android.optString("package_name"))){chosen=candidate;break;}
            }
            if(chosen==null)throw new IllegalArgumentException("Firebase Android package stimmt nicht überein");
            String appId=chosen.getJSONObject("client_info").getString("mobilesdk_app_id");
            if(!appId.contains(":android:"))throw new IllegalArgumentException("Android-App-ID fehlt");
            String key=chosen.getJSONArray("api_key").getJSONObject(0).getString("current_key");
            FirebaseOptions options=new FirebaseOptions.Builder().setApplicationId(appId).setApiKey(key)
                    .setProjectId(project.getString("project_id")).build();
            if(FirebaseApp.getApps(context.getApplicationContext()).isEmpty())FirebaseApp.initializeApp(context.getApplicationContext(),options);
            ready=true;
        }catch(Exception e){ready=false;}
        return ready;
    }
    public static boolean available(){return ready;}
    public static FirebaseAuth auth(){return FirebaseAuth.getInstance();}
    public static FirebaseFirestore db(){return FirebaseFirestore.getInstance();}
}
