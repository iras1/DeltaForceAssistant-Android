package local.delta.collector;
import java.util.*;
import static local.delta.collector.PickerReplay.*;

// No package or activity field on the fake nodes. Unexpected input fails the test.
class Log {static void i(String t,String msg){}}
class SystemClock {
    static long now;
    static long elapsedRealtime(){return now;}
    static void sleep(long ms){now+=ms;}
}
class Rect {
    int x,bottom=40;
    int centerY(){return 30;}
    int centerX(){return x;}
    boolean isEmpty(){return false;}
    public String toString(){return "bounds"+x;}
    public boolean equals(Object other){return x==((Rect)other).x;}
}
class AccessibilityNodeInfo {
    static final int ACTION_CLICK=1;
    int n;
    AccessibilityNodeInfo(int i){n=i;}
    boolean isEnabled(){return true;}
    boolean isClickable(){return n!=0;}
    boolean isVisibleToUser(){return true;}
    String getText(){return n==0?heading:(n==1 || heading.equals("选择应用分身"))?"三角洲行动":"Ⅱ·三角洲行动";}
    String getContentDescription(){return null;}
    void getBoundsInScreen(Rect r){r.x=n*100;}
    int getChildCount(){return n==0?2:0;}
    AccessibilityNodeInfo getChild(int i){return new AccessibilityNodeInfo(i+1);}
    boolean refresh(){return true;}
    boolean performAction(int action){throw new AssertionError("clicked");}
}
class AccessibilityWindowInfo {
    boolean isFocused(){return true;}
    int getDisplayId(){return actual;}
    int getId(){return 10;}
    AccessibilityNodeInfo getRoot(){reads++;return new AccessibilityNodeInfo(0);}
}
class UiAutomation {
    Map<Integer,List<AccessibilityWindowInfo>> getWindowsOnAllDisplays(){
        return Collections.singletonMap(requested,Arrays.asList(new AccessibilityWindowInfo()));
    }
}
class ScreenService {
    static String command(String... args){
        if(args[0].endsWith("dumpsys"))return "";
        if(args[0].endsWith("/am")&&args[args.length-1].equals("local.delta.collector/.Main")){home++;return "";}
        throw new AssertionError(Arrays.toString(args));
    }
}
class Bitmap {void recycle(){}}
class NativeCapture {Bitmap take(int w,int h){return new Bitmap();}}
class IPicker {
    String signature(){return "7";}
    int[] locate(Bitmap frame){
        if((frame!=null)!=(requested==0))throw new AssertionError();
        frames++;
        return visual?new int[]{120,200,1280,720,2,change&&frames>2?8:7}:null;
    }
}
class PickerReplay {
    static int requested,actual,reads,frames,home;
    static boolean visual,change;
    static String heading;
    static void run(int id,int screen,String title,boolean ocr,boolean changed,String expected,int samples)throws Exception{
        requested=id;actual=screen;heading=title;visual=ocr;change=changed;
        reads=frames=home=0;
        try{
            SystemPicker.afterStart(""+id,changed?1:0,changed?2:0,new IPicker(),()->{});
            throw new AssertionError("unexpected selection");
        }catch(IllegalArgumentException e){
            if(!e.getMessage().startsWith(expected)||frames!=samples||home!=(id==0?1:0)
                ||(screen!=id&&reads!=0)||(screen==id&&reads<2))throw new AssertionError(e.getMessage()+" samples="+frames);
        }
    }
    public static void main(String[] args)throws Exception{
        String found=SystemPicker.FOUND+"2:";
        run(48,48,"选择要使用的应用",true,false,found,0);
        run(0,0,"打开方式",true,false,found,0);
        run(49,49,"选择分身",true,false,found,0);
        run(49,0,"选择分身",false,false,SystemPicker.UNSUPPORTED,5);
        run(0,0,"允许跳转？",false,false,SystemPicker.UNSUPPORTED,5);
        run(49,49,"",true,false,found,2);
        run(0,0,"",true,false,found,2);
        run(49,49,"",true,true,SystemPicker.CHANGED,3);
        run(49,49,"选择应用分身",true,false,found,2);
        run(0,0,"请选择",true,false,found,2);
        System.out.println("10 picker routes passed: nodes first, visual fallback, unrelated, wrong display, changed signature, zero input");
    }
}
