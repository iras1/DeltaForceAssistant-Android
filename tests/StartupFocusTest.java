package local.delta.collector;

import static local.delta.collector.StartupFocus.*;
import static local.delta.collector.StartupFocus.Decision.*;

public final class StartupFocusTest {
    static int count;
    static void check(boolean ok){
        if(!ok)throw new AssertionError("check "+(count+1));
        count++;
    }
    public static void main(String[] args)throws Exception{
        check(classify("game","0",null,null,false)==UNKNOWN);
        check(classify("game","99",null,null,true)==OTHER);
        check(classify("game","99","game","0",true)==WRONG_USER);
        check(classify("game","99","game","99",true)==GAME);
        check(classify("game","0","overlay","0",false)==OTHER);
        StartupFocus f=new StartupFocus();
        check(f.observe(GAME,10,true)==READ);
        check(f.observe(UNKNOWN,10,false)==READ);
        check(f.observe(WRONG_USER,10,false)==STOP);
        check(f.observe(OTHER,100,false)==WAIT);
        check(f.observe(GAME,200,false)==WAIT);
        check(f.observe(UNKNOWN,300,false)==WAIT);
        check(f.observe(GAME,400,false)==WAIT);
        check(f.observe(GAME,600,false)==READ);
        check(f.remaining(700)==9400);
        f=new StartupFocus();
        check(f.observe(OTHER,1000,true)==WAIT);
        check(f.observe(OTHER,10999,true)==WAIT);
        check(f.observe(GAME,11000,true)==STOP);
        String name="aaa game/.Game";
        String start="FocusedDisplayId: 0\ndisplayId=0, name='"+name+"'\n";
        String game="name="+name+", id=7, displayId=0, inputConfig=0x0, frame=[0,0][2400,1080]";
        String overlay="name=other, displayId=0, inputConfig=NOT_FOCUSABLE, ownerUid=10001\n";
        check(NativeLayers.clear(start+game,name,2400,1080,1,null));
        check(!NativeLayers.clear(start+overlay+game,name,2400,1080,1,null));
        for(String bad:new String[]{start,start+overlay.replace("NOT_FOCUSABLE","0x0")+game,
                start.replace("Id: 0","Id: 1")+game,start+game.replace("aaa","bbb")}){
            try{NativeLayers.clear(bad,name,2400,1080,1,null);throw new AssertionError("unsafe");}
            catch(NativeLayers.Unsettled expected){count++;}
        }
        System.out.println("StartupFocusTest "+count+" passed");
    }
}
