package local.delta.collector;

/** History alone is insufficient if a destroyed activity no longer has a process or window. */
final class DisplayOccupancy {
    static final int CLEAR=0,HISTORY=1,BUSY=2;
    static int state(String dump,String pkg,boolean nativeMode){
        int value=CLEAR;
        for(String block:dump.split("(?m)^Display #")){
            if(!block.matches("(?s)^[0-9]+ .*") || block.startsWith("0 ")==nativeMode)continue;
            for(String record:block.split("(?m)^\\s*\\* Hist")){
                String first=record.split("\n",2)[0];
                if(!first.contains(" "+pkg+"/"))continue;
                if(!record.contains("app=null") || record.contains("app=ProcessRecord")
                        || !(record.contains("state=DESTROYED") || record.contains("state=STOPPED"))
                        || !record.contains("mVisibleRequested=false") || !record.contains("nowVisible=false")
                        || record.contains("mVisible=true") || record.contains("mVisibleRequested=true"))return BUSY;
                value=HISTORY;
            }
        }
        return value;
    }
    static boolean processExists(String names,String pkg){
        if(!names.startsWith("NAME") || !names.contains("\n"))return true;
        for(String name:names.split("\n"))
            if(name.trim().equals(pkg) || name.trim().startsWith(pkg+":"))return true;
        return false;
    }
}
