package local.delta.collector;

public final class StartupChecks {
    static int count;
    static void check(boolean value){if(!value)throw new AssertionError("case "+count);count++;}
    public static void main(String[] args)throws Exception{
        VirtualStart watch=new VirtualStart();
        watch.opened(500);
        check(watch.inspect(14999,false)==VirtualStart.WAITING);
        check(watch.inspect(15500,false)==VirtualStart.WARN);
        watch.opened(17600);
        check(watch.inspect(32600,false)==VirtualStart.RECHECK);
        check(watch.inspect(47600,false)==VirtualStart.RECHECK);
        check(watch.inspect(62600,false)==VirtualStart.WAITING);
        check(watch.inspect(120499,false)==VirtualStart.WAITING);
        check(watch.inspect(120500,false)==VirtualStart.FAILED);
        check(watch.retries()==3);
        for(int good=0;good<60;good++){
            int warnings=0;
            watch=new VirtualStart();watch.opened(0);
            for(int step=0;step<=good;step++){
                int action=watch.inspect(step*1000,step==good);
                if(action==VirtualStart.WARN){warnings++;}
                check(action==(step==good?VirtualStart.READY:step==15?VirtualStart.WARN:
                        step==30||step==45?VirtualStart.RECHECK:VirtualStart.WAITING));
            }
            check(warnings==(good>15?1:0));
        }
        check(!VirtualStart.content(0,2304) && !VirtualStart.content(4,2304) && VirtualStart.content(80,2304));
        String pkg="com.tencent.tmgp.dfm";
        String dead="Display #0 (activities from top to bottom):\n    * Hist  #0: ActivityRecord{abc u0 "+pkg+"/.Main t1}\n"
                +"      app=null\n      state=DESTROYED\n      mVisibleRequested=false mVisible=false\n      nowVisible=false\n";
        check(DisplayOccupancy.state(dead,pkg,false)==1);
        check(DisplayOccupancy.state(dead.replace("app=null","app=ProcessRecord{abc}"),pkg,false)==2);
        check(DisplayOccupancy.state(dead.replace("nowVisible=false","nowVisible=true"),pkg,false)==2);
        check(DisplayOccupancy.state(dead.replace("DESTROYED","RESUMED"),pkg,false)==2);
        check(DisplayOccupancy.state(dead.replace("app=null",""),pkg,false)==2);
        check(DisplayOccupancy.state(dead.replace("#0 ","#7 "),pkg,false)==0);
        check(DisplayOccupancy.state(dead.replace("#0 ","#7 "),pkg,true)==1);
        check(!DisplayOccupancy.processExists("NAME\ninit\n"+pkg+".other",pkg));
        check(DisplayOccupancy.processExists("NAME\ninit\n"+pkg+":ue",pkg));
        check(DisplayOccupancy.processExists("",pkg));
        String focus="FocusedDisplayId: 0\ndisplayId=0, name='test'\n";
        String stop="name=abc DeltaNativeStop, displayId=0, inputConfig=NOT_FOCUSABLE, touchableRegion=[1450,0][1750,105], ownerUid=10599,\n";
        String game="name=test, displayId=0, inputConfig=0x0, frame=[0,0][3200,1440]";
        int[] tap={1600,800,1600,800};
        check(NativeLayers.clear(focus+stop+game,"test",3200,1440,1,tap,10599));
        check(!NativeLayers.clear(focus+stop+game,"test",3200,1440,1,tap,10000));
        check(!NativeLayers.clear(focus+stop.replace("DeltaNativeStop","another")+game,"test",3200,1440,1,tap,10599));
        check(!NativeLayers.clear(focus+stop.replace("[1450,0]","[1450,22]")+game,"test",3200,1440,1,tap,10599));
        check(!NativeLayers.clear(focus+stop+game,"test",3200,1440,1,new int[]{1600,70,1600,70},10599));
        System.out.println(count+" startup and overlay checks passed");
    }
}
