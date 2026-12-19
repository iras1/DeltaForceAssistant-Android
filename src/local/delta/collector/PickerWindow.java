package local.delta.collector;

import java.util.regex.*;

/** Only geometry and screen state. A window title or owner is never required. */
final class PickerWindow {
    private static final Pattern SIZE=Pattern.compile("\\bcur=(\\d+)x(\\d+)\\b");
    final int w,h;
    private PickerWindow(int w,int h){this.w=w;this.h=h;}
    static String block(String dump,String id){
        for(String b:dump.split("Display: mDisplayId="))
            if(b.startsWith(id)&&b.length()>id.length()&&Character.isWhitespace(b.charAt(id.length())))return b;
        return "";
    }
    static PickerWindow read(String dump,String id){
        String block=block(dump,id);
        if(block.contains("isKeyguardShowing=true")||block.contains("mImeShowing=true")
                ||block.contains("mAwake=false"))return null;
        boolean primary="0".equals(id);
        Matcher size=SIZE.matcher(block);
        // Primary capture reports its own dimensions. Virtual surfaces have fixed geometry.
        int w=primary?0:1280,h=primary?0:720;
        if(size.find()){
            w=Integer.parseInt(size.group(1));h=Integer.parseInt(size.group(2));
            if(!primary&&(w!=1280||h!=720))return null;
        }
        return new PickerWindow(w,h);
    }
    boolean accepts(int[] hit,int index){
        return hit!=null&&hit.length==6&&PickerEvidence.valid(hit,w==0?hit[2]:w,h==0?hit[3]:h,index);
    }
}
