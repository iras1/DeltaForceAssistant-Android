package local.delta.collector;

import java.util.regex.*;

/** Only validated records from this process. Never persist arbitrary framework payloads. */
final class LogFilter {
    private static final Pattern LINE=Pattern.compile(
        "^\\s*(\\d{9,12})\\.(\\d{3})\\d*\\s+(\\d+)\\s+(\\d+)\\s+([VDIWEFA])\\s+([^:]{1,120}):\\s?(.*)$");
    private static final Pattern OWN=Pattern.compile(
        "(?:capture\\.(?:begin|end)|application\\.(?:attach|create)|service\\.(?:connect|disconnect)|"
        +"binder code=\\d{1,3} ok=(?:true|false) ms=\\d{1,8}|round\\.(?:begin|error|completed)|activity\\.(?:create|pause|resume|destroy))");
    private static final Pattern CLASS=Pattern.compile(
        "(?:^|\\s)(?:java\\.[\\w.]+|android\\.[\\w.]+|kotlin\\.[\\w.]+|local\\.delta\\.collector\\.[\\w.$]+)(?:Exception|Error)\\b");
    private static final Pattern AT=Pattern.compile(
        "at (?:local\\.delta\\.collector|android|java|com\\.android|rikka\\.shizuku|com\\.topjohnwu\\.superuser)\\.[a-zA-Z0-9_$.<>]+\\([A-Za-z0-9_.$]+(?:\\.[a-z]+)?:\\d+\\)");
    private static final Pattern TAG=Pattern.compile("Delta(?:Diag|Task|Preview|Control)|GameFrames|ActivityThread|AndroidRuntime|Choreographer|ViewRootImpl|OpenGLRenderer|HWUI|libEGL|libc|art|System\\.err|System\\.out|Binder|Parcel|Shizuku|InputTransport|WindowManager|ActivityManager|SurfaceView|Surface|BufferQueueProducer|BufferQueueConsumer|ONNXRuntime|SQLiteLog|StrictMode|ResourcesManager|Activity|Looper|DisplayManager|delta\\.collector|local\\.delta\\.collector|FrameEvents|BpBinder|nativeloader|GraphicsEnvironment|SecurityManager|ApplicationLoaders|ShizukuProvider|Zygote|ziparchive|WindowOnBackDispatcher|TrafficStats|CompatChangeReporter|MessageMonitor|BLASTBufferQueue|InsetsController|BufferQueueDebug|OpenGLRenderer|InputMethodManager|libcutils|Process|ProfileInstaller|Configuration|libbinder|AndroidRuntime|libhwui|dalvikvm|RenderThread|WindowManagerGlobal");
    private static final Pattern CONTROL=Pattern.compile(
        "(?:Virtual display \\d+ group=-?\\d+|虚拟屏 \\d+ · [\\p{IsHan} ]{1,15} flags=0x[0-9a-f]{1,8}|(?:fullscreen|inline) \\d{1,3} fps|Skipped \\d{1,5} frames![^\\n]*)");
    private static final Pattern KNOWN=Pattern.compile(
            "Could not (?:attach the game preview|acquire game frame|read the game frame|restore capture surface)"
            +"|Preview surface became unavailable|Display (?:group|keep-alive) unavailable"
            +"|(?:Optional virtual display window settings|Virtual display activity|Trusted keyguard dismissal) unavailable"
            +"|Unable to schedule patrol alarm; retaining the app timer|系统已投递巡检闹钟|定时触发 · 屏幕就绪=(?:true|false)");
    // Preserve diagnostic signals without raw identifiers, filenames, URLs, intent extras or arbitrary text.
    private static final Pattern SIGNAL=Pattern.compile(
            "(?i)\\b(?:ANR|SIG(?:SEGV|ABRT|BUS|ILL|FPE|KILL)|out of memory|low memory|dead object|bad file descriptor"
            +"|permission denied|access denied|not permitted|failed to (?:connect|open|load|find|initialize|allocate)"
            +"|timeout|timed out|unavailable|unsupported|connection (?:reset|closed|refused)|not found|denied"
            +"|EGL_(?:BAD_ALLOC|BAD_ACCESS|BAD_CONTEXT|BAD_DISPLAY|BAD_SURFACE|CONTEXT_LOST)"
            +"|(?:failed|error|warning|dropped|blocked|skipped|jank|abort|crash|paused|freed|GC|collection)"
            +"|(?:onCreate|onStart|onResume|onPause|onStop|onDestroy|onTrimMemory|surfaceCreated|surfaceDestroyed)"
            +"|(?:foreground|background|connected|disconnected|bindService|unbound|layout|draw|focus|render|vulkan|OpenGL)"
            +"|(?:[0-9]{1,5}(?:\\.[0-9]{1,3})?\\s?(?:ms|us|ns|KB|MB|fps)))\\b");
    private static String signals(String message){
        StringBuilder result=new StringBuilder();
        Matcher matches=SIGNAL.matcher(message);
        while(matches.find() && result.length()<160){
            if(result.length()>0)result.append(' ');
            result.append(matches.group());
        }
        String words=DebugStore.codes(message).trim();
        if(!words.equals("OTHER"))result.append(' ').append(words);
        return result.length()==0?"[filtered]":result.toString().trim();
    }
    static String parse(String raw,int pid,long notBefore){
        if(raw==null || raw.length()>16384)return null;
        Matcher m=LINE.matcher(raw);
        if(!m.matches() || !m.group(3).equals(Integer.toString(pid)))return null;
        long time=Long.parseLong(m.group(1))*1000+Integer.parseInt(m.group(2));
        if(time<notBefore)return null;
        String tag=m.group(6).trim(),message=m.group(7).trim();
        String label=TAG.matcher(tag).matches()?tag:"runtime";
        String safe=null;
        if(tag.equals("DeltaDiag") && OWN.matcher(message).matches())safe=message;
        else if((tag.startsWith("Delta") || tag.equals("GameFrames")) && KNOWN.matcher(message).matches())safe=message;
        else if(tag.equals("DeltaTask"))safe=DebugStore.safeRun(message).trim();
        else if((tag.equals("DeltaPreview") || tag.equals("DeltaControl") || tag.equals("Choreographer")) &&
                CONTROL.matcher(message).matches())safe=message.split("!",2)[0];
        if(safe==null || safe.isEmpty()){
            Matcher code=CLASS.matcher(message),frame=AT.matcher(message);
            if(frame.find())safe=frame.group();
            else if(code.find())safe=code.group().trim();
            else if(message.startsWith("FATAL EXCEPTION:"))safe="FATAL EXCEPTION";
            else safe=signals(message);
        }
        return m.group(1)+"."+m.group(2)+" "+pid+" "+m.group(4)+" "+m.group(5)+" "+label+": "+safe;
    }
}
