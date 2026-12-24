package local.delta.collector;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import org.json.JSONArray;
import org.json.JSONObject;

/** Optional integration with the independent consumer's unmodified RoundTerms and LocateOverrides. */
public final class MaaContractChecks {
    private static int count;
    private static void check(boolean ok){
        if(!ok)throw new AssertionError("interface case "+(count+1));
        count++;
    }
    private static JSONObject capture(JSONObject graph,RoundResources r,boolean wire,boolean invalid)throws Exception{
        byte[] data=r.warehouseFullTermsUtf8();
        if(invalid)data=Arrays.copyOf(data,data.length-1);
        RoundTerms terms=wire?RoundTerms.fromUtf8(r.version,r.api,data)
                :RoundTerms.fromList(r.version,r.api,r.warehouseFullTerms);
        check(r.api==RoundTerms.API);
        check(terms.fallback.isEmpty()!=invalid);
        check(invalid?terms.version.equals("builtin"):terms.version.equals(r.version));
        check(terms.warehouseFullTerms.equals(invalid?WarehouseTerms.BUILTIN:r.warehouseFullTerms));
        JSONObject record=new JSONObject().put("api",r.api).put("version",terms.version)
                .put("terms",new JSONArray(terms.warehouseFullTerms)).put("fallback",terms.fallback);
        LocateOverrides locate=new LocateOverrides(graph,terms);
        for(int width:new int[]{1280,1565,1920}){
            JSONObject override=new JSONObject(locate.forWidth(width));
            JSONObject full=override.getJSONObject("FullShort");
            check(override.getJSONObject("Full").getJSONArray("any_of").getString(0).equals("FullShort"));
            check(override.getJSONObject("FullLong").getJSONArray("expected").getString(0).equals("找不到可以容纳"));
            check(full.getJSONArray("expected").toString().equals(new JSONArray(terms.warehouseFullTerms).toString()));
            check(full.getJSONArray("roi").getInt(0)==555+(width-1280)/2);
            check(!override.has("WaitFull") && !override.has("NavClick"));
            record.put(Integer.toString(width),override);
        }
        return record;
    }
    public static void main(String[] args)throws Exception{
        JSONObject graph=new JSONObject(new String(Files.readAllBytes(Paths.get(args[0])),StandardCharsets.UTF_8));
        JSONObject frames=new JSONObject();
        try(LocalRelease mirror=new LocalRelease();LocalRelease r2=new LocalRelease()){
            ResourceStore store=new ResourceStore(Paths.get(args[1]),mirror.mirror(Paths.get(args[2])));
            r2.cloudMirror(Paths.get(args[2]));
            mirror.signature[0]^=1;
            RecognitionResources host=new RecognitionResources(store,new ResourceMirrors(mirror.client,r2.cloud),Runnable::run);
            try(RoundResources a=host.acquireRound("A")){
                frames.put("builtin",capture(graph,a,false,false));
                frames.put("roundA",capture(graph,a,true,false));
                check(host.control(RecognitionResources.Control.ENABLE) && host.check(true));
                check(host.status().state.pending.version==1 && a.version.equals("builtin"));
                frames.put("pinnedA",capture(graph,a,false,false));
            }
            try(RoundResources b=host.acquireRound("B")){
                check(b.version.equals("1") && b.warehouseFullTerms.size()==5 && b.source.contains("Cloudflare"));
                frames.put("roundB",capture(graph,b,false,false));
                frames.put("wireB",capture(graph,b,true,false));
                frames.put("invalid",capture(graph,b,true,true));
                check(host.control(RecognitionResources.Control.BUILTIN));
                frames.put("pinnedB",capture(graph,b,false,false));
            }
            try(RoundResources c=host.acquireRound("C")){
                check(c.version.equals("builtin"));
                frames.put("rollback",capture(graph,c,true,false));
            }
        }
        frames.put("assertions",count);
        Files.write(Paths.get(args[3]),frames.toString(2).getBytes(StandardCharsets.UTF_8));
        System.out.println("PASS host -> consumer assertions="+count+" GitHub bad signature -> R2, List, UTF-8, ROI, WaitFull reference, bad wire, round A/B and restore");
    }
}
