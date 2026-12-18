package local.delta.collector;

import android.content.ComponentName;
import android.graphics.Bitmap;
import android.os.SystemClock;
import java.io.*;
import java.util.regex.*;

/** One foreground game window. No files, persistent capture or display overrides. */
final class NativeScreen {
    static final String CHANGED_BEFORE_INPUT="entry_frame_changed_no_input";
    private final String pkg,user;
    private volatile boolean cancelled;
    private final NativeCapture capture=new NativeCapture();
    private final long launched=SystemClock.elapsedRealtime();
    private boolean attemptedInput;
    private int failure=1;
    static String reason(long code){
        switch((int)-code){
            case 1:return "等待横屏或启动窗口超时";
            case 2:return "屏幕未就绪、锁屏或键盘遮挡";
            case 3:return "游戏未独占前台或窗口已变化";
            case 4:return "游戏已切到登录、授权或其他页面，请手动处理后重试";
            case 5:return "屏幕方向、尺寸或游戏窗口已变化";
            case 6:return "输入焦点变化或存在其他悬浮窗，请关闭遮挡后重试";
            case 7:return "系统取图失败或超时，请检查后台与电池优化权限";
            default:return "请保持游戏独占前台、横屏亮屏并解锁";
        }
    }
    private long firstNotice=-1;
    private String window;
    private static final java.util.concurrent.atomic.AtomicLong IDS=new java.util.concurrent.atomic.AtomicLong();
    private long sequence, captured;
    private volatile int[] reference;
    // Retain only a sparse grid for the next gesture, never a second full-size bitmap.
    private int[] sample(Bitmap b){
        int[] grid=new int[((canvas+7)/8)*90];
        for(int y=0,i=0;y<720;y+=8)for(int x=0;x<canvas;x+=8)grid[i++]=b.getPixel(x,y);
        return grid;
    }
    private boolean unchanged(int[] before,int[] after,int x,int y){
        int diff=0,local=0,count=0,stride=(canvas+7)/8;
        for(int i=0;i<before.length;i++){
            int a=before[i],b=after[i];
            boolean changed=Math.abs((a&255)-(b&255))+Math.abs(((a>>8)&255)-((b>>8)&255))
                    +Math.abs(((a>>16)&255)-((b>>16)&255))>120;
            if(changed)diff++;
            if(Math.abs(i%stride*8-x)<72 && Math.abs(i/stride*8-y)<32){
                count++;if(changed)local++;
            }
        }
        return diff*4<before.length && local*4<count;
    }
    private int width,height,canvas;
    private static final Pattern SIZE=Pattern.compile(" cur=(\\d+)x(\\d+) ");
    private static final Pattern ROT=Pattern.compile("mRotation=([0-3]) ");
    private static final Pattern FOCUS=Pattern.compile("mCurrentFocus=(Window\\{[^}]+\\})");
    private final int controllerUid;
    NativeScreen(ComponentName game,String user,int uid){pkg=game.getPackageName();this.user=user;controllerUid=uid;}
    void cancel(){cancelled=true;reference=null;capture.cancel();}
    private static void require(boolean valid)throws IOException{
        if(!valid)throw new IOException("请保持游戏独占前台、横屏亮屏并解锁");
    }
    private boolean check(int[] path)throws Exception{
        failure=3;
        require(!cancelled);
        String all=ScreenService.command("/system/bin/dumpsys","-t","2","window","displays");
        String main=null;
        for(String block:all.split("Display: mDisplayId=")){
            if(block.startsWith("0 "))main=block;
            else require(!block.contains(" "+pkg+"/"));
        }
        failure=2;
        require(main!=null && main.contains("mAwake=true mScreenOnEarly=true mScreenOnFully=true")
            && main.contains("isKeyguardShowing=false") && main.contains("mImeShowing=false")
            && !main.contains("mShowingDream=true"));
        failure=3;
        Matcher f=FOCUS.matcher(main),size=SIZE.matcher(main),rot=ROT.matcher(main);
        require(f.find() && size.find() && rot.find());
        String focus=f.group(1);
        require(AppProfile.window(focus,user,pkg));
        // Never capture login, verification or browser activities belonging to the game.
        failure=4;
        if(GuidePolicy.GAME.equals(pkg))require(focus.endsWith(" "+pkg+"/com.epicgames.ue4.GameActivity}"));
        failure=3;
        require(main.contains("mTopFullscreenOpaqueWindowState="+focus));
        failure=5;
        int w=Integer.parseInt(size.group(1)),h=Integer.parseInt(size.group(2));
        require(h>=360 && w*9>=h*16 && w*3<=h*8);
        String key=focus+":"+rot.group(1)+":"+w+"x"+h;
        require(!cancelled && (window==null || window.equals(key)));
        // Only verified edge regions can coexist with the game. Never touch through them.
        failure=6;
        String input=ScreenService.command("/system/bin/dumpsys","-t","2","input");
        String name=focus.substring(7,focus.indexOf(' '))+" "+focus.substring(focus.indexOf(" "+pkg+"/")+1,focus.length()-1);
        boolean clear=NativeLayers.clear(input,name,w,h,Integer.parseInt(rot.group(1)),path,controllerUid);
        require(!cancelled);
        window=key;width=w;height=h;canvas=Math.round(w*720f/h);
        return clear;
    }
    // A cold launch can briefly expose a portrait splash. Do not capture it or
    // accept a different application while waiting for the landscape surface.
    private void awaitLandscape()throws Exception{
        long end=SystemClock.elapsedRealtime()+12000;
        do{
            require(!cancelled);
            String state=ScreenService.command("/system/bin/dumpsys","-t","2","window","displays");
            for(String block:state.split("Display: mDisplayId=")){
                if(!block.startsWith("0 "))continue;
                Matcher f=FOCUS.matcher(block),size=SIZE.matcher(block);
                if(f.find()){
                    failure=3;
                    require(AppProfile.window(f.group(1),user,pkg));
                    failure=1;
                    if(!f.group(1).contains("SplashActivity") && size.find()
                            && Integer.parseInt(size.group(1))>Integer.parseInt(size.group(2))
                            && block.contains("mTopFullscreenOpaqueWindowState="+f.group(1)))return;
                }
            }
            Thread.sleep(200);
        }while(SystemClock.elapsedRealtime()<end);
        throw new IOException("等待横屏超时");
    }
    private void requireWaitBudget()throws IOException{
        long now=SystemClock.elapsedRealtime();
        require(!cancelled && NativeLayers.canWait(attemptedInput,now-launched,now-firstNotice));
    }
    private void waitForSurface()throws Exception{
        requireWaitBudget();
        Thread.sleep(180);
        requireWaitBudget();
    }
    Bitmap frame(long[] stamp){
        Bitmap raw=null;
        try{
            captured=0;reference=null;
            if(window==null)awaitLandscape();
            long now;
            boolean settling=false;
            while(true){
                boolean clear=check(null);
                if(clear && settling){
                    // After a transient obstruction, require two clean observations
                    // before taking a completely new frame. A second notice shares
                    // the same deadline, even when the first one already cleared.
                    waitForSurface();
                    clear=check(null);
                    requireWaitBudget();
                }
                if(clear){
                    now=SystemClock.elapsedRealtime();
                    failure=7;
                    raw=capture.take(width,height);
                    if(check(null)){
                        if(raw!=null)break;
                        continue; // unsupported raw layout, recheck before PNG
                    }
                    if(raw!=null){raw.recycle();raw=null;}
                }
                settling=true;
                if(firstNotice<0)firstNotice=SystemClock.elapsedRealtime();
                waitForSurface();
            }
            Bitmap result=Bitmap.createScaledBitmap(raw,canvas,720,true);
            if(result==raw)raw=null;
            reference=sample(result);
            if(cancelled){reference=null;result.recycle();return null;}
            stamp[0]=sequence=IDS.incrementAndGet();stamp[1]=captured=now;
            return result;
        }catch(Exception e){stamp[0]=-failure;cancel();return null;}
        finally{if(raw!=null)raw.recycle();}
    }
    private int x(int v){return Math.round(v*width/(float)canvas);}
    private int y(int v){return Math.round(v*height/720f);}
    String gesture(long token,int a,int b,int c,int d,int ms){
        try{
            attemptedInput=true;
            long time=captured;captured=0;
            require(time>0 && token==sequence && Math.min(a,c)>=0 && Math.max(a,c)<canvas
                    && Math.min(b,d)>=0 && Math.max(b,d)<720);
            int[] prior=reference;
            require(SystemClock.elapsedRealtime()-time<4500);
            Bitmap current=frame(new long[2]);
            captured=0;
            require(current!=null);
            current.recycle();
            int[] fresh=reference;
            require(!cancelled && prior!=null && fresh!=null);
            reference=null;
            if(!unchanged(prior,fresh,a,b))return CHANGED_BEFORE_INPUT;
            require(check(new int[]{x(a),y(b),x(c),y(d)}));
            require(!cancelled && SystemClock.elapsedRealtime()-time<4500);
            if(ms==0)ScreenService.command("/system/bin/input","-d","0","tap",""+x(a),""+y(b));
            else ScreenService.command("/system/bin/input","-d","0","swipe",""+x(a),""+y(b),""+x(c),""+y(d),""+Math.min(2000,ms));
            return "";
        }catch(Exception e){cancel();return "原生屏已变化或画面过期，已停止操作";}
    }
}

