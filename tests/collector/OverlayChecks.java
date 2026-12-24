package local.delta.collector;
import java.nio.file.*;
import org.json.JSONObject;

public final class OverlayChecks{
    static int checks;
    static void ok(boolean v){if(!v)throw new AssertionError("overlay "+checks);checks++;}
    public static void main(String[] args)throws Exception{
        GameData data=GameData.parse(Files.readAllBytes(Paths.get(args[0])));
        for(int w:new int[]{1280,1565,1920}){
            int[] pixels=new int[w*720];
            Round.Frame f=new Round.Frame(1,1,"Unknown","----",new long[4],w,0,0);
            EntryMap.Graph graph=(node,roi)->new EntryMap.Hit("CraftText",0,0,roi.contains(",460,")?"知道了":"活动提示");
            EntryMap.View notice=EntryMap.resourceNotice(f,pixels,graph,data);
            ok(notice.is("ResourceNotice") && notice.x==w/2 && notice.y==485);
            ok(EntryMap.resourceNotice(f,pixels,graph,GameData.BUILTIN)==null);
            for(String bad:new String[]{"","确认","活动提","中止制造","网络错误"})
                ok(EntryMap.resourceNotice(f,pixels,(node,roi)->new EntryMap.Hit("CraftText",0,0,
                    roi.contains(",460,")?"知道了":bad),data)==null);
            EntryFlow nav=new EntryFlow(0,Round.Mode.ONCE,null);
            nav.data=data;
            ok(nav.step(1,notice,false)==EntryFlow.Move.TAP);
            nav.ack(2,Pending.Send.SENT);
            for(int t:new int[]{810,852}){
                Round.Frame more=new Round.Frame(t,t,"Unknown","----",new long[4],w,0,0);
                EntryFlow.Move move=nav.step(t,EntryMap.resourceNotice(more,pixels,graph,data),false);
                ok(move==(t==810?EntryFlow.Move.WAIT:EntryFlow.Move.TAP));
            }
            String changed=EntryMap.adjust("{\"NavPlay\":{\"roi\":[1,2,3,4]},\"NavBack\":{\"threshold\":0.6}}",w,data);
            JSONObject json=new JSONObject(changed);
            ok(json.getJSONObject("NavPlay").getJSONArray("roi").getInt(0)==w/2-610);
            ok(json.getJSONObject("NavPlay").getDouble("threshold")==0.74 && json.getJSONObject("NavBack").getDouble("threshold")==0.6);
            GameData.Notice marker=new GameData.Notice("提醒通知|-80,200,160,80|关闭|-60,500,120,50|ff00ff00ff00ff00ff00ff00ff00ff00|90");
            ok(!marker.matches(pixels,w));
            for(int y=200;y<280;y++)java.util.Arrays.fill(pixels,y*w+w/2-80,y*w+w/2,0xffffff);
            ok(marker.matches(pixels,w));
            for(int mask:new int[]{15,7,5,4}){
                Round r=new Round(Round.Mode.ONCE,mask,null,0,data);
                Round.Frame cards=new Round.Frame(1,1,"Overview","RRRR",new long[4],w,0,0);
                ok(EntryMap.resourceNotice(cards,pixels,graph,data)==null);
                ok(r.step(1,cards)==Round.Action.CLAIM && r.station==(mask==15?3:mask==7?1:mask==5?0:2));
            }
        }
        System.out.println("PASS game overlay "+checks+" checks at 1280/1565/1920, notice, mask, cooldown, ROI, order and enabled stations");
    }
}
