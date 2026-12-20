package local.delta.collector;

import android.graphics.Bitmap;
import android.os.SystemClock;

/** All commands are simulated. No Android device or transactions. */
final class StartPointChecks {
    static final class Host extends Main {
        final boolean nativeScreen;
        final String mode;
        int attempts;
        long first,second,last;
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
            Bitmap b=super.taskFrame(stamp);
            if(attempts>0 && page.equals("START")){
                if(mode.equals("old"))stamp[1]=first;
                if(mode.equals("frozen"))stamp[0]=99;
                if(mode.equals("cover") && SystemClock.now-first<4100)return new Bitmap("UNKNOWN");
                if(mode.equals("shift") && attempts==1)Bitmap.off=78;
            }
            return b;
        }
        @Override void taskTap(int x,int y)throws CollectTask.FrameChanged{
            if(page.equals("START") && y==662){
                if(x!=(++attempts%2==1?1110:1004)-Bitmap.off)
                    throw new AssertionError("start count or location: "+mode+"/"+attempts+" "+x+","+y);
                if(attempts>1 && (SystemClock.now-last<4000 || SystemClock.now-first>=30000))
                    throw new AssertionError("start deadline "+mode);
                last=SystemClock.now;
                if(attempts==1){
                    first=SystemClock.now;
                    if(mode.equals("slow")){orders++;return;}
                    if(mode.equals("reject")){refused++;throw new CollectTask.FrameChanged();}
                    if(!mode.matches("normal|refill|refused"))return;
                }else{
                    if(attempts==2)second=SystemClock.now;
                    if(mode.equals("cover") && last-first<4600)throw new AssertionError("covered");
                    if(mode.equals("blocked"))return;
                    if(mode.equals("reject") && attempts==2){refused++;throw new CollectTask.FrameChanged();}
                    if(mode.equals("refillDrop") && attempts<4)return;
                    if(!mode.matches("drop|refillDrop|late|reject|cover|shift"))throw new AssertionError("unsafe retry "+mode);
                    orders++;
                    if(!mode.equals("late"))page="MAKING";
                    return;
                }
            }
            super.taskTap(x,y);
        }
    }
    static void run()throws Exception{
        int n=0;
        for(boolean nativeScreen:new boolean[]{false,true})for(int dept=0;dept<4;dept++)
            for(int dx:new int[]{0,52,112})for(String mode:new String[]{"normal","refill","slow","refused","blocked","drop","refillDrop","late","stop","changed","other","reject","old","frozen","cover","shift"}){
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
                int tries=mode.equals("refillDrop")?4:mode.equals("reject")?3:mode.matches("drop|late|cover|shift")?2:1;
                int expected=mode.matches("normal|refill|slow") || tries>1?1:0;
                if((mode.equals("blocked")?h.attempts<6 || h.last-h.first<24000:h.attempts!=tries)
                        || h.orders!=expected || h.paid!=(mode.startsWith("refill")?1:0)
                        || Production.confirmed!=expected || h.refused!=(mode.equals("refused")?1:mode.equals("reject")?2:0)
                        || mode.matches("frozen|old") && !result.contains("未读取到新画面"))
                    throw new AssertionError(mode+"/"+nativeScreen+"/"+dept+"/"+dx+" "+result+" "+h.steps+" attempts="+h.attempts+" elapsed="+(h.last-h.first));
                n++;
            }
        Bitmap.off=0;
        System.out.println("PASS "+n+" start checks (native + virtual)");
    }
}
