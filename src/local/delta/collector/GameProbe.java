package local.delta.collector;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;

/** Read-only, target-scoped summaries. Never return raw dumps, window titles or layer names. */
final class GameProbe {
    private static final String DUMP="/system/bin/dumpsys";
    private final String pkg;
    private final Pattern target;
    GameProbe(String pkg){
        this.pkg=pkg;
        target=Pattern.compile("(?<![\\w.])"+Pattern.quote(pkg)+"(?![\\w.])");
    }
    private boolean matches(String s){return target.matcher(s).find();}
    private static String read(Process process)throws IOException{
        StringBuilder data=new StringBuilder();
        try(Reader in=new InputStreamReader(process.getInputStream(),"UTF-8")){
            char[] buf=new char[4096];
            for(int n;(n=in.read(buf))!=-1;){
                if(data.length()+n>2097152)throw new IOException();
                data.append(buf,0,n);
            }
        }
        return data.toString();
    }
    private static String run(String... args){
        Process p=null;
        try{
            p=new ProcessBuilder(args).redirectErrorStream(true).start();
            final Process process=p;
            FutureTask<String> output=new FutureTask<>(()->read(process));
            Thread t=new Thread(output,"display-probe");t.setDaemon(true);t.start();
            String s=output.get(1600,TimeUnit.MILLISECONDS);
            if(!p.waitFor(200,TimeUnit.MILLISECONDS))return null;
            if(p.exitValue()!=0 && !(args[0].endsWith("pidof") && p.exitValue()==1 && s.trim().isEmpty()))return null;
            if(s.contains("Permission Denial")||s.contains("Permission denied")||s.contains("DUMP TIMEOUT")
                    ||s.contains("Can't find service")||s.contains("Unknown command"))return null;
            return s;
        }catch(Exception unavailable){return null;}
        finally{if(p!=null && p.isAlive())p.destroyForcibly();}
    }
    private static String dump(String... args){
        String[] a=new String[args.length+3];a[0]=DUMP;a[1]="-t";a[2]="1";
        System.arraycopy(args,0,a,3,args.length);
        return run(a);
    }
    private static final Pattern DISPLAY=Pattern.compile("^Display(?: #|: mDisplayId=| Id=)(\\d+)");
    String windows(String text,boolean focus){
        if(text==null)return "unknown";
        Set<String> hits=new LinkedHashSet<>();
        String id="?";boolean seen=false;
        for(String line:text.split("\n")){
            String s=line.trim();
            Matcher m=DISPLAY.matcher(s);
            if(m.find()){id=m.group(1);continue;}
            if(focus){
                if(!s.startsWith("mCurrentFocus="))continue;
                seen=true;
                if(matches(s))hits.add(id);
            }else{
                if(!s.contains("ActivityRecord{") || !s.contains("/"))continue;
                seen=true;
                if(!matches(s))continue;
                if(s.startsWith("mResumedActivity") || s.startsWith("topResumedActivity"))hits.add(id+":resumed");
                else if(s.contains("Hist #")||s.contains("Hist  #")||s.startsWith("* Hist"))hits.add(id+":task");
            }
        }
        return hits.isEmpty()?(seen?"notObserved":"unknown"):hits.toString();
    }
    private static String value(String data,String pattern){
        Matcher m=Pattern.compile(pattern).matcher(data);return m.find()?m.group(1):"?";
    }
    String exit(String data){
        if(data==null || !data.contains("ACTIVITY MANAGER PROCESS EXIT INFO"))return "unknown";
        for(String item:data.split("ApplicationExitInfo #\\d+:")){
            if(!Pattern.compile("\\bprocess="+Pattern.quote(pkg)+"\\s").matcher(item).find())continue;
            return "historical time="+value(item,"timestamp=(\\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d(?:\\.\\d+)?)")
                    +" pid="+value(item,"\\bpid=(\\d+)")+" reason="+value(item,"\\breason=(\\d+)")
                    +" subreason="+value(item,"subreason=(\\d+)")+" status="+value(item,"status=(-?\\d+)");
        }
        return "noMainRecord";
    }
    static String latency(String data){
        if(data==null)return "unknown";
        int count=0;long newest=0;
        for(String row:data.split("\n")){
            String[] c=row.trim().split("\\s+");
            if(c.length!=3)continue;
            try{
                long present=Long.parseLong(c[1]);
                if(present>0 && present<Long.MAX_VALUE){count++;newest=Math.max(newest,present);}
            }catch(NumberFormatException ignored){}
        }
        return count==0?"noTiming":"samples="+count+" lastPresentNs="+newest;
    }
    List<String> layers(String all){
        List<String> found=new ArrayList<>();
        if(all!=null)for(String s:all.split("\n")){
            if(!matches(s)||s.length()>512||s.contains("InputSink")||s.contains("ActivityRecord{")
                    ||s.contains("animation-leash")||s.contains("Background for")||s.contains("Bounds for"))continue;
            if(s.startsWith("RequestedLayerState{")){
                Matcher m=Pattern.compile("^RequestedLayerState\\{(.+?#\\d+)(?:\\s|\\})").matcher(s);
                if(!m.find())continue;
                s=m.group(1);
            }
            if(s.startsWith("-") || !matches(s))continue;
            if(s.contains("SurfaceView")||s.contains("BLAST"))found.add(0,s);else found.add(s);
        }
        return found;
    }
    String sample(int expected){
        long start=System.nanoTime();
        String pid=run("/system/bin/pidof",pkg);
        StringBuilder result=new StringBuilder("game.probe expectedDisplay=").append(expected)
                .append(" mainPid=").append(pid==null?"unknown":pid.trim().isEmpty()?"absent":value(pid,"^(\\d+)"));
        result.append(" activityDisplays=").append(windows(dump("activity","activities"),false));
        result.append(" focusedDisplays=").append(windows(dump("window","displays"),true));
        String all=dump("SurfaceFlinger","--list");
        List<String> layers=layers(all);
        result.append(" gameLayers=").append(all==null||all.trim().isEmpty()?"unknown":layers.size());
        for(int i=0;i<Math.min(2,layers.size());i++){
            String name=layers.get(i);
            result.append(" layer").append(i).append(name.contains("SurfaceView")?"(surface)":"(window)")
                    .append("[").append(latency(dump("SurfaceFlinger","--latency",name))).append("]");
        }
        String gfx=dump("gfxinfo",pkg);
        result.append(" hwuiFrames=").append(gfx==null?"?":value(gfx,"Total frames rendered:\\s*(\\d+)"));
        result.append(" exit=").append(exit(dump("activity","exit-info",pkg)));
        return result.append(" probeMs=").append((System.nanoTime()-start)/1000000).toString();
    }
}
