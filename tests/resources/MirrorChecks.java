package local.delta.collector;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.KeyPair;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import local.delta.collector.RecognitionResources.Control;
import local.delta.collector.ResourcePack.Origin;
import local.delta.collector.ResourceStore.State;

/** Both endpoints terminate at separate loopback fixtures. No platform credentials or devices. */
public final class MirrorChecks {
    static int count;
    static Path work;
    static byte[] sample;
    static KeyPair key;
    static ResourcePack.Verifier verifier;
    static final long SECOND=TimeUnit.SECONDS.toNanos(1);
    static final String PAYLOAD="/script.zip";
    static final String OBJECT=LocalRelease.R2+"resources-v";
    static final List<String> R2_PATHS=Arrays.asList(LocalRelease.R2+"latest/manifest.json",
            LocalRelease.R2+"latest/manifest.sig",OBJECT+"1"+PAYLOAD);

    static void check(boolean pass,String reason){
        if(!pass)throw new AssertionError("mirror "+(count+1)+" "+reason);
        count++;
    }

    static RecognitionResources app(String name,ResourceMirrors routes){
        return new RecognitionResources(new ResourceStore(work.resolve(name),verifier),routes,Runnable::run,ResourceChecks.spacedChecks());
    }

    static void enabled(RecognitionResources h){
        check(h.control(Control.ENABLE) && h.status().state.enabled,"enable");
    }

    static void expect(RecognitionResources h,long version,Origin origin){
        State s=h.status().state;
        check(s.active.version==version && s.active.origin==origin,"expected "+version+"/"+origin+" got "
                +s.active.version+"/"+s.active.origin+" "+h.status().message);
    }

    static void fetch(RecognitionResources h,long version,Origin origin){
        check(h.check(true),"check allowed");
        expect(h,version,origin);
    }

    static void same(LocalRelease gh,LocalRelease r2,long version)throws Exception{
        gh.set(key,version,sample.clone());
        r2.version=version;
        r2.raw=gh.raw.clone();
        r2.signature=gh.signature.clone();
        r2.data=gh.data.clone();
        r2.requests.clear();
        gh.failStatus=r2.failStatus=0;
        gh.failPath=r2.failPath=gh.redirect=r2.redirect=null;
    }

    static void policy(LocalRelease gh,LocalRelease r2,Path mirror)throws Exception{
        for(String domain:new String[]{null,"","LOCALHOST","example","127.0.0.1","0x7f000001","[::1]","localhost",
                "files.example.org:443","https://files.example.org","work@files.example.org","assets.example.org/?",
                "files.example.org#","files.example.org.","files..example.org","_test.example.org","-a.org","a-.org",
                "a.r2.dev","r2.dev","a.cloudflarestorage.com","a.r2.cloudflarestorage.com","release-assets.githubusercontent.com",
                "github.com","assets.github.com","a.github.io","例子.网址",String.join("",Collections.nCopies(64,"a"))+".org",
                String.join("",Collections.nCopies(130,"a."))+"org"}){
            try{ResourceReleases.r2(domain,r2);throw new AssertionError("bad custom domain "+domain);}
            catch(IllegalArgumentException expected){count++;}
        }
        check(ResourceMirrors.configured("","")==null && ResourceMirrors.configured("/unknown","r2.dev")==null,"offline");
        State initial=State.initial(true);
        check(ResourceMirrors.configured("",LocalRelease.CUSTOM).preferred(initial,0).origin==Origin.R2,"only custom");
        check(ResourceMirrors.configured(LocalRelease.REPO,"r2.dev").policy(initial).equals("单一渠道 · GitHub Releases"),
                "invalid mirror isolated");
        check(ResourceMirrors.configured("https://github.com",LocalRelease.CUSTOM).policy(initial).equals("单一渠道 · Cloudflare"),
                "invalid repository isolated");
        check(ResourceMirrors.configured(LocalRelease.REPO,LocalRelease.CUSTOM).policy(initial).contains("双渠道"),"both configured");
        try{new ResourceMirrors(gh.client,gh.client);throw new AssertionError("duplicate sources");}
        catch(IllegalArgumentException expected){count++;}
        try{new ResourceMirrors(gh.client,r2.cloud,ResourceMirrors.BUDGET+1);throw new AssertionError("budget extension");}
        catch(IllegalArgumentException expected){count++;}
        ResourcePack.Verifier temp=r2.cloudMirror(mirror);
        gh.mirror(mirror);
        for(String dir:new String[]{"releases/download/resources-v1","releases/download/recognition-v3",
                "r2/recognition/v3/latest","r2/recognition/v3/resources-v1"}){
            check(Arrays.equals(r2.raw,Files.readAllBytes(mirror.resolve(dir+"/manifest.json"))),"one manifest");
            check(Arrays.equals(r2.signature,Files.readAllBytes(mirror.resolve(dir+"/manifest.sig"))),"one signature");
        }
        check(Arrays.equals(r2.data,gh.data) && Arrays.equals(r2.data,ResourcePackager.pack(sample)),"identical payload");
        RecognitionResources cloud=new RecognitionResources(new ResourceStore(work.resolve("r2-alone"),temp),new ResourceMirrors(r2.cloud,null),Runnable::run,ResourceChecks.spacedChecks());
        check(cloud.status().state.enabled && r2.requests.isEmpty(),"on by default, no network before a check");
        check(cloud.control(Control.DISABLE) && !cloud.check(true) && r2.requests.isEmpty(),"no network once turned off");
        enabled(cloud);
        r2.chunked=true;
        fetch(cloud,1,Origin.R2);
        r2.chunked=false;
        check(r2.requests.equals(R2_PATHS) && gh.requests.isEmpty(),"fixed object layout and isolated R2");
        for(String redirect:new String[]{"https://"+LocalRelease.CUSTOM+R2_PATHS.get(0),"/other",
                "https://github.com"+LocalRelease.LATEST+"manifest.json","https://release-assets.githubusercontent.com/object",
                "http://"+LocalRelease.CUSTOM+"/","https://neighbor.example.org/"}){
            r2.requests.clear();
            r2.redirect=redirect;
            try{r2.cloud.latest(ResourcePack.MANIFEST,System.nanoTime()+3*SECOND);throw new AssertionError("R2 redirect");}
            catch(IOException expected){check(r2.requests.size()==1,"no second R2 request");}
        }
        r2.redirect=null;
        gh.redirect="https://"+LocalRelease.CUSTOM+R2_PATHS.get(0);
        try{gh.client.latest(ResourcePack.MANIFEST,System.nanoTime()+3*SECOND);throw new AssertionError("cross channel redirect");}
        catch(IOException expected){check(gh.requests.size()==1,"GitHub cannot redirect to R2");}
        gh.redirect=null;
        System.out.println("PASS dual layout, exact HTTPS origins, no cross-channel redirects, single/unconfigured modes");
    }

    static void switching(LocalRelease gh,LocalRelease r2)throws Exception{
        List<Origin> order=Collections.synchronizedList(new ArrayList<Origin>());
        ResourceReleases left=new ResourceReleases(LocalRelease.REPO,url->{order.add(Origin.GITHUB);return gh.open(url);});
        ResourceReleases right=ResourceReleases.r2(LocalRelease.CUSTOM,url->{order.add(Origin.R2);return r2.open(url);});
        ResourceMirrors routes=new ResourceMirrors(left,right);
        RecognitionResources h=app("switch",routes);
        enabled(h);
        same(gh,r2,1);
        gh.failStatus=503;
        try(RoundResources a=h.acquireRound("one")){
            fetch(h,0,null);
            check(order.get(0)==Origin.GITHUB && r2.requests.equals(R2_PATHS),"GitHub outage -> complete R2");
            check(h.status().state.pending.origin==Origin.R2 && a.version.equals("builtin"),"defer R2 activation");
            check(h.status().detail.contains("已换用 Cloudflare"),"report automatic fallback");
            expect(app("switch",routes),1,Origin.R2);
        }
        expect(h,1,Origin.R2);
        h=app("switch",routes);
        State s=h.status().state;
        check(s.lastOrigin==Origin.R2 && s.verifiedAt>0,"preference durable");
        check(routes.preferred(s,s.verifiedAt+ResourceMirrors.RECENT-1)==right,"recent R2");
        check(routes.preferred(s,s.verifiedAt+ResourceMirrors.RECENT)==left,"stale preference");
        check(routes.preferred(s,s.verifiedAt-1)==left,"future timestamp");
        check(new ResourceMirrors(left,null).preferred(s,s.verifiedAt)==left,"R2 removed");
        same(gh,r2,2);
        order.clear();
        r2.signature[0]^=1;
        fetch(h,2,Origin.GITHUB);
        check(order.get(0)==Origin.R2 && r2.requests.size()==2 && gh.requests.size()==6,"wrong R2 signature -> GitHub");
        check(h.status().state.previous.origin==Origin.R2 && h.status().state.lastOrigin==Origin.GITHUB,"origin history");
        h=app("switch",routes);
        same(gh,r2,2);
        order.clear();
        gh.data[0]^=1;
        fetch(h,2,Origin.GITHUB);
        check(order.get(0)==Origin.GITHUB && gh.requests.size()==6 && r2.requests.size()==3,"bad GitHub content -> R2");
        check(h.status().state.lastOrigin==Origin.R2 && h.status().state.previous.version==1,"same-version check preserves origin");
        h=app("switch",routes);
        expect(h,2,Origin.GITHUB);
        check(h.status().state.lastOrigin==Origin.R2,"different effective and preferred sources after restart");
        same(gh,r2,3);
        order.clear();
        r2.failPath=OBJECT+"3"+PAYLOAD;
        r2.failStatus=404;
        fetch(h,3,Origin.GITHUB);
        check(order.get(0)==Origin.R2 && r2.requests.size()==3 && gh.requests.size()==6,"R2 object 404 -> GitHub");
        same(gh,r2,4);
        gh.signature[2]^=1;
        fetch(h,4,Origin.R2);
        check(gh.requests.size()==4 && r2.requests.size()==3,"bad GitHub signature -> R2");
        h=app("switch",routes);
        try(RoundResources round=h.acquireRound("rollback")){
            check(h.control(Control.PREVIOUS),"select previous");
            check(h.status().state.pending.origin==Origin.GITHUB && round.source.contains("Cloudflare"),"pending provenance");
            expect(app("switch",routes),3,Origin.GITHUB);
        }
        expect(h,3,Origin.GITHUB);
        enabled(h);
        same(gh,r2,4);
        fetch(h,3,Origin.GITHUB);
        check(h.status().message.contains("回退") && gh.requests.size()==4 && r2.requests.size()==2,"manual rollback survives both mirrors");
        same(gh,r2,5);
        try(RoundResources prior=h.acquireRound("disable")){
            fetch(h,3,Origin.GITHUB);
            check(prior.version.equals("3") && h.status().state.pending.version==5,"staged dual");
            check(h.control(Control.DISABLE) && h.status().state.pending==null,"discard while busy");
        }
        h=app("switch",routes);
        check(!h.status().state.enabled && !h.check(true),"remains disabled after restart");
        enabled(h);
        fetch(h,3,Origin.GITHUB);
        check(h.status().state.highest==5,"discarded version remains retired");
        same(gh,r2,6);
        fetch(h,6,Origin.R2);
        check(h.control(Control.BUILTIN),"restore built-in");
        expect(app("switch",routes),0,null);
        System.out.println("PASS both failover directions, 24h priority, source attribution, round pinning, rollback and restart");
    }

    static void drift(LocalRelease gh,LocalRelease r2)throws Exception{
        ResourceMirrors routes=new ResourceMirrors(gh.client,r2.cloud);
        RecognitionResources h=app("drift",routes);
        enabled(h);
        same(gh,r2,1);
        fetch(h,1,Origin.GITHUB);
        check(gh.requests.size()==6 && r2.requests.size()==2,"both signed manifests, one payload");
        same(gh,r2,1);
        r2.set(key,3,sample);
        fetch(h,3,Origin.R2);
        check(gh.requests.size()==4 && r2.requests.size()==3 && h.status().detail.contains("版本较旧"),
                "preferred equal-to-local cannot hide a newer mirror");
        same(gh,r2,4);
        gh.set(key,5,sample);
        fetch(h,5,Origin.GITHUB);
        check(gh.requests.size()==6 && r2.requests.size()==2,"higher GitHub head wins over newer-than-local R2");
        same(gh,r2,6);
        gh.set(key,7,sample.clone());
        gh.data[5]^=1;
        fetch(h,5,Origin.GITHUB);
        check(h.status().state.highest==5 && r2.requests.size()==2,"no downgrade after trusted head with damaged payload");
        same(gh,r2,6);
        r2.set(key,7,sample.clone());
        r2.failPath=OBJECT+"7"+PAYLOAD;
        r2.failStatus=503;
        fetch(h,5,Origin.GITHUB);
        check(gh.requests.size()==4 && r2.requests.size()==3,"no downgrade when the newer mirror fails");
        same(gh,r2,4);
        fetch(h,5,Origin.GITHUB);
        check(h.status().message.contains("旧版本"),"both stale");
        same(gh,r2,5);
        gh.edit(key,"测试资源 5","另一个版本");
        r2.failStatus=503;
        fetch(h,5,Origin.GITHUB);
        check(h.status().message.contains("同版本"),"conflict with persisted fingerprint");
        same(gh,r2,8);
        r2.edit(key,"测试资源 8","相同版本不同清单");
        fetch(h,5,Origin.GITHUB);
        check(h.status().message.contains("不一致") && gh.requests.size()==4 && r2.requests.size()==2,
                "signed same-number split cannot be resolved by priority");
        same(gh,r2,9);
        gh.set(key,999,sample);
        gh.signature[0]^=1;
        fetch(h,9,Origin.R2);
        check(h.status().state.highest==9,"untrusted future version cannot pin a release");
        same(gh,r2,10);
        r2.set(key,11,sample);
        r2.edit(key,"\"api\":1","\"api\":2");
        fetch(h,10,Origin.GITHUB);
        check(r2.requests.size()==2,"incompatible API is not a trusted candidate");
        same(gh,r2,11);
        gh.edit(key,"\"minApkCode\":25","\"minApkCode\":26");
        fetch(h,11,Origin.R2);
        check(gh.requests.size()==4,"incompatible APK -> eligible peer");
        byte[] oldIndex=Files.readAllBytes(work.resolve("drift/index"));
        for(int variant=0;variant<8;variant++){
            same(gh,r2,12);
            switch(variant){
                case 0:gh.failStatus=503;r2.failStatus=503;break;
                case 1:gh.signature[0]^=1;r2.signature[1]^=1;break;
                case 2:gh.data[1]^=1;r2.data=Arrays.copyOf(sample,5);break;
                // The two endpoints together have all the right bytes. Neither has a valid set.
                case 3:gh.data[1]^=1;r2.signature[1]^=1;break;
                case 4:gh.signature[1]^=1;r2.data[1]^=1;break;
                case 5:gh.failPath=LocalRelease.LATEST+"manifest.sig";gh.failStatus=404;r2.raw[2]^=1;break;
                case 6:gh.set(key,12,ResourceChecks.bytes("{\"additionalTerms\":[],\"script\":true}"));
                    r2.raw=gh.raw.clone();r2.signature=gh.signature.clone();r2.data=gh.data.clone();break;
                case 7:gh.failStatus=429;r2.redirect="https://github.com/unexpected";break;
            }
            try(RoundResources lock=h.acquireRound("fail"+variant)){
                fetch(h,11,Origin.R2);
                check(lock.version.equals("11") && h.status().state.pending==null && h.status().detail.isEmpty(),
                        "failed mirrors cannot change a live round");
                check(h.status().message.contains("继续使用当前资源"),"both failed keeps local");
            }
            check(Arrays.equals(oldIndex,Files.readAllBytes(work.resolve("drift/index"))),"failure left committed state intact");
            expect(app("drift",routes),11,Origin.R2);
        }
        same(gh,r2,12);
        fetch(h,12,Origin.R2);
        check(h.status().state.previous.version==11,"recovered after both routes failed");
        System.out.println("PASS lagging heads, stale caches, conflicts, no automatic downgrade, no mixed bytes, both failed");
    }

    static void legacy(LocalRelease gh,LocalRelease r2)throws Exception{
        // Recreate the exact RSC1 index and byte layout of the single-channel host.
        Path root=Files.createDirectories(work.resolve("legacy"));
        String[] prints=new String[2];
        for(int slot=0;slot<2;slot++){
            same(gh,r2,slot+1);
            Path dir=Files.createDirectory(root.resolve("slot"+slot));
            Files.write(dir.resolve("manifest.json"),gh.raw);
            Files.write(dir.resolve("manifest.sig"),gh.signature);
            Files.write(dir.resolve("script.zip"),gh.data);
            prints[slot]=ResourcePack.sha256(gh.raw);
        }
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(DataOutputStream out=new DataOutputStream(bytes)){
            out.writeInt(0x52534331);
            out.writeBoolean(true);
            out.writeLong(2);
            out.writeUTF(prints[1]);
            out.writeInt(0);
            out.writeUTF(prints[0]);
            out.writeInt(-1);
            out.writeByte(1);
            out.writeInt(1);
            out.writeUTF(prints[1]);
            out.write(MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()));
        }
        Path index=Files.write(root.resolve("index"),bytes.toByteArray());
        ResourceMirrors routes=new ResourceMirrors(gh.client,r2.cloud);
        RecognitionResources h=app("legacy",routes);
        expect(h,2,Origin.GITHUB);
        State s=h.status().state;
        check(s.previous.version==1 && s.enabled && s.lastOrigin==null && s.verifiedAt==0,"legacy deferred cache");
        check(Arrays.equals(Files.readAllBytes(index),bytes.toByteArray()),"migration does not write on boot");
        same(gh,r2,3);
        gh.failStatus=503;
        fetch(h,3,Origin.R2);
        check(Files.readAllBytes(index)[3]==0x32,"new index format");
        h=app("legacy",routes);
        expect(h,3,Origin.R2);
        check(h.status().state.previous.origin==Origin.GITHUB && h.status().state.highest==3,"history after migration");
        Files.write(root.resolve("slot"+h.status().state.active.slot+"/script.zip"),ResourceChecks.EMPTY);
        RecognitionResources restored=app("legacy",routes);
        expect(restored,2,Origin.GITHUB);
        check(!restored.status().reason.isEmpty() && restored.status().state.highest==3,"damaged R2 restores validated GitHub");
        same(gh,r2,2);
        fetch(restored,2,Origin.GITHUB);
        check(restored.status().message.contains("旧版本"),"keep water mark after recovery");
        same(gh,r2,4);
        fetch(restored,4,Origin.R2);
        System.out.println("PASS RSC1 pending -> GitHub, RSC2 upgrade -> R2, corrupted object recovery and history");
    }

    static void cut(LocalRelease gh,LocalRelease r2)throws Exception{
        ResourceChecks.sample=sample;
        for(boolean cutGithub:new boolean[]{true,false}){
            String dir="cut-"+cutGithub;
            same(gh,r2,1);
            RecognitionResources initial=app(dir,new ResourceMirrors(cutGithub?gh.client:r2.cloud,null));
            enabled(initial);
            fetch(initial,1,cutGithub?Origin.GITHUB:Origin.R2);
            same(gh,r2,2);
            ResourceChecks.BrokenTransfer[] disconnected=new ResourceChecks.BrokenTransfer[1];
            ResourceReleases.Connector cut=url->{
                if(url.getPath().endsWith(PAYLOAD))return disconnected[0]=new ResourceChecks.BrokenTransfer(url);
                return (cutGithub?gh:r2).open(url);
            };
            ResourceMirrors routes=cutGithub?new ResourceMirrors(new ResourceReleases(LocalRelease.REPO,cut),r2.cloud)
                    :new ResourceMirrors(gh.client,ResourceReleases.r2(LocalRelease.CUSTOM,cut));
            RecognitionResources h=app(dir,routes);
            fetch(h,2,cutGithub?Origin.R2:Origin.GITHUB);
            check(disconnected[0]!=null && disconnected[0].received==9 && disconnected[0].disconnected,"real partial read");
            check((cutGithub?r2:gh).requests.size()==(cutGithub?3:6),"full peer validation after interrupted transfer");
        }
        System.out.println("PASS both directions after 9-byte transfer interruption and socket closure");
    }

    static final class Blocked implements ResourceReleases.Connector {
        final CountDownLatch entered=new CountDownLatch(1),resume=new CountDownLatch(1),left=new CountDownLatch(1);
        final LocalRelease server;
        final String suffix;
        Blocked(LocalRelease server,String suffix){this.server=server;this.suffix=suffix;}
        @Override public HttpURLConnection open(java.net.URL url)throws IOException{
            if(url.getPath().endsWith(suffix)){
                entered.countDown();
                try{
                    // Simulate a resolver that ignores thread interruption but eventually returns.
                    while(resume.getCount()!=0){
                        try{if(!resume.await(35,TimeUnit.SECONDS))throw new IOException("fixture wait");}
                        catch(InterruptedException ignored){}
                    }
                }finally{left.countDown();}
            }
            return server.open(url);
        }
        void release()throws Exception{
            resume.countDown();
            if(entered.getCount()==0)check(left.await(2,TimeUnit.SECONDS),"late connection ended");
        }
    }

    static void laggingPrimary(LocalRelease gh,LocalRelease r2)throws Exception{
        for(boolean gitFirst:new boolean[]{true,false}){
            String dir="lagging-"+gitFirst;
            same(gh,r2,2);
            RecognitionResources initial=app(dir,new ResourceMirrors(gitFirst?gh.client:r2.cloud,null));
            enabled(initial);
            fetch(initial,2,gitFirst?Origin.GITHUB:Origin.R2);
            LocalRelease preferred=gitFirst?gh:r2,alternate=gitFirst?r2:gh;
            preferred.set(key,1,sample.clone());
            alternate.set(key,3,sample.clone());
            boolean full=Boolean.getBoolean("mirror.fullBudget");
            ResourceReleases.Connector slow=url->{
                if(url.getPath().endsWith("/latest/manifest.json") || url.getPath().equals(LocalRelease.LATEST+"manifest.json")){
                    try{java.lang.Thread.sleep(full?7000:700);}
                    catch(InterruptedException stop){throw new IOException("interrupted",stop);}
                }
                return alternate.open(url);
            };
            ResourceMirrors routes=new ResourceMirrors(gitFirst?gh.client:new ResourceReleases(LocalRelease.REPO,slow),
                    gitFirst?ResourceReleases.r2(LocalRelease.CUSTOM,slow):r2.cloud,full?ResourceMirrors.BUDGET:2*SECOND);
            RecognitionResources h=app(dir,routes);
            long start=System.nanoTime();
            fetch(h,3,gitFirst?Origin.R2:Origin.GITHUB);
            check(h.status().state.highest==3,"stale first does not starve slow peer");
            System.out.println("PASS stale "+(gitFirst?"GitHub":"R2")+" -> valid slow alternate elapsedMs="
                    +TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start));
        }
    }

    static void overlap(LocalRelease gh,LocalRelease r2)throws Exception{
        String dir="metadata";
        same(gh,r2,1);
        ResourceChecks.work=work;
        ResourceChecks.trust=verifier;
        ResourceChecks.StalledStore store=new ResourceChecks.StalledStore(dir);
        ResourceMirrors routes=new ResourceMirrors(gh.client,r2.cloud);
        RecognitionResources h=new RecognitionResources(store,routes,Runnable::run,ResourceChecks.spacedChecks());
        enabled(h);
        RoundResources first=h.acquireRound("one");
        fetch(h,0,null);
        check(h.status().state.pending.origin==Origin.GITHUB,"first payload is ready");
        gh.failStatus=503;
        store.block=true;
        ExecutorService pool=Executors.newSingleThreadExecutor();
        try{
            Future<Boolean> refresh=pool.submit(()->h.check(true));
            check(store.entered.await(3,TimeUnit.SECONDS),"same-version preference commit started");
            first.close();
            try(RoundResources second=h.acquireRound("two")){
                check(second.version.equals("1") && second.source.contains("GitHub"),"metadata update cannot delay ready version");
                store.resume.countDown();
                check(refresh.get(2,TimeUnit.SECONDS),"same-version confirmation completed");
                expect(h,1,Origin.GITHUB);
                check(h.status().state.pending==null && h.status().state.lastOrigin==Origin.R2,"publish preserved");
                expect(app(dir,routes),1,Origin.GITHUB);
            }
        }finally{first.close();store.resume.countDown();pool.shutdownNow();}
        java.util.concurrent.atomic.AtomicBoolean once=new java.util.concurrent.atomic.AtomicBoolean(true);
        RecognitionResources retry=new RecognitionResources(new ResourceStore(work.resolve(dir),verifier),routes,job->{
            if(once.getAndSet(false))throw new java.util.concurrent.RejectedExecutionException("first dispatch refused");
            job.run();
        });
        check(!retry.check(false) && retry.check(false),"rejected dispatch must not consume auto-check window");
        check(!retry.check(false),"successful dispatch retains throttle");
        once.set(true);
        check(!retry.check(true) && retry.status().cooldownSeconds==0 && retry.check(true),"manual retry after rejected dispatch");
        check(!retry.check(true) && !retry.check(false),"manual and auto throttled independently");
        System.out.println("PASS pending promotion during metadata commit, rejected executor retry, persistent preference");
    }

    static void budgets(LocalRelease gh,LocalRelease r2)throws Exception{
        long shortLimit=2*SECOND;
        for(boolean gitFirst:new boolean[]{true,false}){
            String dir="slow-"+gitFirst;
            same(gh,r2,1);
            RecognitionResources init=app(dir,new ResourceMirrors(gitFirst?gh.client:r2.cloud,null));
            enabled(init);
            fetch(init,1,gitFirst?Origin.GITHUB:Origin.R2);
            same(gh,r2,2);
            Blocked freeze=new Blocked(gitFirst?gh:r2,gitFirst?"/manifest.json":PAYLOAD);
            ResourceMirrors pair=new ResourceMirrors(gitFirst?new ResourceReleases(LocalRelease.REPO,freeze):gh.client,
                    gitFirst?r2.cloud:ResourceReleases.r2(LocalRelease.CUSTOM,freeze),shortLimit);
            RecognitionResources h=app(dir,pair);
            try{
                long start=System.nanoTime();
                fetch(h,2,gitFirst?Origin.R2:Origin.GITHUB);
                long elapsed=System.nanoTime()-start;
                check(freeze.entered.getCount()==0 && elapsed<shortLimit+SECOND,"bounded peer fallback");
                System.out.println("PASS stalled "+(gitFirst?"GitHub head -> R2":"R2 payload -> GitHub")
                        +" elapsedMs="+TimeUnit.NANOSECONDS.toMillis(elapsed));
            }finally{freeze.release();}
        }
        same(gh,r2,1);
        Blocked optional=new Blocked(r2,"/manifest.sig");
        ResourceMirrors available=new ResourceMirrors(gh.client,ResourceReleases.r2(LocalRelease.CUSTOM,optional),shortLimit);
        RecognitionResources fallback=app("slow-alternate",available);
        enabled(fallback);
        try{
            fetch(fallback,1,Origin.GITHUB);
            check(optional.entered.getCount()==0 && fallback.status().detail.contains("另一渠道暂不可用"),
                    "an unresponsive alternate leaves a usable primary enough payload time");
        }finally{optional.release();}
        same(gh,r2,1);
        Blocked a=new Blocked(gh,"/manifest.json"),b=new Blocked(r2,"/manifest.json");
        long limit=Boolean.getBoolean("mirror.fullBudget")?ResourceMirrors.BUDGET:shortLimit;
        ResourceMirrors routes=new ResourceMirrors(new ResourceReleases(LocalRelease.REPO,a),
                ResourceReleases.r2(LocalRelease.CUSTOM,b),limit);
        RecognitionResources h=app("total",routes);
        enabled(h);
        try{
            long start=System.nanoTime();
            fetch(h,0,null);
            long elapsed=System.nanoTime()-start;
            check(a.entered.getCount()==0 && b.entered.getCount()==0,"both attempts began");
            check(elapsed>=limit-SECOND/10 && elapsed<limit+SECOND,"one global timeout");
            check(h.status().state.highest==0 && !h.status().checking,"no late publish");
            System.out.println("PASS two stalled resolvers, one budgetMs="+TimeUnit.NANOSECONDS.toMillis(limit)
                    +" elapsedMs="+TimeUnit.NANOSECONDS.toMillis(elapsed));
        }finally{a.release();b.release();}
        expect(app("total",routes),0,null);
    }

    static void cancel(LocalRelease gh,LocalRelease r2)throws Exception{
        same(gh,r2,1);
        r2.received.clear();
        gh.failStatus=503;
        Blocked waiting=new Blocked(r2,PAYLOAD);
        ResourceMirrors routes=new ResourceMirrors(gh.client,ResourceReleases.r2(LocalRelease.CUSTOM,waiting),5*SECOND);
        RecognitionResources h=app("cancel",routes);
        enabled(h);
        ExecutorService pool=Executors.newFixedThreadPool(2);
        try{
            Future<Boolean> f=pool.submit(()->h.check(true));
            check(waiting.entered.await(3,TimeUnit.SECONDS),"fallback has started");
            check(!h.check(true),"no overlapping probes");
            Future<String> snap=pool.submit(()->{
                try(RoundResources round=h.acquireRound("concurrent")){return round.version;}
            });
            check(snap.get(1,TimeUnit.SECONDS).equals("builtin"),"no HTTP wait in acquireRound");
            check(h.control(Control.DISABLE),"disable during fallback");
            enabled(h);
            check(f.get(2,TimeUnit.SECONDS) && !h.status().checking,"cancel without resolver response");
            check(h.status().state.highest==0 && h.status().state.lastOrigin==null,"no stale preference");
        }finally{
            waiting.release();
            pool.shutdownNow();
        }
        expect(app("cancel",routes),0,null);
        fetch(h,1,Origin.R2);
        check(Collections.frequency(r2.received,OBJECT+"1"+PAYLOAD)==1,
                "stale connector must not send a GET after disable and re-enable");
        System.out.println("PASS in-flight fallback cancellation, nonblocking round and clean re-enable");
    }

    public static void main(String[] args)throws Exception{
        work=Files.createDirectories(Paths.get(args[1]));
        sample=Files.readAllBytes(Paths.get(args[0]));
        key=ResourcePackager.ephemeral();
        verifier=new ResourcePack.Verifier(key.getPublic().getEncoded(),25,"test");
        try(LocalRelease gh=new LocalRelease();LocalRelease r2=new LocalRelease()){
            policy(gh,r2,Paths.get(args[2]));
            switching(gh,r2);
            drift(gh,r2);
            legacy(gh,r2);
            cut(gh,r2);
            laggingPrimary(gh,r2);
            overlap(gh,r2);
            budgets(gh,r2);
            cancel(gh,r2);
        }
        System.out.println("PASS mirror assertions="+count+" (two independent loopback services)");
    }
}
