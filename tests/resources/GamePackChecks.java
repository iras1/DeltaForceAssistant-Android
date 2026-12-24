package local.delta.collector;

import java.nio.file.*;
import java.security.KeyPair;
import java.util.*;
import static local.delta.collector.RecognitionResources.Control.*;

public final class GamePackChecks {
    static int n;
    static void check(boolean ok){if(!ok)throw new AssertionError("game package check "+n);n++;}
    public static void main(String[] args)throws Exception{
        KeyPair key=ResourcePackager.ephemeral();
        byte[] bytes=Files.readAllBytes(Paths.get(args[0]));
        Path path=Paths.get(args[1]);
        long id=2026122501L;
        ResourcePack.Verifier trust=new ResourcePack.Verifier(key.getPublic().getEncoded(),25,"test");
        try(LocalRelease github=new LocalRelease();LocalRelease cloud=new LocalRelease()){
            github.failStatus=503;
            cloud.set(key,id,bytes);
            ResourceMirrors mirrors=new ResourceMirrors(github.client,cloud.cloud);
            ResourceStore store=new ResourceStore(path,trust);
            RecognitionResources h=new RecognitionResources(store,mirrors,Runnable::run);
            check(h.control(ENABLE));
            try(RoundResources old=h.acquireRound("A")){
                check(h.check(true));
                check(h.status().state.pending.version==id && old.game==GameData.BUILTIN);
                check(h.status().state.active==ResourcePack.BUILTIN);
            }
            check(h.status().state.active.displayVersion().equals("2026.12.25.01"));
            check(h.status().state.active.origin==ResourcePack.Origin.R2);
            RecognitionResources restarted=new RecognitionResources(new ResourceStore(path,trust),mirrors,Runnable::run,ResourceChecks.spacedChecks());
            try(RoundResources active=restarted.acquireRound("B")){
                GameData data=active.game;
                check(data.season.recipes.get(0).get("样例物品").equals("样例材料*2,合金*1"));
                check(Arrays.equals(data.season.merge(0,new String[]{"旧配方","样例物品"}),new String[]{"旧配方","样例物品"}));
                check(data.season.merge(1,new String[0])[0].equals("样例子弹"));
                check(data.season.aliases.get(0).get("样例物晶").equals("样例物品"));
                check(data.notices.size()==1 && data.navigation.size()==2 && data.terms.size()==5);
                check(data.order.equals("3102") && data.poll==130 && data.repeat==850 && data.modeRepeat==1800);
                try{data.season.recipes.get(0).clear();throw new AssertionError();}catch(UnsupportedOperationException expected){}
                String[] bad={"\"stationOrder\":\"0113\"","\"stationOrder\":\"321\"","\"entryRepeatMs\":1",
                    "\"entryPollMs\":9999","\"navigation\":[\"NavPlay|-400,620,20,40|80\"]",
                    "\"navigation\":[\"NavBack|-400,520,240,50|80\"]","\"navigation\":[\"NavWar|-640,0,480,99|0\"]",
                    "\"notices\":[\"活动提示|-180,220,360,48|购买|-75,460,150,50\"]",
                    "\"notices\":[\"活动提示|-180,220,360,48|关闭|-75,460,150,50|abc|80\"]",
                    "\"recipes\":[\"1|物品|材料*0\"]","\"recipes\":[\"1|物品|材料*1,材料*2\"]",
                    "\"recipes\":[\"4|物品|\"]","\"recipes\":[\"1|物品|\",\"1|物品|\"]",
                    "\"aliases\":[\"1|物品|其他\",\"1|其他|物品\"]","\"recipes\":[\"1|物品|\"],\"aliases\":[\"1|物品|其他\"]",
                    "\"script\":\"x\"","\"url\":\"https://example.invalid\"","\"path\":\"../abc\"","\"budget\":1"};
                for(String field:bad){
                    cloud.set(key,id+1,("{\"additionalTerms\":[],"+field+"}").getBytes("UTF-8"));
                    check(restarted.check(true));
                    check(restarted.status().state.pending==null && restarted.status().state.highest==id);
                }
                github.failStatus=0;cloud.failStatus=503;
                github.set(key,id+1,"{\"additionalTerms\":[]}".getBytes("UTF-8"));
                check(restarted.check(true));
                check(restarted.status().state.pending.version==id+1 && active.game==data);
            }
            check(restarted.status().state.active.game.season.recipes.get(0).isEmpty());
            check(restarted.control(PREVIOUS) && restarted.status().state.active.version==id);
            check(!restarted.status().state.active.game.season.recipes.get(0).isEmpty());
            check(restarted.control(BUILTIN) && restarted.status().state.active.game==GameData.BUILTIN);
        }
        System.out.println("PASS v2 signed fixture "+n+" checks incl 19 invalid signed overlays, R2 -> GitHub, restart, leases, rollback");
    }
}
