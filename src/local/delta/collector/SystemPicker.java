package local.delta.collector;

import android.app.UiAutomation;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.graphics.Rect;
import android.os.*;
import android.view.accessibility.*;
import java.util.*;
import java.util.regex.*;

/** Display-scoped content matching. The legacy focus parser is diagnostic only. */
final class SystemPicker implements AutoCloseable {
    private static final Pattern FOCUS=Pattern.compile("mCurrentFocus=Window\\{([^ }]+)\\s+u(\\d+)\\s+([\\w.]+)/([^} ]+)");
    private final HandlerThread thread=new HandlerThread("game-chooser");
    private UiAutomation automation;
    private void connect()throws Exception{
        thread.start();
        Class<?> binder=Class.forName("android.app.IUiAutomationConnection");
        Object connection=Class.forName("android.app.UiAutomationConnection").getConstructor().newInstance();
        automation=UiAutomation.class.getConstructor(Looper.class,binder).newInstance(thread.getLooper(),connection);
        UiAutomation.class.getMethod("connect",int.class).invoke(automation,UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
        AccessibilityServiceInfo info=automation.getServiceInfo();
        info.flags|=AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
        automation.setServiceInfo(info);
    }
    public void close(){
        if(automation!=null)try{UiAutomation.class.getMethod("disconnect").invoke(automation);}catch(Exception ignored){}
        thread.quitSafely();
    }
    boolean fillEditor(int display,byte[] value)throws Exception{
        connect();
        return new PasswordEditor().fill(automation,display,value);
    }
    static Matcher focus(String id){
        try{
            String dump=ScreenService.command("/system/bin/dumpsys","-t","1","window","displays");
            Matcher m=FOCUS.matcher(PickerWindow.block(dump,id));
            if(m.find())return m;
        }catch(Exception ignored){}
        return null;
    }
    static final class Item{
        final String name;
        final Rect bounds=new Rect();
        final AccessibilityNodeInfo action;
        Item(String name,AccessibilityNodeInfo action){
            this.name=name;this.action=action;action.getBoundsInScreen(bounds);
        }
    }
    static final class Page{
        final List<Item> items=new ArrayList<>();
        int remaining=300;
        boolean title;
        int windowId;

        void scan(AccessibilityNodeInfo node,AccessibilityNodeInfo button,int depth){
            if(node==null || depth>25 || --remaining<0)return;
            if(node.isEnabled() && node.isClickable())button=node;
            if(node.isVisibleToUser()){
                CharSequence text=node.getText();
                if(PickerEvidence.heading(text)||PickerEvidence.heading(node.getContentDescription()))title=true;
                String label=Pinky.gameLabel(text);
                if(label==null)label=Pinky.gameLabel(node.getContentDescription());
                if(label!=null){
                    Item item=new Item(label,button==null?node:button);
                    if(!item.bounds.isEmpty() && items.stream().noneMatch(x->x.bounds.equals(item.bounds)))
                        items.add(item);
                }
            }
            for(int i=0;i<node.getChildCount() && remaining>0;i++)scan(node.getChild(i),button,depth+1);
        }
        String order(){
            if(!title||remaining<=0)return null;
            items.sort(Comparator.comparingInt(a->a.bounds.centerY()));
            for(int start=0;start<items.size();){
                Rect first=items.get(start).bounds;
                int end=start+1;
                while(end<items.size() && items.get(end).bounds.centerY()<first.bottom)end++;
                items.subList(start,end).sort(Comparator.comparingInt(a->a.bounds.centerX()));
                start=end;
            }
            if(items.size()<2)return null;
            StringBuilder key=new StringBuilder().append(windowId).append(":");
            for(Item i:items)key.append(i.name).append(i.bounds);
            return key.toString();
        }
    }
    private Page read(int id){
        List<AccessibilityWindowInfo> windows=automation.getWindowsOnAllDisplays().get(id);
        if(windows==null)return null;
        for(AccessibilityWindowInfo w:windows){
            if(!w.isFocused() || w.getDisplayId()!=id)continue;
            AccessibilityNodeInfo root=w.getRoot();
            if(root==null)continue;
            Page page=new Page();
            page.windowId=w.getId();
            page.scan(root,null,0);
            return page;
        }
        return null;
    }

    static final String UNSUPPORTED="暂未适配您机型的分身模式，该模式不可用。";
    private static void log(String s){android.util.Log.i("DeltaControl","picker "+s);}

    static final String FOUND="picker.count=";
    static final String CHANGED="入口数量、顺序或身份无法确认，请重新搜索或改用直启。";
    // Unwind before any option can be clicked. Release UiAutomation first.
    private static final class SearchResult extends IllegalArgumentException {
        final boolean bringHome;
        SearchResult(String message,boolean bringHome){super(message);this.bringHome=bringHome;}
        void finish(Runnable check){
            if(!bringHome)return;
            check.run();
            // Restore our own task. Never send a global Back or touch a dialog.
            try{
                ScreenService.command("/system/bin/am","start","--user","current","--display","0",
                        "-f","0x34000000","-n","local.delta.collector/.Main");
                log("search home requested");
            }catch(Exception ignored){log("home request failed");}
        }
    }
    private static void countOrContinue(String id,int expected,int count,Runnable check,int hash,IPicker callback)throws Exception{
        String signature=Integer.toHexString(hash);
        if(expected>1 && count==expected && hash!=0 && signature.equals(callback.signature()))return;
        check.run();
        log("count="+count+" display="+id);
        throw new SearchResult(expected==0&&count>=2&&count<=99?FOUND+count+":"+signature:CHANGED,"0".equals(id));
    }
    private boolean sent;
    private void tryNodes(String id,int index,int expected,Runnable check,IPicker callback)throws Exception{
        String previous=null;
        int display=Integer.parseInt(id);
        long end=SystemClock.elapsedRealtime()+2200;
        do{
            Thread.sleep(160);
            check.run();
            if(automation==null)connect();
            Page page=read(display);
            log("nodes read display="+id+" items="+(page==null?"unavailable":page.items.size()));
            String order=page==null?null:page.order();
            if(order==null||!order.equals(previous)){previous=order;continue;}
            List<String> labels=new ArrayList<>();
            for(Item item:page.items)labels.add(item.name);
            int signature=ChoiceGuard.hash(labels);
            // Identical labels need OCR layout verification before binding an ordinal.
            if(signature==0)return;
            countOrContinue(id,expected,page.items.size(),check,signature,callback);
            check.run();
            Page latest=read(display);
            if(latest==null||!order.equals(latest.order()))throw new SearchResult(CHANGED,false);
            AccessibilityNodeInfo action=latest.items.get(index-1).action;
            if(!action.refresh()||!action.isVisibleToUser()||!action.isClickable()||!action.isEnabled())continue;
            check.run();
            sent=true;
            if(!action.performAction(AccessibilityNodeInfo.ACTION_CLICK))sent=false;
            return;
        }while(SystemClock.elapsedRealtime()<end);
    }

    private static PickerWindow window(String id){
        String dump="";
        try{
            dump=ScreenService.command("/system/bin/dumpsys","-t","2","window","displays");
        }catch(Exception ignored){}
        return PickerWindow.read(dump,id);
    }
    private static int[] sample(String id,PickerWindow w,IPicker callback,NativeCapture capture)throws Exception{
        if(!id.equals("0"))return callback.locate(null);
        android.graphics.Bitmap b=capture.take(w.w,w.h);
        if(b==null)return null;
        try{return callback.locate(b);}
        finally{b.recycle();}
    }

    private static boolean visual(String id,int index,int expected,IPicker callback,Runnable check)throws Exception{
        NativeCapture capture=new NativeCapture();
        int[] last=null;
        for(int i=0;i<5;i++){
            check.run();
            Thread.sleep(160);
            PickerWindow w=window(id);
            if(w==null){last=null;continue;}
            int[] hit=sample(id,w,callback,capture);
            if(!w.accepts(hit,index)){last=null;continue;}
            if(PickerEvidence.stable(last,hit)){
                check.run();
                countOrContinue(id,expected,hit[4],check,hit[5],callback);
                if(!PickerEvidence.clickable(hit,expected,index))return false;
                // Re-read the actual choices immediately before a selection, not the owner.
                PickerWindow now=window(id);
                int[] latest=now==null?null:sample(id,now,callback,capture);
                if(now==null||!now.accepts(latest,index)||!PickerEvidence.stable(hit,latest)
                        ||!PickerEvidence.clickable(latest,expected,index))throw new SearchResult(CHANGED,false);
                check.run();
                ScreenService.command("/system/bin/input","-d",id,"tap",""+latest[0],""+latest[1]);
                return true;
            }
            last=hit;
        }
        return false;
    }

    static void afterStart(String id,int index,int expected,IPicker callback,Runnable check)throws Exception{
        SystemPicker reader=new SystemPicker();
        try(SystemPicker nodes=reader){
            nodes.tryNodes(id,index,expected,check,callback);
        }catch(SearchResult result){log("search path=nodes");result.finish(check);throw result;
        }catch(Exception failure){
            check.run();
            log("nodes unavailable "+failure.getClass().getSimpleName());
        }
        if(reader.sent){
            log("nodes sent display="+id+" index="+index);
            check.run();return; // The next decision comes from a new frame.
        }
        log("OCR begin display="+id);
        boolean clicked=false;
        try{clicked=visual(id,index,expected,callback,check);}
        catch(SearchResult result){log("search path=visual");result.finish(check);throw result;}
        catch(Exception failure){check.run();log("OCR unavailable "+failure.getClass().getSimpleName());}
        if(!clicked){
            log("unsupported");
            if(index==0 && "0".equals(id))new SearchResult(UNSUPPORTED,true).finish(check);
            throw new IllegalArgumentException(UNSUPPORTED);
        }
        log("OCR sent display="+id+" index="+index);
        check.run();
    }
}
