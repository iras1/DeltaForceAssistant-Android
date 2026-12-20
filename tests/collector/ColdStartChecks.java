package local.delta.collector;

import android.graphics.Bitmap;
import java.io.IOException;
import java.util.*;

/** No touch or real account. Scripted frames use the same CollectTask as the app. */
final class ColdStartChecks {
    private static final class Labels extends LineReader {
        int wordCenter(String s){return s.equals("进入游戏")?640:super.wordCenter(s);}
        String read(Bitmap b,int x,int y,int w,int h){
            if(b.page.equals("CONFIRM") || b.page.equals("OTHER_MODE") || b.page.equals("NO_BORDER")){
                if(x==171 && y==72)return b.page.equals("OTHER_MODE")?"全面战场":"烽火地带";
                if((x==520 && y==478) || (x==575 && y==485))return "进入游戏";
                return "";
            }
            return super.read(b,x,y,w,h);
        }
    }
    private static final class Replay extends Main {
        private final String[] pages;
        private final List<String> taps=new ArrayList<>();
        private int stage,seen,changed;
        private long refusedAt=-1;
        Replay(String name,String... pages){
            super(name,0);this.pages=pages;waitForGame=true;
        }
        @Override Bitmap taskFrame(long[] stamp)throws Exception{
            if(++frame>240)throw new AssertionError("unexpected loop");
            if(scenario.equals("captureFailure") && frame==5)throw new IOException("capture failed");
            page=frame<=3?"MULTI":pages[stage];
            stamp[0]=scenario.equals("sameFrame")?1:frame;
            stamp[1]=android.os.SystemClock.now;
            if(frame>3)seen++;
            return new Bitmap(page);
        }
        @Override void taskTap(int x,int y)throws CollectTask.FrameChanged{
            if(page.equals("HOME") && x==28+Bitmap.off && y==31){
                taps.add("BACK");
                throw new CollectTask.FrameChanged();
            }
            if(seen<2 || frame<=refusedAt+1)throw new AssertionError("not stable");
            int dx=Bitmap.off;
            boolean match=page.equals("MODE") && x==195+dx && y==650
                    || page.equals("CONFIRM") && x==640 && y==503
                    || page.equals("AD") && x==800+dx && y==471
                    || page.equals("LOBBY") && x==575+dx && y==666;
            if(!match)throw new AssertionError(scenario+" "+page+" unsafe tap "+x+","+y);
            if(scenario.equals("moving") || scenario.equals("recover") && changed==0){
                changed++;refusedAt=frame;throw new CollectTask.FrameChanged();
            }
            taps.add(page);seen=0;
            if(++stage>=pages.length)throw new AssertionError("unexpected action "+taps);
        }
        @Override void taskRecipeScroll(int... args){throw new AssertionError("unexpected swipe");}
    }
    private static int checks;
    private static void verify(String name,boolean success,String expected,String... frames)throws Exception{
        Replay m=new Replay(name,frames);
        String result=new CollectTask(m,new Labels(),new TaskTrace()).run(true,true);
        if(success)expected+=",BACK";
        if(result.startsWith("流程测试成功")!=success || !String.join(",",m.taps).equals(expected)
                || Production.confirmed!=0 || name.equals("moving") && m.changed!=3
                || name.equals("recover") && m.changed!=1 || name.equals("timeout") && !result.contains("加载超时"))
            throw new AssertionError(name+" offset="+Bitmap.off+" "+m.taps+" "+result);
        checks++;
    }
    static void run()throws Exception{
        for(int dx:new int[]{0,57,69,100,112,163,224}){
            Bitmap.off=dx;
            verify("ordinary",true,"MODE,LOBBY","MODE","LOBBY","HOME");
            verify("first",true,"AD,MODE,CONFIRM,LOBBY","AD","MODE","CONFIRM","LOBBY","HOME");
            verify("direct",true,"CONFIRM,LOBBY","CONFIRM","LOBBY","HOME");
            verify("after",true,"MODE,AD,LOBBY","MODE","AD","LOBBY","HOME");
            verify("other",false,"","OTHER_MODE");
            verify("noOutline",false,"","NO_BORDER");
            verify("sameFrame",false,"","MODE");
            verify("timeout",false,"","MULTI");
            verify("captureFailure",false,"","MODE");
            verify("recover",true,"MODE,LOBBY","MODE","LOBBY","HOME");
            verify("moving",false,"","MODE");
            verify("duplicate",false,"CONFIRM,AD","CONFIRM","AD","CONFIRM");
        }
        System.out.println("PASS "+checks+" entry navigation and interruption checks");
    }
}
