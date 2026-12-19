package local.delta.collector;

import android.graphics.Bitmap;
import android.os.SystemClock;

/** All commands are simulated. No Android device or transactions. */
final class StartPointChecks {
    static final class Host extends Main {
        final boolean nativeScreen;
        final String mode;
        int attempts;
        long first,second,back;
        Host(int dept,boolean nativeScreen,String mode){
            super(mode.startsWith("refill")?"exact":mode.equals("refused")?"refusedStart":"empty",dept);
            this.nativeScreen=nativeScreen;
            this.mode=mode;
        }
        @Override boolean nativeMode(){return nativeScreen;}
        @Override Bitmap taskFrame(long[] stamp)throws Exception{
            if(attempts>0 && page.equals("START")){
                if(mode.equals("slow") && SystemClock.now-first>=3900)page="MAKING";
                if(mode.equals("changed") && SystemClock.now-first>=3000)Bitmap.selected=0;
                if(mode.equals("late") && second>0 && SystemClock.now-second>=3800)page="MAKING";
            }
            return super.taskFrame(stamp);
        }
        @Override void taskTap(int x,int y)throws CollectTask.FrameChanged{
            if(page.equals("START") && y==662){
                if(++attempts>2 || x!=(attempts==1?1110:1004)-Bitmap.off)
                    throw new AssertionError("start count or location: "+x+","+y);
                if(attempts==1){
                    first=SystemClock.now;
                    if(mode.equals("slow")){orders++;return;}
                    if(!mode.matches("normal|refill|refused"))return;
                }else{
                    second=SystemClock.now;
                    if(nativeScreen || second-first<4000 || second-first>5500)
                        throw new AssertionError("unexpected retry "+(second-first));
                    if(mode.equals("blocked"))return;
                    if(!mode.matches("drop|refillDrop|late"))throw new AssertionError("unsafe retry "+mode);
                    orders++;
                    if(!mode.equals("late"))page="MAKING";
                    return;
                }
            }
            if(page.equals("START") && y==31)back=SystemClock.now;
            super.taskTap(x,y);
        }
    }
    static void run()throws Exception{
        int n=0;
        for(boolean nativeScreen:new boolean[]{false,true})for(int dept=0;dept<4;dept++)
            for(int dx:new int[]{0,52,112})for(String mode:new String[]{"normal","refill","slow","refused","blocked","drop","refillDrop","late","stop","changed","other"}){
                Bitmap.off=dx;
                Host h=new Host(dept,nativeScreen,mode);
                LineReader reader=new LineReader(){
                    @Override String read(Bitmap b,int x,int y,int w,int height){
                        if(h.attempts>0 && b.page.equals("START")){
                            long age=SystemClock.now-h.first;
                            // A transient stop label must disarm the fallback even without a clock.
                            if(mode.equals("stop") && y==571 && age<1300)return "";
                            if(mode.equals("stop") && y==637 && age<1300)return "中止制造";
                            if(mode.equals("other") && (x==518+dx || x==501+dx))return "其他物品";
                        }
                        return super.read(b,x,y,w,height);
                    }
                };
                String result=new CollectTask(h,reader,new TaskTrace()).run(false,false);
                boolean retry=!nativeScreen && mode.matches("blocked|drop|refillDrop|late");
                int expected=mode.matches("normal|refill|slow") || retry&&!mode.equals("blocked")?1:0;
                if(h.attempts!=(retry?2:1) || h.orders!=expected || h.paid!=(mode.startsWith("refill")?1:0)
                        || Production.confirmed!=expected || h.refused!=(mode.equals("refused")?1:0)
                        || retry && mode.equals("blocked") && (h.back-h.second<4000 || h.back-h.second>7000))
                    throw new AssertionError(mode+"/"+nativeScreen+"/"+dept+"/"+dx+" "+result+" "+h.steps+" delay="+(h.back-h.second));
                n++;
            }
        Bitmap.off=0;
        System.out.println("PASS "+n+" start checks (native + virtual)");
    }
}
