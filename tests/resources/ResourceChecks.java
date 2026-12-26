package local.delta.collector;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import local.delta.collector.RecognitionResources.Control;

public final class ResourceChecks {
    static int checks;
    static final Executor DIRECT=Runnable::run;
    // Skip the minute between independent transport fixtures. PanelChecks controls each millisecond.
    static java.util.function.LongSupplier spacedChecks(){
        java.util.concurrent.atomic.AtomicLong t=new java.util.concurrent.atomic.AtomicLong();
        return ()->t.getAndAdd(60000L);
    }
    static final String TERM="仓库已无空位";
    static final List<String> ALL=Arrays.asList("空间不足","仓库已满","容量不足","空间不够",TERM);
    static final byte[] EMPTY=bytes("{\"additionalTerms\":[]}");
    static byte[] sample;
    static KeyPair keys;
    static ResourcePack.Verifier trust;
    static Path work;

    static byte[] bytes(String text){return text.getBytes(StandardCharsets.UTF_8);}
    static void require(boolean ok,String why){
        if(!ok)throw new AssertionError("case "+(checks+1)+": "+why);
        checks++;
    }
    interface Attempt {void run()throws Exception;}
    static void rejects(Attempt attempt,String why)throws Exception{
        try{attempt.run();throw new AssertionError("accepted "+why);}
        catch(IOException | GeneralSecurityException expected){checks++;}
    }
    static void dictionary()throws Exception{
        require(WarehouseTerms.parse(sample).equals(ALL),"shared sample");
        require(WarehouseTerms.parse(EMPTY).equals(ALL.subList(0,4)),"built-in");
        require(WarehouseTerms.parse(bytes("{ \"additionalTerms\" : [\"仓库已满\", \"仓库已无空位\", \"仓库已无空位\"] }"))
                .equals(ALL),"dedup with stable prefix");
        String left="{\"additionalTerms\":[",right="]}";
        String han="\uD840\uDC00";
        for(int count=0;count<=14;count++){
            String text=String.join("",java.util.Collections.nCopies(count,han));
            byte[] data=bytes(left+"\""+text+"\""+right);
            if(count>=4 && count<=12)require(WarehouseTerms.parse(data).get(4).equals(text),"astral count");
            else rejects(()->WarehouseTerms.parse(data),"astral length");
        }
        String single="\"库容已经不足\"";
        String eight=String.join(",",java.util.Collections.nCopies(8,single));
        require(WarehouseTerms.parse(bytes(left+eight+right)).size()==5,"8 input duplicates");
        rejects(()->WarehouseTerms.parse(bytes(left+eight+","+single+right)),"9 entries before dedup");
        for(String bad:new String[]{
                "", "{}", "null", "[]", "[\"仓库已经满了\"]", "{additionalTerms:[]}","{'additionalTerms':[]}",
                "{\"additionalTerms\":null}","{\"additionalTerms\":42}","{\"additionalTerms\":{}}",
                "{\"additionalTerms\":[],\"more\":0}","{\"additionalTerms\":[],\"additionalTerms\":[]}",
                "{\"additionalTerms\":[],\"\\u0061dditionalTerms\":[]}","{\"additionalTerms\":[],}",
                "{\"additionalTerms\":[]}//","{\"additionalTerms\":[]}[]","\ufeff{\"additionalTerms\":[]}",
                "{\"additionalTerms\":\u00a0[]}",left+"[[]]"+right,left+"123"+right,left+"true"+right,
                left+single+","+right,left+"\".*库容不足\""+right,left+"\"a/路径不存在\""+right,
                left+"\"仓库 已满\""+right,left+"\"仓库0已满\""+right,left+"\"倉庫不足。\""+right,
                left+"\"仓库都满\\n\""+right,left+"\"仓库已满\\uD840\""+right,left+"\"\\uDC00仓库已满\""+right,
                left+"\"仓库已满\\uＦＦＦＦ\""+right,left+"\"\\x41仓库已满\""+right,
                left+"\"仓库已满\",\".*\""+right,"{\"additionalTerms\":[],\"Pipeline\":\"NavClick\"}"})
            rejects(()->WarehouseTerms.parse(bytes(bad)),"dictionary structure");
        byte[] invalid=sample.clone();
        invalid[invalid.length-6]=(byte)0xff;
        rejects(()->WarehouseTerms.parse(invalid),"invalid UTF-8");
        for(int i=0;i<sample.length;i++){
            byte[] part=Arrays.copyOf(sample,i);
            if(new String(part,StandardCharsets.UTF_8).endsWith("}"))continue;
            rejects(()->WarehouseTerms.parse(part),"truncated UTF-8 or JSON");
        }
        for(String n:new String[]{"-1","+2","1e2","1.0","0.0","01","００","9223372036854775808"})
            rejects(()->ResourceJson.object(bytes("{\"n\":"+n+"}"),128),"integer syntax");
        require(ResourceJson.object(bytes("{\"n\":9223372036854775807}"),128).get("n").equals(Long.MAX_VALUE),"max integer");
        byte[] full=new byte[WarehouseTerms.MAX_BYTES];
        Arrays.fill(full,(byte)' ');
        System.arraycopy(EMPTY,0,full,0,EMPTY.length);
        require(WarehouseTerms.parse(full).equals(WarehouseTerms.BUILTIN),"max dictionary");
        rejects(()->WarehouseTerms.parse(Arrays.copyOf(full,full.length+1)),"size limit");
        System.out.println("PASS strict UTF-8, schema, literal Han bounds, dedup, malformed data and truncations");
    }

    static RecognitionResources host(String name,LocalRelease r){
        return new RecognitionResources(new ResourceStore(work.resolve(name),trust),new ResourceMirrors(r.client,null),DIRECT,spacedChecks());
    }
    static void enable(RecognitionResources h){
        require(h.control(Control.ENABLE) && h.status().state.enabled,"enable");
    }
    static void active(RecognitionResources h,long version){
        require(h.status().state.active.version==version,"active expected "+version+" got "+h.status().state.active.version
                +" "+h.status().message);
    }
    static void update(RecognitionResources h,LocalRelease r,long version)throws Exception{
        r.set(keys,version,sample);
        require(h.check(true),"manual check "+version);
    }

    static void protocol(LocalRelease r,Path mirror)throws Exception{
        RecognitionResources off=RecognitionResources.offline("offline");
        require(!off.control(Control.ENABLE) && !off.check(true),"offline controls");
        try(RoundResources snapshot=off.acquireRound("offline")){
            require(snapshot.version.equals("builtin") && snapshot.warehouseFullTerms.equals(ALL.subList(0,4)),"offline boot");
        }
        ResourcePack.Verifier testKey=r.mirror(mirror);
        ResourcePack.Verifier production=new ResourcePack.Verifier(Files.readAllBytes(mirror.resolve("test-public.spki")),25,"stable");
        rejects(()->production.verify(r.raw,r.signature),"test channel with identical key");
        rejects(()->trust.verify(r.raw,r.signature),"independent key");
        RecognitionResources test=new RecognitionResources(new ResourceStore(work.resolve("mirror"),testKey),r.client,DIRECT);
        require(test.status().state.enabled && r.requests.isEmpty(),"on by default, no HTTP before a check");
        require(test.control(Control.DISABLE) && !test.check(true) && r.requests.isEmpty(),"no HTTP once turned off");
        // An index left by 1.4.0 means the user has used the switch. That choice carries over.
        for(int used=0;used<2;used++){
            Path before=Files.createDirectories(work.resolve("upgrade-"+used+"/recognition-v2"));
            Files.write(before.resolve("index"),new byte[]{0x52,0x53,0x43,0x32,(byte)used,0,0});
            Path now=before.resolveSibling("recognition-v3");
            RecognitionResources kept=new RecognitionResources(new ResourceStore(now,testKey),r.client,DIRECT);
            require(kept.status().state.enabled==(used==1) && kept.status().reason.isEmpty(),"choice from 1.4.0 kept");
            require(kept.control(used==1?Control.DISABLE:Control.ENABLE),"change it after the upgrade");
            kept=new RecognitionResources(new ResourceStore(now,testKey),r.client,DIRECT);
            require(kept.status().state.enabled==(used==0),"the later choice wins");
        }
        enable(test);
        r.chunked=true;
        require(test.check(false) && !test.check(false),"foreground throttle");
        r.chunked=false;
        active(test,1);
        require(r.requests.equals(Arrays.asList(LocalRelease.LATEST+"manifest.json",
                "/assets/manifest.json",LocalRelease.LATEST+"manifest.sig",
                "/assets/manifest.sig",LocalRelease.TAG+"1/script.zip","/assets/script.zip")),
                "pinned HTTPS paths "+r.requests);
        try(RoundResources s=test.acquireRound("signed")){
            require(s.warehouseFullTerms.equals(ALL) && s.api==1 && s.source.equals("本地测试 · GitHub Releases"),"host terms");
            require(Arrays.equals(bytes(s.directory.get(WarehouseTerms.FILE)),sample),"exact dictionary");
            require(new String(s.warehouseFullTermsUtf8(),StandardCharsets.UTF_8)
                    .equals("[\"空间不足\",\"仓库已满\",\"容量不足\",\"空间不够\",\"仓库已无空位\"]"),"wire");
            try{s.warehouseFullTerms.add("恶意改写");throw new AssertionError("mutable terms");}
            catch(UnsupportedOperationException expected){checks++;}
            try{s.directory.clear();throw new AssertionError("mutable directory");}
            catch(UnsupportedOperationException expected){checks++;}
        }
        for(String unsafe:new String[]{"http://github.com"+LocalRelease.TAG+"1/manifest.json",
                "https://github.com.invalid/test","https://github.com:444/unsafe","https://name@github.com/asset",
                "https://github.com/another/repo/releases/download/resources-v1/manifest.json",
                "https://github.com"+LocalRelease.TAG+"1/../manifest.json","https://github.com"+LocalRelease.TAG+"1/manifest.sig",
                "https://github.com"+LocalRelease.TAG+"1/manifest.json?x=1","https://objects.githubusercontent.com/x#redirect",
                "https://release-assets.githubusercontent.com.invalid/path","//127.0.0.1/asset","https://github.com"+LocalRelease.LATEST+"manifest.json"}){
            r.redirect=unsafe;
            r.requests.clear();
            rejects(()->r.client.latest(ResourcePack.MANIFEST,System.nanoTime()+TimeUnit.SECONDS.toNanos(3)),"redirect");
            require(r.requests.size()<=5,"redirect limit");
        }
        r.redirect=null;
        rejects(()->r.client.latest(ResourcePack.MANIFEST,System.nanoTime()-1),"expired request");
        System.out.println("PASS local loopback Releases, chunked responses, redirect policy, APK/test isolation and immutable UTF-8 wire values");
    }

    static void failures(LocalRelease r)throws Exception{
        RecognitionResources h=host("bad",r);
        enable(h);
        update(h,r,1);
        active(h,1);
        String size="\"size\":"+r.data.length;
        for(String[] mutation:new String[][]{
                {"\"api\":1","\"api\":2"},{"\"version\":2","\"version\":0"},
                {"\"minApkCode\":25","\"minApkCode\":26"},{"\"maxApkCode\":25","\"maxApkCode\":24"},
                {"\"api\":1","\"api\":1,\"api\":1"},{"\"api\":1","\"other\":1"},
                {size,"\"size\":1048577"},{size,"\"size\":\"43\""},
                {"script.zip","../script.zip"},{"script.zip","game-data.json"},
                {"delta-game-v3","delta-game-v2"},{"\"channel\":\"test\"","\"channel\":\"stable\""},
                {"\"version\":2","\"version\":02"},{"测试资源 2","测试\\n资源"},
                {"\"version\":2","\"version\":2,\"url\":\"elsewhere\""}}){
            r.set(keys,2,sample);
            r.edit(keys,mutation[0],mutation[1]);
            require(h.check(true),"malformed manifest check");
            active(h,1);
            require(!r.requests.contains("/assets/script.zip"),"reject manifest before data");
        }
        r.set(keys,2,sample);
        r.raw[0]^=1;
        h.check(true);
        require(h.status().message.contains("签名") && r.requests.size()==4,"manifest signature precedes parsing");
        r.set(ResourcePackager.ephemeral(),2,sample);
        h.check(true);
        require(h.status().message.contains("签名"),"wrong key");
        r.set(keys,2,sample);
        byte[] priorSignature=r.signature;
        r.set(keys,3,sample);
        r.signature=priorSignature;
        h.check(true);
        require(h.status().message.contains("签名") && r.requests.size()==4,"latest changed between requests");
        for(String invalid:new String[]{"{\"additionalTerms\":[\"仓库已满|.*\"]}",
                "{\"additionalTerms\":[\"仓库已满\"],\"run\":\"action\"}","{\"additionalTerms\":false}"}){
            r.set(keys,2,bytes(invalid));
            h.check(true);
            active(h,1);
            require(r.requests.size()==6 && h.status().message.contains("资源包"),"reject signed invalid payload");
        }
        for(int mode=0;mode<9;mode++){
            r.set(keys,2,sample.clone());
            switch(mode){
                case 0:r.data[2]^=1;break;
                case 1:r.data=Arrays.copyOf(r.data,5);break;
                case 2:r.data=Arrays.copyOf(r.data,r.data.length+1);break;
                case 3:r.data=Arrays.copyOf(r.data,r.data.length+1);r.chunked=true;break;
                case 4:r.failStatus=503;break;
                case 5:r.raw=new byte[ResourcePack.MAX_MANIFEST+1];break;
                case 6:r.signature=new byte[ResourcePack.MAX_SIGNATURE+1];break;
                case 7:r.encoding="gzip";break;
                case 8:r.failStatus=206;break;
            }
            h.check(true);
            r.failStatus=0;r.chunked=false;r.encoding=null;
            active(h,1);
            require(h.status().state.highest==1 && h.status().state.pending==null,"failure is not a version");
        }
        r.set(keys,1,EMPTY);
        h.check(true);
        require(h.status().message.contains("同版本") && r.requests.size()==4,"same version different digest");
        update(h,r,2);
        active(h,2);
        update(h,r,1);
        require(h.status().message.contains("旧版本") && r.requests.size()==4,"stale manifest");
        active(h,2);
        transferCut(r);
        System.out.println("PASS wrong key/channel/signature, incompatible APK/API, substituted manifest, interrupted HTTP, size, SHA-256 and trial load");
    }

    static final class BrokenTransfer extends HttpURLConnection {
        int received;
        volatile boolean disconnected;
        private final byte[] pack;
        BrokenTransfer(URL u)throws IOException{super(u);pack=ResourcePackager.pack(sample);}
        @Override public int getResponseCode(){return 200;}
        @Override public long getContentLengthLong(){return pack.length;}
        @Override public void connect(){}
        @Override public boolean usingProxy(){return false;}
        @Override public void disconnect(){disconnected=true;}
        @Override public InputStream getInputStream(){
            return new InputStream(){
                @Override public int read()throws IOException{
                    if(received==9)throw new IOException("simulated connection reset");
                    return pack[received++]&255;
                }
            };
        }
    }

    static void transferCut(LocalRelease r)throws Exception{
        RecognitionResources original=host("cut",r);
        enable(original);
        update(original,r,1);
        r.set(keys,2,sample);
        BrokenTransfer[] cut=new BrokenTransfer[1];
        ResourceReleases releases=new ResourceReleases(LocalRelease.REPO,url->{
            if(url.getPath().endsWith("/script.zip"))return cut[0]=new BrokenTransfer(url);
            return r.open(url);
        });
        RecognitionResources app=new RecognitionResources(new ResourceStore(work.resolve("cut"),trust),new ResourceMirrors(releases,null),DIRECT,spacedChecks());
        try(RoundResources first=app.acquireRound("cut")){
            require(app.check(true),"interrupted download");
            require(cut[0].received==9 && cut[0].disconnected,"disconnect and close incomplete response");
            require(first.version.equals("1") && app.status().state.pending==null,"interruption kept old round");
            require(app.status().message.contains("资源包下载失败"),"report interrupted payload");
        }
        active(app,1);
        active(host("cut",r),1);
    }

    static void rounds(LocalRelease r)throws Exception{
        RecognitionResources h=host("rounds",r);
        enable(h);
        RoundResources owner=h.acquireRound("run");
        RoundResources worker=owner.retain();
        update(h,r,1);
        require(h.status().state.pending.version==1,"download while busy");
        active(h,0);
        try(RoundResources reentry=owner.retain()){
            require(reentry.version.equals("builtin") && reentry.warehouseFullTerms.equals(owner.warehouseFullTerms),"reentry");
        }
        owner.close();
        owner.close();
        active(h,0);
        require(!WarehouseTerms.full(TERM,worker.warehouseFullTerms),"cancelled owner cannot change live worker");
        worker.close();
        active(h,1);
        require(!h.status().running,"all leases released");
        try(RoundResources next=h.acquireRound("retry")){
            require(WarehouseTerms.full(TERM,next.warehouseFullTerms),"next round");
            update(h,r,2);
            update(h,r,3);
            require(h.status().state.pending.version==3 && h.status().state.active.version==1,"replace pending only");
        }
        active(h,3);
        require(h.status().state.previous.version==1,"unselected v2 not a fallback");
        h=host("rounds",r);
        active(h,3);
        try(RoundResources stable=h.acquireRound("rollback")){
            require(stable.version.equals("3"),"rollback source");
            require(h.control(Control.PREVIOUS),"previous");
            require(h.control(Control.DISABLE),"disable while rolling back");
            active(h,3);
            require(h.status().state.pending.version==1 && !h.check(true),"manual selection survives disable");
            active(host("rounds",r),1);
        }
        active(h,1);
        enable(h);
        update(h,r,3);
        active(h,1);
        require(h.status().message.contains("回退"),"rolled-back release ignored");
        try(RoundResources lock=h.acquireRound("restore")){
            require(lock.version.equals("1"),"restore source");
            update(h,r,4);
            require(h.control(Control.BUILTIN),"restore");
            active(h,1);
            require(h.status().state.pending==ResourcePack.BUILTIN,"manual restore supersedes download");
        }
        active(h,0);
        h=host("rounds",r);
        active(h,0);
        require(!h.status().state.enabled && !h.check(true),"restore persisted and off");
        enable(h);
        update(h,r,5);
        active(h,5);
        try(RoundResources lock=h.acquireRound("shutdown")){
            require(lock.version.equals("5"),"disable source");
            update(h,r,6);
            h.control(Control.DISABLE);
            require(h.status().state.pending==null,"cancel pending update");
        }
        active(h,5);
        active(host("rounds",r),5);
        System.out.println("PASS round leases, re-entry, old worker after cancellation, deferred activation, manual and built-in rollback, replay floor, disable and restart");
    }

    static Path dictionary(String directory,ResourcePack p){
        return work.resolve(directory).resolve("slot"+p.slot).resolve(ResourcePack.FILE);
    }

    static void persistence(LocalRelease r)throws Exception{
        String dir="storage";
        RecognitionResources h=host(dir,r);
        enable(h);
        for(int version=1;version<=12;version++){
            update(h,r,version);
            active(h,version);
            active(host(dir,r),version);
        }
        try(java.util.stream.Stream<Path> files=Files.list(work.resolve(dir))){
            require(files.filter(Files::isDirectory).count()<=4,"bounded slots");
        }
        ResourceStore.State good=h.status().state;
        Files.write(work.resolve(dir).resolve("index.new"),new byte[]{0,1});
        active(host(dir,r),12);
        Files.write(dictionary(dir,good.active),EMPTY);
        RecognitionResources prior=host(dir,r);
        active(prior,11);
        require(!prior.status().reason.isEmpty(),"corruption reported");
        update(prior,r,12);
        active(prior,11);
        Files.write(dictionary(dir,good.previous),EMPTY);
        RecognitionResources older=host(dir,r);
        require(older.status().state.active.version<11,"invalid slots not activated");
        if(older.status().state.active.version!=0)Files.write(dictionary(dir,older.status().state.active),EMPTY);
        active(host(dir,r),0);
        Files.write(work.resolve(dir).resolve("index"),new byte[]{0,1,2});
        RecognitionResources reset=host(dir,r);
        active(reset,0);
        require(!reset.status().state.enabled && !reset.status().reason.isEmpty(),"corrupt index local-only");

        h=host("torn",r);
        enable(h);
        update(h,r,1);
        Files.createDirectory(work.resolve("torn/index.new"));
        update(h,r,2);
        active(h,1);
        active(host("torn",r),1);
        require(h.status().message.contains("保存失败"),"prepare failure");

        h=host("manual",r);
        enable(h);
        update(h,r,1);
        update(h,r,2);
        ResourcePack old=h.status().state.active;
        try(RoundResources busy=h.acquireRound("restore")){
            require(busy.version.equals("2"),"recovery source");
            h.control(Control.PREVIOUS);
            Files.write(dictionary("manual",old),EMPTY);
            RecognitionResources afterCrash=host("manual",r);
            active(afterCrash,1);
            require(afterCrash.status().state.previous==null,"no self rollback after damaged active");
        }
        // A requested rollback can lose its target while the app is stopped. This must not
        // leave the UI and future checks stuck behind a manual change that can never finish.
        for(boolean breakCurrent:new boolean[]{false,true}){
            String name="missing-rollback-"+breakCurrent;
            h=host(name,r);
            enable(h);
            update(h,r,1);
            update(h,r,2);
            try(RoundResources busy=h.acquireRound("missing-rollback")){
                require(h.control(Control.PREVIOUS) && h.status().state.manual,"defer rollback");
                Files.write(dictionary(name,h.status().state.pending),EMPTY);
                if(breakCurrent)Files.write(dictionary(name,h.status().state.active),EMPTY);
                RecognitionResources resumed=host(name,r);
                active(resumed,breakCurrent?0:2);
                ResourceStore.State recovered=resumed.status().state;
                require(recovered.pending==null && !recovered.manual,"discard damaged rollback intent");
                require(!recovered.enabled && !resumed.check(true) && !resumed.status().reason.isEmpty(),
                        "rollback keeps opt-out and reports recovery");
                require(recovered.highest==2 && busy.version.equals("2"),"retain history and old snapshot");
                enable(resumed);
                update(resumed,r,1);
                active(resumed,breakCurrent?0:2);
                update(resumed,r,3);
                active(resumed,3);
                active(host(name,r),3);
            }
        }
        System.out.println("PASS damaged manual rollback target, restart, explicit re-enable and newer version");
        h=host("reverify",r);
        enable(h);
        update(h,r,1);
        update(h,r,2);
        ResourcePack.Verifier newApk=new ResourcePack.Verifier(keys.getPublic().getEncoded(),26,"test");
        active(new RecognitionResources(new ResourceStore(work.resolve("reverify"),newApk),r.client,DIRECT),0);
        ResourcePack.Verifier changedKey=new ResourcePack.Verifier(ResourcePackager.ephemeral().getPublic().getEncoded(),25,"test");
        active(new RecognitionResources(new ResourceStore(work.resolve("reverify"),changedKey),r.client,DIRECT),0);
        System.out.println("PASS bounded storage, clean restart, unfinished state, corrupted current/previous, write failure, revoked trust and incompatible APK");
    }

    static class StalledStore extends ResourceStore {
        final CountDownLatch entered=new CountDownLatch(1),resume=new CountDownLatch(1);
        boolean block,fail;
        StalledStore(String dir){super(work.resolve(dir),trust);}
        @Override void commit()throws IOException{
            if(block){
                entered.countDown();
                try{if(!resume.await(5,TimeUnit.SECONDS))throw new IOException("timeout");}
                catch(InterruptedException e){throw new IOException(e);}
                if(fail)throw new IOException("injected move failure");
            }
            super.commit();
        }
    }

    static void parallel(LocalRelease r)throws Exception{
        ExecutorService tasks=Executors.newFixedThreadPool(4);
        try{
            CountDownLatch hung=new CountDownLatch(1),release=new CountDownLatch(1);
            ResourceReleases slow=new ResourceReleases(LocalRelease.REPO,url->{
                hung.countDown();
                // Deliberately model a resolver that ignores cancellation.
                while(release.getCount()!=0){
                    try{if(!release.await(4,TimeUnit.SECONDS))break;}
                    catch(InterruptedException ignored){}
                }
                throw new IOException("unreachable asset");
            });
            Future<Boolean> timeout=tasks.submit(()->{
                try{slow.latest(ResourcePack.MANIFEST,System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(400));}
                catch(IOException ended){return true;}
                return false;
            });
            try{
                require(hung.await(2,TimeUnit.SECONDS),"stalled transport entered");
                require(timeout.get(2,TimeUnit.SECONDS),"deadline independent of resolver");
            }finally{release.countDown();}
            for(boolean fault:new boolean[]{true,false}){
                String dir="move-"+fault;
                StalledStore store=new StalledStore(dir);
                RecognitionResources h=new RecognitionResources(store,new ResourceMirrors(r.client,null),DIRECT,spacedChecks());
                enable(h);
                update(h,r,1);
                r.set(keys,2,sample);
                store.block=true;
                store.fail=fault;
                Future<Boolean> download=tasks.submit(()->h.check(true));
                require(store.entered.await(3,TimeUnit.SECONDS),"reached commit");
                Future<String> reader=tasks.submit(()->{
                    try(RoundResources old=h.acquireRound("stalled-storage")){return old.version;}
                });
                require(reader.get(1,TimeUnit.SECONDS).equals("1"),"nonblocking acquisition and release");
                require(!h.check(true),"single download");
                Future<Boolean> disable=null;
                if(!fault){
                    disable=tasks.submit(()->h.control(Control.DISABLE));
                    long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);
                    while(!h.status().changing && System.nanoTime()<deadline)java.lang.Thread.yield();
                    require(h.status().changing,"control requested during commit");
                }
                store.resume.countDown();
                require(download.get(3,TimeUnit.SECONDS),"completed fetch");
                if(!fault)require(disable.get(3,TimeUnit.SECONDS) && !h.status().state.enabled,"disable serialized");
                active(h,1);
                RecognitionResources restarted=host(dir,r);
                active(restarted,1);
                require(restarted.status().state.pending==null && restarted.status().state.highest==(fault?1:2),
                        "failed atomic move preserves floor, completed move precedes disable");
                if(!fault){
                    require(!restarted.status().state.enabled,"completed disable persisted");
                    enable(restarted);
                    update(restarted,r,2);
                    active(restarted,1);
                    update(restarted,r,3);
                    active(restarted,3);
                }
            }
            CountDownLatch request=new CountDownLatch(1),done=new CountDownLatch(1);
            ResourceReleases delayed=new ResourceReleases(LocalRelease.REPO,url->{
                if(url.getPath().endsWith("/script.zip")){
                    request.countDown();
                    try{if(!done.await(5,TimeUnit.SECONDS))throw new IOException("timeout");}
                    catch(InterruptedException e){throw new IOException(e);}
                }
                return r.open(url);
            });
            RecognitionResources h=new RecognitionResources(new ResourceStore(work.resolve("race"),trust),new ResourceMirrors(delayed,null),DIRECT,spacedChecks());
            enable(h);
            r.set(keys,1,sample);
            Future<Boolean> pending=tasks.submit(()->h.check(true));
            require(request.await(3,TimeUnit.SECONDS),"download started");
            require(h.control(Control.DISABLE),"disable in flight");
            enable(h);
            done.countDown();
            require(pending.get(3,TimeUnit.SECONDS),"late response");
            active(h,0);
            active(host("race",r),0);
            require(h.status().state.highest==0,"abandoned transfer not committed");
            require(h.check(true),"new request");
            active(h,1);
        }finally{
            tasks.shutdownNow();
        }
        System.out.println("PASS stalled atomic move, failed commit, disable/re-enable during HTTP, concurrent readers and single in-flight check");
    }

    public static void main(String[] args)throws Exception{
        sample=Files.readAllBytes(Paths.get(args[0]));
        work=Files.createDirectories(Paths.get(args[1]));
        keys=ResourcePackager.ephemeral();
        trust=new ResourcePack.Verifier(keys.getPublic().getEncoded(),25,"test");
        dictionary();
        try(LocalRelease server=new LocalRelease()){
            protocol(server,Paths.get(args[2]));
            failures(server);
            rounds(server);
            persistence(server);
            parallel(server);
        }
        System.out.println("PASS resource assertions="+checks+" (JVM, loopback only, no device)");
    }
}
