package com.strikerpath.timer;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;
import java.util.ArrayList;
import java.util.List;

/** Exact SPREM4 v1 format from StrikerPath Windows/PWA. Never rewrites unknown wire fields. */
public final class TimerModel {
    private TimerModel() {}
    public static final String[] BASE = {"q1","r1","r2","r3","r4","r5","b1","b2"};
    public static final String[] FIELDS = {"start_ms","due","end_due","duration","buffer","cooldown_due","cooldown_length","ready_notice_at","ready_notice_session_ms","ready_notice_quick_ms","cooldown_alert_at","boost_alert_at"};
    public static final String[] SLOTS = new String[24];
    public static final String[] CDS = new String[15];
    static { int s=0,c=0; for(int a=1;a<=3;a++)for(String b:BASE){String k=key(b,a);SLOTS[s++]=k;if(b.startsWith("r"))CDS[c++]=k;} }
    public static String key(String b,int a){return a==1?b:b+"_a"+a;}
    public static int account(String key){return key.endsWith("_a3")?3:key.endsWith("_a2")?2:1;}
    public static String base(String key){return key.replaceAll("_a[23]$", "");}
    public static boolean validKey(String key){for(String k:SLOTS)if(k.equals(key))return true;return false;}
    public static JSONObject copy(JSONObject src){try{return new JSONObject(src.toString());}catch(Exception e){throw new IllegalArgumentException(e);} }
    public static JSONObject decode(String text) throws JSONException {
        if(text==null||!text.startsWith("SPREM4|"))throw new JSONException("Nicht unterstütztes Timerformat. Nur SPREM4 erlaubt.");
        try{
            String token=text.substring(7).replace('-','+').replace('_','/');
            String json=new String(Base64.getDecoder().decode(token),StandardCharsets.UTF_8);
            JSONObject v=new JSONObject(json);
            if(v.optInt("v")!=1||v.optJSONArray("p")==null||v.optJSONArray("p").length()!=24||
               v.optJSONArray("c")==null||v.optJSONArray("c").length()!=15||v.optJSONArray("s")==null||
               v.optJSONArray("z")==null||v.optJSONArray("z").length()!=3||v.optJSONArray("l")==null||v.optJSONArray("l").length()!=3)
                throw new JSONException("SPREM4-Felder fehlen");
            for(int i=0;i<v.getJSONArray("s").length();i++){
                JSONArray row=v.getJSONArray("s").getJSONArray(i);
                if(row.length()<5||!validKey(row.getString(0)))throw new JSONException("Timer-Slot ungültig");
            }
            return v;
        }catch(IllegalArgumentException ex){throw new JSONException("SPREM4 Base64 beschädigt: "+ex.getMessage());}
    }
    public static String encode(JSONObject v){
        byte[] raw=v.toString().getBytes(StandardCharsets.UTF_8);
        String encoded="SPREM4|"+Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        if(encoded.length()>4096)throw new IllegalStateException("Synchronisationszustand zu groß (4096-Zeichen-Grenze). Keine Änderung übertragen.");
        return encoded;
    }
    public static JSONObject freshEvent(JSONObject orig,long epochMs){
        JSONObject v=copy(orig);
        try{v.put("r",Math.max(v.optLong("r",0)+1,epochMs));v.put("e",UUID.randomUUID().toString().replace("-","").substring(0,12));v.put("x",2);}catch(JSONException ex){throw new IllegalStateException(ex);}
        return v;
    }
    public static int slotIndex(String key){for(int i=0;i<SLOTS.length;i++)if(SLOTS[i].equals(key))return i;return -1;}
    public static int cdIndex(String key){for(int i=0;i<CDS.length;i++)if(CDS[i].equals(key))return i;return -1;}
    public static int duration(JSONObject state,String key,boolean alt){
        int idx=slotIndex(key);if(idx<0)throw new IllegalArgumentException(key);
        if(alt&&base(key).equals("q1"))return state.optJSONArray("z").optInt(account(key)-1);
        return state.optJSONArray("p").optInt(idx);
    }
    public static long numeric(JSONArray array,int index){
        if(array==null||index<0||index>=array.length()||array.isNull(index))return 0;
        return Math.round(array.optDouble(index,0));
    }
    public static double number(JSONArray array,int index){return array!=null&&index<array.length()&&!array.isNull(index)?array.optDouble(index,0):0;}
    public static JSONArray slot(JSONObject state,String key){
        JSONArray rows=state.optJSONArray("s");if(rows==null)return null;
        for(int i=0;i<rows.length();i++){JSONArray r=rows.optJSONArray(i);if(r!=null&&key.equals(r.optString(0)))return r;}return null;
    }
    public static JSONObject replaceSlot(JSONObject state,String key,JSONArray target){
        JSONObject out=copy(state);JSONArray rows=out.optJSONArray("s");JSONArray updated=new JSONArray();
        for(int i=0;i<rows.length();i++){JSONArray r=rows.optJSONArray(i);if(r!=null&&!key.equals(r.optString(0)))updated.put(r);}
        if(target!=null)updated.put(target);
        try{out.put("s",updated);}catch(JSONException ex){throw new IllegalStateException(ex);}return out;
    }
    public static JSONObject start(JSONObject state,String key,boolean alt,long nowMs){
        int seconds=duration(state,key,alt), buffer=state.optInt("b",-20);
        if(seconds<10||seconds>259170||seconds+buffer<10)throw new IllegalArgumentException("Ungültige Timerdauer oder Vorwarnung");
        long startSec=nowMs/1000;JSONArray row=new JSONArray();
        row.put(key);row.put(nowMs);row.put(startSec+seconds+buffer);row.put(startSec+seconds);row.put(seconds);row.put(buffer);
        if(base(key).startsWith("r")){
            int cd=state.optJSONArray("c").optInt(cdIndex(key));row.put(startSec+cd);row.put(cd);
        }
        JSONObject out=replaceSlot(state,key,row);
        return freshEvent(retarget(out,nowMs),nowMs);
    }
    public static JSONObject cancel(JSONObject state,String key,long nowMs){
        return freshEvent(retarget(replaceSlot(state,key,null),nowMs),nowMs);
    }
    public static JSONObject editDuration(JSONObject state,String key,boolean alt,int seconds,long nowMs){
        if(seconds<10||seconds>259170)throw new IllegalArgumentException("10 Sekunden bis maximal 3 Tage");
        JSONObject out=copy(state);JSONArray arr=out.optJSONArray(alt?"z":"p");int index=alt?account(key)-1:slotIndex(key);
        try{arr.put(index,seconds);}catch(JSONException ex){throw new IllegalStateException(ex);}
        return freshEvent(out,nowMs);
    }
    public static JSONObject editMedical(JSONObject state,int account,int level,long nowMs){
        if(level<0||level>100)throw new IllegalArgumentException("Medical-Level 0 bis 100");
        JSONObject out=copy(state);try{out.getJSONArray("l").put(account-1,level);}catch(JSONException e){throw new IllegalStateException(e);}
        int[] duration={20,35,45,75,420},cd={240,480,480,720,1440};
        for(int i=0;i<5;i++){
            String k=key("r"+(i+1),account);
            try{out.getJSONArray("p").put(slotIndex(k),((duration[i]*(1000-8*level)+500)/1000)*60);
                out.getJSONArray("c").put(cdIndex(k),((cd[i]*(1000-8*level)+500)/1000)*60);
            }catch(JSONException e){throw new IllegalStateException(e);}
        }
        return freshEvent(out,nowMs);
    }
    private static JSONArray set(JSONArray row,int idx,Object value){
        JSONArray out=new JSONArray();for(int i=0;i<Math.max(row.length(),idx+1);i++)out.put(i==idx?value:(i<row.length()?row.opt(i):JSONObject.NULL));return out;
    }
    public static JSONObject retarget(JSONObject state,long nowMs){
        // Replicates reminder_core.retarget_ready_alerts for paired cooldown/booster notices.
        JSONObject out=copy(state);JSONArray rows=out.optJSONArray("s");JSONArray updated=new JSONArray();long now=nowMs/1000;
        for(int i=0;i<rows.length();i++){
            JSONArray row=rows.optJSONArray(i);if(row==null)continue;String k=row.optString(0),b=base(k);
            if(!(b.startsWith("r")||b.startsWith("b"))){updated.put(row);continue;}
            long ready=b.startsWith("r")?numeric(row,6):numeric(row,3);
            long oldNotice=numeric(row,8);
            if(oldNotice>0&&oldNotice<=now){updated.put(row);continue;}
            JSONArray active=null;
            for(int j=0;j<rows.length();j++){
                JSONArray candidate=rows.optJSONArray(j);if(candidate==null)continue;
                String candidateKey=candidate.optString(0),cb=base(candidateKey);
                if(account(candidateKey)!=account(k)||!(cb.equals("q1")||cb.startsWith("r")))continue;
                if(number(candidate,1)/1000d<=now&&numeric(candidate,3)>now && (active==null||number(candidate,1)>number(active,1)))active=candidate;
            }
            long newNotice=active==null?0:(numeric(active,2)>now+10?numeric(active,2):numeric(active,3));
            row=set(row,8,(active!=null&&newNotice>now+10&&ready<=numeric(active,3))?newNotice:JSONObject.NULL);
            row=set(row,9,(active!=null&&newNotice>now+10&&ready<=numeric(active,3))?numeric(active,1):JSONObject.NULL);
            row=set(row,10,JSONObject.NULL);
            updated.put(row);
        }
        try{out.put("s",updated);}catch(JSONException e){throw new IllegalStateException(e);}return out;
    }
    public static JSONObject merge(JSONObject base,JSONObject local,JSONObject remote,List<String> conflicts,long nowMs){
        JSONObject merged=copy(remote);
        String[] maps={"s","p","c","z","l"};
        for(String field:maps){
            JSONArray b=base.optJSONArray(field),l=local.optJSONArray(field),r=remote.optJSONArray(field);
            if(field.equals("s")){
                for(String key:SLOTS){JSONArray was=slot(base,key),mine=slot(local,key),theirs=slot(remote,key);
                    if(equal(was,mine))continue;
                    if(!equal(was,theirs)&&!equal(mine,theirs))conflicts.add("Timer "+key);
                    merged=replaceSlot(merged,key,mine);
                }
            } else {
                JSONArray edited=cloneArray(r);
                for(int i=0;i<r.length();i++){
                    Object was=b.opt(i),mine=l.opt(i),theirs=r.opt(i);
                    if(equal(was,mine))continue;
                    if(!equal(was,theirs)&&!equal(mine,theirs))conflicts.add(field+"["+i+"]");
                    try{edited.put(i,mine);}catch(JSONException ex){throw new IllegalStateException(ex);}
                }
                try{merged.put(field,edited);}catch(JSONException ex){throw new IllegalStateException(ex);}
            }
        }
        if(base.optInt("b")!=local.optInt("b")){
            if(remote.optInt("b")!=base.optInt("b")&&remote.optInt("b")!=local.optInt("b"))conflicts.add("Vorwarnung");
            try{merged.put("b",local.optInt("b"));}catch(JSONException e){throw new IllegalStateException(e);}
        }
        JSONArray d=new JSONArray();for(JSONArray arr:new JSONArray[]{remote.optJSONArray("d"),local.optJSONArray("d")})if(arr!=null)for(int j=0;j<arr.length();j++)if(!contains(d,arr.optString(j)))d.put(arr.opt(j));
        try{if(d.length()>0)merged.put("d",d);}catch(JSONException e){throw new IllegalStateException(e);}
        return freshEvent(retarget(merged,nowMs),nowMs);
    }
    public static boolean equal(Object a,Object b){
        if(a==b)return true;if(a==null||b==null)return false;
        return a.toString().equals(b.toString());
    }
    private static boolean contains(JSONArray array,String value){for(int i=0;i<array.length();i++)if(value.equals(array.optString(i)))return true;return false;}
    private static JSONArray cloneArray(JSONArray value){try{return new JSONArray(value.toString());}catch(Exception e){throw new IllegalArgumentException(e);}}
    public static class Next {
        public String key;public long endMs;public long startMs;
        public Next(String k,long end,long start){key=k;endMs=end;startMs=start;}
    }
    public static Next nearest(JSONObject state,long nowMs){
        Next best=null;
        if(state==null)return null;
        JSONArray rows=state.optJSONArray("s");
        if(rows==null)return null;
        for(int i=0;i<rows.length();i++){
            JSONArray row=rows.optJSONArray(i);if(row==null)continue;
            long start=numeric(row,1),end=numeric(row,3)*1000;
            if(start<=0||end<=nowMs||start>nowMs||!validKey(row.optString(0)))continue;
            if(best==null||end<best.endMs)best=new Next(row.optString(0),end,start);
        }
        return best;
    }
    public static String clock(long seconds){seconds=Math.max(0,seconds);return String.format(java.util.Locale.GERMANY,"%02d:%02d:%02d",seconds/3600,(seconds/60)%60,seconds%60);}
    public static long remaining(long endMs,long nowMs){return Math.max(0,(endMs-nowMs+999)/1000);}
}
