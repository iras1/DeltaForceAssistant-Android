package local.delta.collector;

import com.aliothmoon.maafw.remote.internal.BoundedCommand;
import com.aliothmoon.maafw.remote.internal.WakeUnlockController;

import android.app.Instrumentation;
import android.app.KeyguardManager;
import android.content.Context;
import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.Display;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.MotionEvent;
import java.io.*;
import com.aliothmoon.maafw.remote.internal.TouchStreamParser;
import com.aliothmoon.maafw.remote.internal.TouchStroke;
import static local.delta.collector.GestureData.*;
import com.aliothmoon.maafw.domain.UnlockGesture;
import com.aliothmoon.maafw.remote.internal.UnlockGestureReplay;
import com.aliothmoon.maafw.remote.internal.ReplayTouch;
import static com.aliothmoon.maafw.constant.WakeUnlockResult.*;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 手动录制解锁（控制服务进程内运行）。
 * 录制：锁屏 → 自动亮屏 → 直接读取触摸屏 /dev/input 事件 → 系统锁屏消失即结束。
 * 回放：亮屏后在真实锁屏上按录制的时间轴注入单指触摸。
 * 单指轨迹、坐标旋转、步骤分类交由 MaaFwApp 处理，保留原有用户确认和 DGR2 数据。
 */
final class GestureUnlock {
    static final String IDLE="idle", RECORDING="recording", DONE="done";
    private static final long RECORD_TIMEOUT_MS=90_000, KEYGUARD_SETTLE_MS=600, TAIL_MS=200;

    private GestureUnlock(){}

    // ---------- 录制状态（跨 binder 调用共享） ----------
    private static volatile String state=IDLE;
    private static volatile byte[] result;
    private static volatile Thread worker;
    private static volatile boolean cancelled;

    static synchronized String start(Context shell){
        Thread previous=worker;
        if(previous!=null && previous.isAlive() && !cancelled)return "";
        cancelled=false;
        clearResult();
        state=RECORDING;
        Thread thread=new Thread(()->{
            String outcome;
            byte[] bytes=null;
            PowerManager.WakeLock cpu=null;
            try{
                if(previous!=null)previous.join(5000);
                try{
                    cpu=shell.getSystemService(PowerManager.class)
                            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"delta:gestureRecord");
                    cpu.acquire(RECORD_TIMEOUT_MS+30_000);
                }catch(RuntimeException ignored){cpu=null;}
                bytes=record(shell);
                outcome=DONE;
            }catch(Failure failure){outcome=failure.getMessage();}
            catch(Throwable error){outcome="录制失败："+error.getClass().getSimpleName();}
            finally{if(cpu!=null && cpu.isHeld())try{cpu.release();}catch(RuntimeException ignored){}}
            publish(Thread.currentThread(),outcome,bytes);
        },"delta-gesture-record");
        thread.setDaemon(true);
        worker=thread;
        thread.start();
        return "";
    }
    private static synchronized void publish(Thread owner,String outcome,byte[] bytes){
        if(owner!=worker){if(bytes!=null)Arrays.fill(bytes,(byte)0);return;}
        if(cancelled){
            if(bytes!=null)Arrays.fill(bytes,(byte)0);
            state=IDLE;return;
        }
        clearResult();
        result=bytes;
        state=outcome;
    }
    static synchronized String status(){return state;}
    /** 取走后即清除，录制数据只交给本应用一次。 */
    static synchronized byte[] take(){
        byte[] bytes=result;
        result=null;
        if(DONE.equals(state))state=IDLE;
        return bytes;
    }
    /** 错误状态读取一次后复位。 */
    static synchronized void acknowledge(){
        if(!RECORDING.equals(state))state=IDLE;
        clearResult();
    }
    static void cancel(){cancelled=true;}
    private static void clearResult(){
        byte[] old=result;
        if(old!=null)Arrays.fill(old,(byte)0);
        result=null;
    }

    private static final class Failure extends Exception {
        Failure(String message){super(message);}
    }

    // ---------- 录制 ----------
    private static byte[] record(Context shell)throws Exception{
        Device device=findTouchDevice();
        if(device==null)throw new Failure("找不到可读取的触摸屏，无法录制");
        FileInputStream stream;
        try{stream=new FileInputStream(device.path);}
        catch(IOException error){throw new Failure("无法读取触摸屏事件，请确认控制服务正常运行");}

        KeyguardManager guard=shell.getSystemService(KeyguardManager.class);
        PowerManager power=shell.getSystemService(PowerManager.class);
        Display display=shell.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        if(!guard.isDeviceSecure()){
            stream.close();
            throw new Failure("本机未设置锁屏密码，无需手动录制");
        }

        final TouchStreamParser parser=new TouchStreamParser();
        final long[] startedAt={0};
        final boolean[] collecting={false};
        Thread reader=new Thread(()->{
            byte[] buffer=new byte[24*64];
            ByteBuffer view=ByteBuffer.wrap(buffer).order(ByteOrder.LITTLE_ENDIAN);
            int pending=0;
            try{
                while(true){
                    int read=stream.read(buffer,pending,buffer.length-pending);
                    if(read<=0)return;
                    int total=pending+read;
                    long now=SystemClock.uptimeMillis();
                    int offset=0;
                    synchronized(parser){
                        while(total-offset>=24){
                            int type=view.getShort(offset+16)&0xffff;
                            int code=view.getShort(offset+18)&0xffff;
                            int value=view.getInt(offset+20);
                            if(collecting[0])parser.onEvent(type,code,value,(int)(now-startedAt[0]));
                            offset+=24;
                        }
                    }
                    pending=total-offset;
                    if(pending>0)System.arraycopy(buffer,offset,buffer,0,pending);
                }
            }catch(IOException ignored){}
        },"delta-gesture-reader");
        reader.setDaemon(true);
        reader.start();

        int width,height,rotation;
        try{
            lockAndSleep(guard,power);
            if(cancelled)throw new Failure("录制已取消");
            if(!wake(power))throw new Failure("屏幕未能点亮，无法录制");
            Point size=new Point();
            display.getRealSize(size);
            width=size.x;height=size.y;rotation=display.getRotation();
            synchronized(parser){startedAt[0]=SystemClock.uptimeMillis();collecting[0]=true;}
            SystemClock.sleep(KEYGUARD_SETTLE_MS);
            if(!guard.isKeyguardLocked())throw new Failure("亮屏后没有出现锁屏，请重试");
            long deadline=SystemClock.elapsedRealtime()+RECORD_TIMEOUT_MS;
            while(guard.isKeyguardLocked()){
                if(cancelled)throw new Failure("录制已取消");
                if(SystemClock.elapsedRealtime()>=deadline)throw new Failure("90 秒内没有完成解锁，录制已停止");
                SystemClock.sleep(250);
            }
            SystemClock.sleep(TAIL_MS);
        }finally{
            synchronized(parser){collecting[0]=false;}
            try{stream.close();}catch(IOException ignored){}
            reader.join(1000);
        }
        List<TouchStroke> strokes;
        synchronized(parser){
            parser.finish((int)(SystemClock.uptimeMillis()-startedAt[0]));
            strokes=new ArrayList<>(parser.getStrokes());
        }
        byte[] data=GestureData.encode(strokes,device.minX,device.maxX,device.minY,device.maxY,width,height,rotation);
        if(data==null)throw new Failure("没有录到触摸操作，请重试");
        return data;
    }

    private static void lockAndSleep(KeyguardManager guard,PowerManager power)throws Exception{
        if(power.isInteractive())ScreenPower.change(power,false,()->cancelled,3000,0);
        long until=SystemClock.elapsedRealtime()+3000;
        while(SystemClock.elapsedRealtime()<until && !(guard.isKeyguardLocked() && !power.isInteractive())){
            if(cancelled)return;
            SystemClock.sleep(100);
        }
        if(!guard.isKeyguardLocked())lockNow();
        until=SystemClock.elapsedRealtime()+3000;
        while(SystemClock.elapsedRealtime()<until && !guard.isKeyguardLocked()){
            if(cancelled)return;
            SystemClock.sleep(100);
        }
        if(!guard.isKeyguardLocked())throw new Failure("系统没有进入锁屏，无法录制");
        SystemClock.sleep(500);
    }
    private static void lockNow(){
        try{
            Class<?> sm=Class.forName("android.os.ServiceManager");
            Object binder=sm.getMethod("getService",String.class).invoke(null,"window");
            Class<?> stub=Class.forName("android.view.IWindowManager$Stub");
            Object wm=stub.getMethod("asInterface",android.os.IBinder.class).invoke(null,binder);
            wm.getClass().getMethod("lockNow",android.os.Bundle.class).invoke(wm,(Object)null);
        }catch(Throwable ignored){}
    }
    private static boolean wake(PowerManager power){
        return ScreenPower.change(power,true,()->cancelled,3000,3000)==WakeUnlockController.State.REACHED;
    }

    // ---------- 触摸屏探测（getevent -p） ----------
    private static final class Device {
        String path="",name="";
        boolean direct,pen;
        final Map<Integer,int[]> abs=new HashMap<>();
        final Set<Integer> keys=new HashSet<>();
        int minX,maxX,minY,maxY;
        long score;
    }
    private static final Pattern DEVICE_LINE=Pattern.compile("^add device \\d+:\\s*(\\S+)");
    private static final Pattern NAME_LINE=Pattern.compile("^\\s*name:\\s*\"(.*)\"\\s*$");
    private static final Pattern SECTION_LINE=Pattern.compile("^\\s*([A-Z]{2,3})\\s*\\(\\d{4}\\):(.*)$");
    private static final Pattern ABS_LINE=Pattern.compile("([0-9a-fA-F]{4})\\s*:\\s*value\\s+-?\\d+,\\s*min\\s+(-?\\d+),\\s*max\\s+(-?\\d+)");
    private static final Pattern HEX=Pattern.compile("\\b[0-9a-fA-F]{4}\\b");

    private static Device findTouchDevice(){
        String output;
        try{
            BoundedCommand.Result info=BoundedCommand.run(new String[]{"/system/bin/getevent","-p"},
                    4000,2*1024*1024,()->cancelled);
            if(!info.success())return null;
            output=info.output;
        }catch(Exception error){return null;}
        List<Device> found=new ArrayList<>();
        Device current=null;String section=null;
        for(String line:output.split("\n")){
            String trimmed=line.trim();
            Matcher header=DEVICE_LINE.matcher(trimmed);
            if(header.find()){
                if(current!=null)found.add(current);
                current=new Device();current.path=header.group(1);section=null;continue;
            }
            if(current==null)continue;
            Matcher name=NAME_LINE.matcher(line);
            if(name.find()){current.name=name.group(1);section=null;continue;}
            if(trimmed.startsWith("events:")){section=null;continue;}
            if(trimmed.startsWith("input props:")){section="PROPS";continue;}
            Matcher sec=SECTION_LINE.matcher(line);
            String content=line;
            if(sec.find()){section=sec.group(1);content=sec.group(2);}
            if("ABS".equals(section)){
                Matcher abs=ABS_LINE.matcher(content);
                if(abs.find())current.abs.put(Integer.parseInt(abs.group(1),16),
                        new int[]{Integer.parseInt(abs.group(2)),Integer.parseInt(abs.group(3))});
            }else if("KEY".equals(section)){
                Matcher hex=HEX.matcher(content);
                while(hex.find())current.keys.add(Integer.parseInt(hex.group(),16));
            }else if("PROPS".equals(section) && content.contains("INPUT_PROP_DIRECT"))current.direct=true;
        }
        if(current!=null)found.add(current);
        Device best=null;
        for(Device d:found){
            if(d.keys.contains(0x140))continue; // BTN_TOOL_PEN
            int[] x=d.abs.containsKey(0x35)?d.abs.get(0x35):d.abs.get(0x00);
            int[] y=d.abs.containsKey(0x36)?d.abs.get(0x36):d.abs.get(0x01);
            if(x==null || y==null || x[1]<=x[0] || y[1]<=y[0])continue;
            if(!new File(d.path).canRead())continue;
            d.minX=x[0];d.maxX=x[1];d.minY=y[0];d.maxY=y[1];
            long score=(long)(x[1]-x[0]+1)*(y[1]-y[0]+1);
            if(d.abs.containsKey(0x35) && d.abs.containsKey(0x39))score+=100_000_000_000L;
            if(d.direct)score+=8_000_000_000L;
            if(d.keys.contains(0x14a))score+=4_000_000_000L;
            if(d.abs.containsKey(0x2f))score+=1_000_000_000L;
            if(d.name.toLowerCase(Locale.ROOT).contains("touch") || d.name.toLowerCase(Locale.ROOT).contains("_ts"))score+=100_000_000L;
            d.score=score;
            if(best==null || score>best.score)best=d;
        }
        return best;
    }



    // ---------- 回放 ----------
    static int replay(Context shell,byte[] value,BooleanSupplier stop)throws Exception{
        KeyguardManager guard=shell.getSystemService(KeyguardManager.class);
        Display display=shell.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        UnlockGesture gesture=decode(value);
        if(gesture==null)return GESTURE_EMPTY;
        Point size=new Point();display.getRealSize(size);
        if(display.getRotation()!=gesture.getRotation())return GESTURE_SCREEN_MISMATCH;
        UnlockGestureReplay replay=UnlockGestureReplay.INSTANCE;
        replay.play(replay.timeline(gesture,size.x,size.y),
                ()->!stop.getAsBoolean() && guard.isKeyguardLocked() && guard.isDeviceLocked(),new Playback());
        return stop.getAsBoolean()?RECORD_CANCELLED:OK;
    }

    private static final class Playback implements ReplayTouch {
        final Injector inject=new Injector();
        long started;
        int lastX,lastY;
        boolean pressed;
        public boolean down(int x,int y){
            started=SystemClock.uptimeMillis();
            pressed=true;
            return send(MotionEvent.ACTION_DOWN,x,y,true);
        }
        public boolean move(int x,int y){return send(MotionEvent.ACTION_MOVE,x,y,false);}
        public boolean up(int x,int y){
            send(MotionEvent.ACTION_UP,x,y,true);
            pressed=false;
            return true;
        }
        public void cancel(){
            if(pressed)send(MotionEvent.ACTION_CANCEL,lastX,lastY,false);
            pressed=false;
        }
        private boolean send(int action,int x,int y,boolean wait){
            lastX=x;lastY=y;
            inject.send(started,action,x,y,wait);
            return true;
        }
    }

    /** 优先用 InputManager 异步注入 MOVE，按下与抬起等待系统处理完毕。 */
    private static final class Injector {
        private final Instrumentation instrumentation=new Instrumentation();
        private Object manager;
        private Method inject;
        Injector(){
            try{
                Class<?> global;
                try{global=Class.forName("android.hardware.input.InputManagerGlobal");}
                catch(ClassNotFoundException e){global=Class.forName("android.hardware.input.InputManager");}
                manager=global.getMethod("getInstance").invoke(null);
                inject=global.getMethod("injectInputEvent",InputEvent.class,int.class);
            }catch(Throwable ignored){manager=null;inject=null;}
        }
        void send(long downTime,int action,int x,int y,boolean waitFinish){
            MotionEvent.PointerProperties[] props={new MotionEvent.PointerProperties()};
            props[0].id=0;props[0].toolType=MotionEvent.TOOL_TYPE_FINGER;
            MotionEvent.PointerCoords[] coords={new MotionEvent.PointerCoords()};
            coords[0].x=x;coords[0].y=y;
            coords[0].pressure=action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL?0f:1f;
            coords[0].size=1f;
            MotionEvent event=MotionEvent.obtain(downTime,SystemClock.uptimeMillis(),action,1,props,coords,
                    0,0,1f,1f,0,0,InputDevice.SOURCE_TOUCHSCREEN,0);
            try{
                if(inject!=null){
                    try{inject.invoke(manager,event,waitFinish?2:0);return;}
                    catch(Throwable ignored){inject=null;}
                }
                instrumentation.sendPointerSync(event);
            }finally{event.recycle();}
        }
    }
}
