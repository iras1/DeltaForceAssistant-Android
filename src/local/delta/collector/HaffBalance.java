package local.delta.collector;

import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.SystemClock;
import java.text.SimpleDateFormat;
import java.util.*;

/** Last observation only. Never used for pricing, spending or task decisions. */
final class HaffBalance {
    final String display;
    final long capturedAt;
    private HaffBalance(String text,long at){display=text;capturedAt=at;}

    private static String key(SharedPreferences profile,String entry){
        return "haff.v1/"+entry+"/"+profile.getInt("pickerOrdinal",0)+"/"+profile.getString("pickerSignature","");
    }
    static HaffBalance latest(SharedPreferences profile,String entry,long now){
        if(entry==null || entry.isEmpty())return null;
        try{
            String value=profile.getString(key(profile,entry),"");
            int split=value.indexOf('/');
            if(split<1)return null;
            long at=Long.parseLong(value.substring(0,split));
            String text=value.substring(split+1);
            return at>0 && at<=now && HaffEvidence.valid(text)
                    ?new HaffBalance(text,at):null;
        }catch(RuntimeException invalid){return null;}
    }
    static String label(SharedPreferences profile,String entry,long now){
        HaffBalance b=latest(profile,entry,now);
        if(b==null)return "哈夫币 · 暂无记录";
        String date=new SimpleDateFormat("MM-dd HH:mm",Locale.CHINA).format(new Date(b.capturedAt));
        return "哈夫币 "+b.display+"  ·  "+date+" 记录";
    }

    private static long amount(String value){
        if(!HaffEvidence.valid(value))return -1;
        char suffix=value.charAt(value.length()-1);
        long scale=suffix=='K'?1000:suffix=='M'?1000000:suffix=='B'?1000000000:1;
        try{
            String digits=scale==1?value:value.substring(0,value.length()-1);
            return Math.multiplyExact(Long.parseLong(digits.replace(",","")),scale);
        }catch(ArithmeticException | NumberFormatException invalid){return -1;}
    }
    String change(SharedPreferences p,String entry){
        long previous=p.getLong(key(p,entry)+"/previous",-1),now=amount(display);
        if(previous<0 || now<0 || previous==now)return "";
        return signed(now-previous);
    }
    static String signed(long value){
        if(value==0)return "0";
        long delta=Math.abs(value);
        return (value>0?"+":"−")+(delta>=100000000?String.format(Locale.CHINA,"%.2f亿",delta/1e8):
                delta>=10000?String.format(Locale.CHINA,"%,.1f万",delta/1e4):String.format(Locale.CHINA,"%,d",delta));
    }
    static final class Observer {
        private final SharedPreferences profile;
        private final String slot;
        private final HaffEvidence evidence=new HaffEvidence();
        private final int[] pixels=new int[HaffEvidence.W*HaffEvidence.H];
        private long seen=-1,next;
        void afterPurchase(){next=0;evidence.reset();}
        private int height=12;
        Observer(SharedPreferences profile,String entry){
            this.profile=profile;
            slot=entry==null || entry.isEmpty()?null:key(profile,entry);
        }
        boolean sample(Bitmap frame,LineReader reader,long id,long at)throws InterruptedException{
            if(slot==null || id<=seen || at<next)return false;
            next=at+180;
            seen=id;
            try{

                int start=frame.getWidth()-HaffEvidence.W;
                frame.getPixels(pixels,0,HaffEvidence.W,start,0,HaffEvidence.W,HaffEvidence.H);
                String text=evidence.detect(pixels,(x,y,w,h)->{
                    height=height==12?14:12;
                    return reader.read(frame,start+x,y+h/2-height,w,2*height);
                });
                long now=SystemClock.elapsedRealtime();
                if(evidence.confirm(id,at,now,text)){
                    next=now+10000;
                    long capture=System.currentTimeMillis()-(now-at);
                    String old=profile.getString(slot,"");
                    long before=amount(old.substring(old.indexOf('/')+1)),nowAmount=amount(text);
                    SharedPreferences.Editor edit=profile.edit().putString(slot,capture+"/"+text);
                    if(before>=0 && nowAmount>=0 && before!=nowAmount)edit.putLong(slot+"/previous",before);
                    edit.apply();
                    return true;
                }
            }catch(InterruptedException stop){throw stop;}
            catch(Exception unavailable){evidence.confirm(id,at,SystemClock.elapsedRealtime(),null);}
            return false;
        }
    }
}
