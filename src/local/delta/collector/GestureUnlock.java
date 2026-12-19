package local.delta.collector;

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
 * 思路参考 MaaEnd 安卓端（Aliothmoon/MaaFwApp）的锁屏手势录制。
 */
final class GestureUnlock {
    static final String IDLE="idle", RECORDING="recording", DONE="done";
    private static final int MAGIC=0x44475232; // DGR2
    private static final int TAP=0, LONG_PRESS=1, SWIPE=2;
    private static final long RECORD_TIMEOUT_MS=90_000, KEYGUARD_SETTLE_MS=600, TAIL_MS=200;
    private static final int TAP_TOLERANCE=20, LONG_PRESS_MS=500, MAX_GAP_MS=1500;
    private static final int MIN_POINT_MS=8, SHARP_MOVE=16, MAX_SWIPE_POINTS=400, MAX_STEPS=64;
    private static final int MAX_STROKE_POINTS=4000, MAX_STROKES=128, TAP_HOLD_MS=60;
    private static final long REPLAY_SETTLE_MS=800;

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

        final Parser parser=new Parser();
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
        List<Stroke> strokes;
        synchronized(parser){
            parser.finish((int)(SystemClock.uptimeMillis()-startedAt[0]));
            strokes=new ArrayList<>(parser.strokes);
        }
        mapStrokes(strokes,device,width,height,rotation);
        List<Step> steps=toSteps(strokes);
        if(steps.isEmpty())throw new Failure("没有录到触摸操作，请重试");
        return encode(width,height,rotation,steps);
    }

    private static void lockAndSleep(KeyguardManager guard,PowerManager power)throws Exception{
        if(power.isInteractive())sh("/system/bin/input","keyevent","KEYCODE_SLEEP");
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
    private static boolean wake(PowerManager power)throws Exception{
        for(int attempt=0;attempt<2 && !power.isInteractive();attempt++){
            sh("/system/bin/input","keyevent",attempt==0?"KEYCODE_WAKEUP":"KEYCODE_POWER");
            for(int i=0;i<30 && !power.isInteractive();i++)SystemClock.sleep(100);
        }
        return power.isInteractive();
    }
    private static void sh(String... args)throws Exception{
        Process process=new ProcessBuilder(args).redirectErrorStream(true).start();
        try(InputStream in=process.getInputStream()){while(in.read()!=-1){}}
        process.waitFor();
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
            Process process=new ProcessBuilder("/system/bin/getevent","-p").redirectErrorStream(true).start();
            StringBuilder text=new StringBuilder();
            try(BufferedReader in=new BufferedReader(new InputStreamReader(process.getInputStream()))){
                String line;while((line=in.readLine())!=null)text.append(line).append('\n');
            }
            process.waitFor();
            output=text.toString();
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

    // ---------- evdev → 单指轨迹 ----------
    private static final class Point3 {final int x,y,t;Point3(int x,int y,int t){this.x=x;this.y=y;this.t=t;}}
    private static final class Stroke {
        final List<Point3> points;final int end;
        Stroke(List<Point3> points,int end){this.points=points;this.end=end;}
    }
    private static final class Parser {
        final List<Stroke> strokes=new ArrayList<>();
        int slot,primary=-1,frameIndex,singleX=-1,singleY=-1;
        boolean trackingId,btn,usesBtn,mt,frameCoords;
        final Map<Integer,Integer> slotX=new HashMap<>(),slotY=new HashMap<>();
        List<Point3> current;
        void onEvent(int type,int code,int value,int t){
            if(type==3)onAbs(code,value);
            else if(type==1 && code==0x14a){usesBtn=true;btn=value!=0;}
            else if(type==0){
                if(code==2)frameIndex++;
                else if(code==0){commit(t);frameCoords=false;frameIndex=0;}
            }
        }
        private boolean primaryContact(){return frameIndex==0 && (trackingId?slot==primary:slot==0);}
        private void onAbs(int code,int value){
            switch(code){
                case 0x2f:slot=value;break;
                case 0x39:
                    trackingId=true;
                    if(value>=0){if(primary==-1)primary=slot;}
                    else if(slot==primary)primary=-1;
                    break;
                case 0x35:mt=true;if(frameIndex==0)slotX.put(slot,value);if(primaryContact())frameCoords=true;break;
                case 0x36:mt=true;if(frameIndex==0)slotY.put(slot,value);if(primaryContact())frameCoords=true;break;
                case 0x00:if(!mt){singleX=value;frameCoords=true;}break;
                case 0x01:if(!mt){singleY=value;frameCoords=true;}break;
                default:break;
            }
        }
        private void commit(int t){
            boolean down=trackingId?primary!=-1:usesBtn?btn:frameCoords;
            if(!down){close(t);return;}
            int contact=trackingId?primary:0;
            Integer px=slotX.get(contact),py=slotY.get(contact);
            int x=mt?(px==null?-1:px):singleX,y=mt?(py==null?-1:py):singleY;
            if(x<0 || y<0)return;
            if(current==null)current=new ArrayList<>();
            if(current.size()>=MAX_STROKE_POINTS)return;
            Point3 last=current.isEmpty()?null:current.get(current.size()-1);
            if(last!=null && last.x==x && last.y==y)return;
            current.add(new Point3(x,y,t));
        }
        void finish(int t){close(t);}
        private void close(int t){
            List<Point3> points=current;current=null;
            if(points==null || points.isEmpty() || strokes.size()>=MAX_STROKES)return;
            strokes.add(new Stroke(points,Math.max(t,points.get(points.size()-1).t)));
        }
    }

    /** 面板原始坐标 → 录制时方向下的屏幕像素。 */
    private static void mapStrokes(List<Stroke> strokes,Device device,int width,int height,int rotation){
        int naturalW=rotation%2==0?width:height,naturalH=rotation%2==0?height:width;
        long rangeX=device.maxX-device.minX+1L,rangeY=device.maxY-device.minY+1L;
        for(int s=0;s<strokes.size();s++){
            Stroke stroke=strokes.get(s);
            List<Point3> mapped=new ArrayList<>(stroke.points.size());
            for(Point3 p:stroke.points){
                int nx=clamp((int)((p.x-device.minX)*(long)naturalW/rangeX),0,naturalW-1);
                int ny=clamp((int)((p.y-device.minY)*(long)naturalH/rangeY),0,naturalH-1);
                int x,y;
                switch(rotation){
                    case 1:x=ny;y=naturalW-1-nx;break;
                    case 2:x=naturalW-1-nx;y=naturalH-1-ny;break;
                    case 3:x=naturalH-1-ny;y=nx;break;
                    default:x=nx;y=ny;break;
                }
                mapped.add(new Point3(x,y,p.t));
            }
            strokes.set(s,new Stroke(mapped,stroke.end));
        }
    }
    private static int clamp(int v,int lo,int hi){return Math.max(lo,Math.min(hi,v));}

    // ---------- 轨迹 → 步骤 ----------
    private static final class Step {
        int kind,delay,x,y,hold;
        List<Point3> points;
    }
    private static boolean farther(int dx,int dy,int limit){return (long)dx*dx+(long)dy*dy>(long)limit*limit;}
    private static List<Step> toSteps(List<Stroke> strokes){
        List<Step> steps=new ArrayList<>();
        Integer prevEnd=null;
        for(Stroke stroke:strokes){
            if(steps.size()>=MAX_STEPS)break;
            if(stroke.points.isEmpty())continue;
            Point3 first=stroke.points.get(0);
            Step step=new Step();
            step.delay=prevEnd==null?0:clamp(first.t-prevEnd,0,MAX_GAP_MS);
            boolean moved=false;
            for(Point3 p:stroke.points)if(farther(p.x-first.x,p.y-first.y,TAP_TOLERANCE)){moved=true;break;}
            List<Point3> trace=moved?decimate(stroke.points):Collections.<Point3>emptyList();
            int duration=Math.max(0,stroke.end-first.t);
            if(moved && trace.size()>=2){step.kind=SWIPE;step.points=trace;}
            else{
                step.kind=duration>=LONG_PRESS_MS?LONG_PRESS:TAP;
                step.x=first.x;step.y=first.y;step.hold=duration;
            }
            steps.add(step);
            prevEnd=stroke.end;
        }
        return steps;
    }
    private static List<Point3> decimate(List<Point3> points){
        List<Point3> kept=new ArrayList<>();
        for(int i=0;i<points.size();i++){
            Point3 p=points.get(i),last=kept.isEmpty()?null:kept.get(kept.size()-1);
            if(last==null || i==points.size()-1 || p.t-last.t>=MIN_POINT_MS || farther(p.x-last.x,p.y-last.y,SHARP_MOVE-1))kept.add(p);
        }
        if(kept.size()>MAX_SWIPE_POINTS){
            List<Point3> out=new ArrayList<>(MAX_SWIPE_POINTS);
            double stride=(kept.size()-1.0)/(MAX_SWIPE_POINTS-1);
            for(int i=0;i<MAX_SWIPE_POINTS-1;i++)out.add(kept.get(Math.min((int)Math.round(i*stride),kept.size()-1)));
            out.add(kept.get(kept.size()-1));
            kept=out;
        }
        int t0=kept.get(0).t;
        List<Point3> relative=new ArrayList<>(kept.size());
        for(Point3 p:kept)relative.add(new Point3(p.x,p.y,p.t-t0));
        return relative;
    }

    private static byte[] encode(int width,int height,int rotation,List<Step> steps)throws IOException{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        DataOutputStream out=new DataOutputStream(bytes);
        out.writeInt(MAGIC);out.writeInt(width);out.writeInt(height);out.writeInt(rotation);
        out.writeInt(steps.size());
        for(Step s:steps){
            out.writeByte(s.kind);out.writeInt(s.delay);
            if(s.kind==SWIPE){
                out.writeInt(s.points.size());
                for(Point3 p:s.points){out.writeInt(p.x);out.writeInt(p.y);out.writeInt(p.t);}
            }else{
                out.writeInt(s.x);out.writeInt(s.y);
                if(s.kind==LONG_PRESS)out.writeInt(s.hold);
            }
        }
        out.flush();
        return bytes.toByteArray();
    }

    // ---------- 回放 ----------
    private static final int A_DOWN=0,A_MOVE=1,A_UP=2;
    /** 时间轴上的一个触摸事件，at 为相对开始的毫秒。 */
    private static final class Action {
        final int type,x,y;final long at;
        Action(int type,int x,int y,long at){this.type=type;this.x=x;this.y=y;this.at=at;}
    }

    /**
     * 在系统锁屏上回放录制的解锁轨迹。调用前屏幕应已点亮。
     * @return 空串表示已注入完毕，其余为不能回放的原因
     */
    static String replay(Context shell,byte[] value,BooleanSupplier stop)throws Exception{
        KeyguardManager guard=shell.getSystemService(KeyguardManager.class);
        Display display=shell.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(value));
        if(value.length<20 || in.readInt()!=MAGIC)return "录制格式已更新，请重新录制";
        int width=in.readInt(),height=in.readInt(),rotation=in.readInt(),count=in.readInt();
        if(width<=0 || height<=0 || count<=0 || count>MAX_STEPS)return "录制数据无效，请重新录制";
        Point size=new Point();display.getRealSize(size);
        if(display.getRotation()!=rotation)return "屏幕方向与录制时不同，请重新录制";
        double sx=(double)size.x/width,sy=(double)size.y/height;
        List<Action> timeline=new ArrayList<>();
        long at=0;
        for(int i=0;i<count;i++){
            int kind=in.readUnsignedByte(),delay=in.readInt();
            at+=clamp(delay,0,MAX_GAP_MS);
            if(kind==SWIPE){
                int n=in.readInt();
                if(n<1 || n>MAX_SWIPE_POINTS)return "录制数据无效，请重新录制";
                int[] xs=new int[n],ys=new int[n],ts=new int[n];
                for(int k=0;k<n;k++){xs[k]=in.readInt();ys[k]=in.readInt();ts[k]=in.readInt();}
                long base=at;
                for(int k=0;k<n;k++){
                    int x=clamp((int)Math.round(xs[k]*sx),0,size.x-1),y=clamp((int)Math.round(ys[k]*sy),0,size.y-1);
                    long t=base+Math.max(0,ts[k]);
                    timeline.add(new Action(k==0?A_DOWN:(k==n-1?A_UP:A_MOVE),x,y,Math.max(t,at)));
                    at=Math.max(t,at);
                }
                if(n==1){at+=TAP_HOLD_MS;timeline.add(new Action(A_UP,timeline.get(timeline.size()-1).x,timeline.get(timeline.size()-1).y,at));}
            }else if(kind==TAP || kind==LONG_PRESS){
                int x=clamp((int)Math.round(in.readInt()*sx),0,size.x-1),y=clamp((int)Math.round(in.readInt()*sy),0,size.y-1);
                int hold=kind==LONG_PRESS?clamp(in.readInt(),0,10_000):TAP_HOLD_MS;
                timeline.add(new Action(A_DOWN,x,y,at));
                at+=hold;
                timeline.add(new Action(A_UP,x,y,at));
            }else return "录制数据无效，请重新录制";
        }
        if(timeline.isEmpty())return "录制数据为空，请重新录制";

        // 录制的起点就是亮屏后的锁屏首屏，这里不调用 dismiss-keyguard，避免改变界面状态
        SystemClock.sleep(REPLAY_SETTLE_MS);
        if(!guard.isKeyguardLocked() || stop.getAsBoolean())return "";
        Injector inject=new Injector();
        long start=SystemClock.uptimeMillis(),downTime=0;
        int lastX=-1,lastY=-1;
        boolean pressed=false;
        try{
            for(Action a:timeline){
                long wait=start+a.at-SystemClock.uptimeMillis();
                if(wait>0)SystemClock.sleep(wait);
                if(a.type==A_DOWN){
                    if(stop.getAsBoolean() || !guard.isKeyguardLocked())return "";
                    downTime=SystemClock.uptimeMillis();
                    inject.send(downTime,MotionEvent.ACTION_DOWN,a.x,a.y,true);
                    pressed=true;
                }else if(pressed){
                    inject.send(downTime,a.type==A_UP?MotionEvent.ACTION_UP:MotionEvent.ACTION_MOVE,a.x,a.y,a.type==A_UP);
                    if(a.type==A_UP)pressed=false;
                }
                lastX=a.x;lastY=a.y;
            }
        }finally{
            if(pressed)inject.send(downTime,MotionEvent.ACTION_CANCEL,Math.max(0,lastX),Math.max(0,lastY),false);
        }
        return "";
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
