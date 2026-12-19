package local.delta.collector;

import android.graphics.Bitmap;
import android.os.SystemClock;

/** Simulated game. All taps outside the expected controls fail the replay. */
final class SheetRetryChecks {
    static final class Host extends Main {
        final String mode;
        int center,left;
        long first;
        Host(String mode,int dept){
            super(mode.equals("budget")?"under":"exact",dept);
            this.mode=mode;
        }
        @Override boolean nativeMode(){return "native".equals(mode);}
        @Override Bitmap taskFrame(long[] stamp)throws Exception{
            if(center>0 && page.equals("REFILL") && SystemClock.now-first>=3000){
                if(mode.equals("slow"))page="SHEET";
                if(mode.equals("changed"))Bitmap.selected=0;
                if(mode.equals("button"))page="START";
            }
            return super.taskFrame(stamp);
        }
        @Override void taskTap(int x,int y)throws CollectTask.FrameChanged{
            if(page.equals("REFILL") && y==662){
                if(x==1110-Bitmap.off){
                    if(++center!=1)throw new AssertionError("duplicate center");
                    first=SystemClock.now;
                    if(!mode.equals("normal"))return;
                }else if(x==1004-Bitmap.off){
                    if(center!=1 || ++left!=1 || SystemClock.now-first<4000)
                        throw new AssertionError("unexpected fallback");
                    if(!mode.equals("blocked"))page="SHEET";
                    return;
                }
            }
            super.taskTap(x,y);
        }
    }
    static void run()throws Exception{
        int checks=0;
        for(int dept=0;dept<4;dept++)for(int offset:new int[]{0,52,112})
            for(String mode:new String[]{"normal","slow","drop","blocked","native","changed","button","budget","wrong","timeout"}){
                Bitmap.off=offset;
                Host h=new Host(mode,dept);
                LineReader reader=new LineReader(){
                    @Override String read(Bitmap b,int x,int y,int w,int height){
                        if(h.center>0 && b.page.equals("REFILL") && (x==518+Bitmap.off || x==501+Bitmap.off)){
                            if(mode.equals("wrong"))return "其他物品";
                            if(mode.equals("timeout"))SystemClock.now+=16000;
                            if(mode.equals("slow"))throw new AssertionError("early recipe recheck");
                        }
                        return super.read(b,x,y,w,height);
                    }
                };
                String result=new CollectTask(h,reader,new TaskTrace()).run(false,false);
                int retry=mode.matches("drop|blocked|budget")?1:0;
                int buy=mode.matches("normal|slow|drop")?1:0;
                if(h.center!=1 || h.left!=retry || h.paid!=buy || h.orders!=buy)
                    throw new AssertionError(mode+"/"+dept+"/"+offset+" taps="+h.center+","+h.left
                            +" paid="+h.paid+" orders="+h.orders+" "+result+" "+h.steps);
                checks++;
            }
        Bitmap.off=0;
        System.out.println("PASS "+checks+" sheet opening checks");
    }
}
