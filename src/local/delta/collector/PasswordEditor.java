package local.delta.collector;

import android.app.UiAutomation;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.accessibility.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class PasswordEditor {
    private AccessibilityNodeInfo field,done;
    private boolean conflict;
    private void scan(AccessibilityNodeInfo n,int depth){
        if(n==null || depth>12 || !n.isVisibleToUser() || !n.isEnabled())return;
        if(n.isPassword() && n.isEditable() && n.isFocused()){
            if(field!=null)conflict=true;
            field=n;
        }else if(n.isClickable() && "android.widget.Button".contentEquals(n.getClassName()==null?"":n.getClassName())
                && ("确认".equals(String.valueOf(n.getText())) || "完成".equals(String.valueOf(n.getText())))){
            if(done!=null)conflict=true;
            done=n;
        }
        for(int i=0;i<n.getChildCount();i++)scan(n.getChild(i),depth+1);
    }
    private boolean locate(UiAutomation ui,int id){
        field=done=null;conflict=false;
        List<AccessibilityWindowInfo> list=ui.getWindowsOnAllDisplays().get(id);
        if(list!=null)for(AccessibilityWindowInfo w:list)
            if(w.getDisplayId()==id && w.getType()==AccessibilityWindowInfo.TYPE_APPLICATION)
                scan(w.getRoot(),0); // A virtual window can lack global focus while its editor holds input focus.
        return !conflict && field!=null && done!=null && field.getWindowId()==done.getWindowId();
    }
    boolean fill(UiAutomation ui,int id,byte[] data)throws Exception{
        long until=SystemClock.elapsedRealtime()+10_000;
        do{
            SystemClock.sleep(140);
            if(!locate(ui,id))continue;
            if(!field.refresh() || !field.isFocused() || !field.isPassword())continue;
            if(!field.isShowingHintText() && field.getText()!=null && field.getText().length()!=0)return false;
            CharBuffer chars=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data));
            Bundle b=new Bundle();
            try{
                int size=chars.remaining();
                if(size==0)return false;
                b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,chars);
                if(!field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,b))return false;
                // Poll the result only. Never submit a second write or button action.
                long verifyUntil=SystemClock.elapsedRealtime()+5000;
                do{
                    SystemClock.sleep(140);
                    if(!field.refresh() || !field.isPassword() || !field.isFocused() || field.isShowingHintText()
                        || field.getText()==null || field.getText().length()!=size || !done.refresh()
                        || !done.isEnabled() || !done.isVisibleToUser())continue;
                    return done.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                }while(SystemClock.elapsedRealtime()<verifyUntil);
                return false;
            }finally{
                b.clear();
                if(chars.hasArray())Arrays.fill(chars.array(),(char)0);
            }
        }while(SystemClock.elapsedRealtime()<until);
        return false;
    }
}
