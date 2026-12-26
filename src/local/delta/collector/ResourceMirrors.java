package local.delta.collector;

import java.security.GeneralSecurityException;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import local.delta.collector.ResourcePack.Origin;
import local.delta.collector.ResourceStore.State;

/** One check has one network budget. The two transports never share bytes, redirects or workers. */
final class ResourceMirrors {
    static final long RECENT=TimeUnit.HOURS.toMillis(24);
    static final long BUDGET=TimeUnit.SECONDS.toNanos(25);
    private final ResourceReleases first,other;
    private final long budget;

    static ResourceMirrors configured(String repository,String domain){
        ResourceReleases github=null,r2=null;
        try{if(repository!=null && !repository.isEmpty())github=new ResourceReleases(repository);}
        catch(IllegalArgumentException invalid){/* Never interpolate an invalid path. */}
        try{if(domain!=null && !domain.isEmpty())r2=ResourceReleases.r2(domain);}
        catch(IllegalArgumentException invalid){/* An invalid mirror cannot widen the GitHub allowlist. */}
        if(github==null && r2==null)return null;
        return github==null?new ResourceMirrors(r2,null):new ResourceMirrors(github,r2);
    }

    ResourceMirrors(ResourceReleases first,ResourceReleases other){this(first,other,BUDGET);}

    // A shorter budget can be injected into the desktop fixtures, never extended by remote data.
    ResourceMirrors(ResourceReleases first,ResourceReleases other,long budget){
        if(first==null || (other!=null && first.origin==other.origin) || budget<=0 || budget>BUDGET)
            throw new IllegalArgumentException("Invalid resource channels");
        this.first=first;
        this.other=other;
        this.budget=budget;
    }

    ResourceReleases preferred(State state,long now){
        if(other==null)return first;
        boolean recent=state.verifiedAt>0 && state.verifiedAt<=now && now-state.verifiedAt<RECENT;
        Origin choice=recent && state.lastOrigin!=null?state.lastOrigin:Origin.GITHUB;
        return other.origin==choice?other:first;
    }

    String policy(State state){
        if(other==null)return "单一渠道 · "+first.origin.label;
        ResourceReleases primary=preferred(state,System.currentTimeMillis());
        return "双渠道自动切换 · 优先 "+primary.origin.label+"\n备用 "+(primary==first?other:first).origin.label;
    }

    void cancel(){
        first.cancel();
        if(other!=null)other.cancel();
    }

    // Only local strings reach the settings UI. Never expose redirect URLs or network exceptions.
    static final class Failure extends Exception {
        Failure(String reason){super(reason);}
    }

    private static final class Offer {
        final ResourceReleases route;
        final byte[] raw,signature;
        final ResourcePack.Manifest manifest;
        Offer(ResourceReleases route,byte[] raw,byte[] signature,ResourcePack.Manifest manifest){
            this.route=route;
            this.raw=raw;
            this.signature=signature;
            this.manifest=manifest;
        }
    }

    static final class Verified {
        final Origin origin;
        final ResourcePack.Manifest manifest;
        final byte[] raw,signature,data;
        final String detail;
        private Verified(Offer offer,byte[] data,String detail){
            origin=offer.route.origin;
            manifest=offer.manifest;
            raw=offer.raw;
            signature=offer.signature;
            this.data=data;
            this.detail=detail;
        }
    }

    private static void guard(BooleanSupplier cancelled,long deadline)throws Failure{
        if(cancelled.getAsBoolean() || java.lang.Thread.currentThread().isInterrupted())
            throw new CancellationException();
        if(deadline-System.nanoTime()<=0)throw new Failure("资源检查超时");
    }

    private static Offer inspect(ResourceReleases route,ResourcePack.Verifier verifier,
                                 long deadline,BooleanSupplier cancelled)throws Failure{
        guard(cancelled,deadline);
        byte[] raw,signature;
        try{
            raw=route.latest(ResourcePack.MANIFEST,deadline,cancelled);
            guard(cancelled,deadline);
            signature=route.latest(ResourcePack.SIGNATURE,deadline,cancelled);
        }catch(java.io.IOException invalid){throw new Failure("清单下载失败");}
        guard(cancelled,deadline);
        try{
            return new Offer(route,raw,signature,verifier.verify(raw,signature));
        }catch(GeneralSecurityException invalid){throw new Failure("资源签名未通过");}
        catch(Exception invalid){throw new Failure("清单或适用版本不符合要求");}
    }

    private static Verified read(Offer offer,long deadline,BooleanSupplier cancelled,String detail)throws Failure{
        guard(cancelled,deadline);
        byte[] data;
        try{data=offer.route.payload(offer.manifest,deadline,cancelled);}
        catch(java.io.IOException invalid){throw new Failure("资源包下载失败");}
        guard(cancelled,deadline);
        try{offer.manifest.load(-1,data,offer.route.origin);}
        catch(Exception invalid){throw new Failure("资源包大小、摘要或内容无效");}
        guard(cancelled,deadline);
        return new Verified(offer,data,detail);
    }

    private static boolean inUse(State state,long version){
        return state.active.version==version || (state.pending!=null && state.pending.version==version);
    }

    private long probeDeadline(State state,Offer candidate,long end){
        if(candidate==null)return end;
        ResourcePack.Manifest m=candidate.manifest;
        // Leave the whole remainder to the alternate if the first endpoint has nothing usable.
        if(m.version<state.highest || (m.version==state.highest && (!m.fingerprint.equals(state.fingerprint)
                || !inUse(state,m.version))))return end;
        long now=System.nanoTime(),left=end-now;
        // An already known head is more likely to hide a new release. Reserve time to load a
        // usable first response if the other endpoint never answers.
        return now+(m.version==state.highest?Math.min(budget/2,left*2/3):Math.min(budget*3/8,left/2));
    }

    Verified check(State state,ResourcePack.Verifier verifier,BooleanSupplier cancelled)throws Failure{
        long start=System.nanoTime(),end=start+budget;
        ResourceReleases primary=preferred(state,System.currentTimeMillis());
        ResourceReleases backup=primary==first?other:first;
        Offer a=null,b=null;
        try{
            a=inspect(primary,verifier,backup==null?end:start+budget*3/8,cancelled);
        }catch(Failure failure){
            if(backup==null)throw failure;
        }
        if(backup!=null){
            // A fresh first response can itself be a stale cache. Compare both signed manifests,
            // but a slow second endpoint must leave time to fetch the first one's payload.
            guard(cancelled,end);
            long probeEnd=probeDeadline(state,a,end);
            try{b=inspect(backup,verifier,probeEnd,cancelled);}
            catch(Failure failure){
                if(a==null)throw new Failure("两个渠道均无法取得有效清单");
            }
        }
        guard(cancelled,end);
        if(a!=null && b!=null && a.manifest.version==b.manifest.version
                && !a.manifest.fingerprint.equals(b.manifest.fingerprint))
            throw new Failure("两个渠道同版本的清单不一致");
        Offer best=a==null || (b!=null && b.manifest.version>a.manifest.version)?b:a;
        long version=best.manifest.version;
        if(version<state.highest)throw new Failure("已忽略旧版本");
        if(version==state.highest){
            if(!best.manifest.fingerprint.equals(state.fingerprint))
                throw new Failure("已拒绝同版本的不同清单");
            if(!inUse(state,version))
                throw new Failure("已跳过此前回退或撤销的版本");
        }
        // Never switch to an older mirror after seeing a newer, compatible signed manifest.
        // Only a peer with the identical verified manifest can supply a replacement payload.
        boolean paired=a!=null && b!=null && a.manifest.version==b.manifest.version;
        String detail=best.route.origin.label+" 已核验";
        if(a==null)detail="首选渠道不可用，已换用 "+best.route.origin.label+" 核验";
        else if(b==null && backup!=null)detail+="，另一渠道暂不可用";
        else if(b!=null && !paired)detail+="，另一渠道版本较旧";
        long now=System.nanoTime();
        try{
            return read(best,paired?now+(end-now)/2:end,cancelled,detail);
        }catch(Failure failure){
            if(!paired)throw failure;
            guard(cancelled,end);
            try{return read(b,end,cancelled,"首选渠道的资源包不可用，已换用 "+b.route.origin.label+" 核验");}
            catch(Failure invalid){throw new Failure("两个渠道的资源包均不可用");}
        }
    }
}
