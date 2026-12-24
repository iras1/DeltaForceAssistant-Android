package local.delta.collector;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;
import javax.net.ssl.HttpsURLConnection;
import local.delta.collector.ResourcePack.Origin;

/** All asset names and release tags are local constants or a verified positive version number. */
final class ResourceReleases {
    interface Connector {HttpURLConnection open(URL url)throws IOException;}
    private static final Connector HTTPS=url->(HttpsURLConnection)url.openConnection();
    private static final String[] RESERVED={"r2.dev","cloudflarestorage.com","github.com","github.io",
            "githubusercontent.com","githubassets.com","githubapp.com","github.dev","localhost"};
    final Origin origin;
    private final String domain,root;
    private final Connector connector;
    private volatile FutureTask<byte[]> request;
    // A resolver or read can outlive the platform timeouts. Bound both the caller's wait and
    // the number of blocked sockets. A late task can only return bytes, never commit a pack.
    private final ThreadPoolExecutor transfers=new ThreadPoolExecutor(1,1,15,TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1),r->{
                java.lang.Thread t=new java.lang.Thread(r,"resource-transfer");
                t.setDaemon(true);
                return t;
            });

    ResourceReleases(String repository){
        this(repository,HTTPS);
    }
    ResourceReleases(String repository,Connector connector){
        if(repository==null || !repository.matches("[A-Za-z0-9][A-Za-z0-9-]{0,38}/[A-Za-z0-9_.-]{1,100}")
                || repository.endsWith("/.") || repository.endsWith("/.."))
            throw new IllegalArgumentException("Invalid repository");
        origin=Origin.GITHUB;
        domain="github.com";
        this.root="/"+repository+"/releases/";
        this.connector=connector;
        transfers.allowCoreThreadTimeOut(true);
    }

    static ResourceReleases r2(String domain){return r2(domain,HTTPS);}
    static ResourceReleases r2(String domain,Connector connector){
        // The build specifies exactly one ASCII hostname, never a user-provided base URL.
        if(domain==null || domain.length()>253 || domain.indexOf('.')<1)
            throw new IllegalArgumentException("Missing custom domain");
        String[] labels=domain.split("\\.",-1);
        for(String label:labels){
            if(!label.matches("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?"))
                throw new IllegalArgumentException("Invalid domain label");
        }
        if(!labels[labels.length-1].matches("[a-z]{2,63}|xn--[a-z0-9-]+"))
            throw new IllegalArgumentException("Expected a DNS hostname");
        for(String suffix:RESERVED){
            if(domain.equals(suffix) || domain.endsWith("."+suffix))
                throw new IllegalArgumentException("Expected a dedicated custom domain");
        }
        return new ResourceReleases(connector,domain);
    }

    private ResourceReleases(Connector connector,String domain){
        this.domain=domain;
        this.connector=connector;
        origin=Origin.R2;
        root="/recognition/v2/";
        transfers.allowCoreThreadTimeOut(true);
    }

    byte[] latest(String name,long deadline)throws IOException{
        return latest(name,deadline,()->false);
    }

    byte[] latest(String name,long deadline,BooleanSupplier cancelled)throws IOException{
        if(!ResourcePack.MANIFEST.equals(name) && !ResourcePack.SIGNATURE.equals(name))
            throw new IllegalArgumentException("Invalid release file");
        return get(root+(origin==Origin.R2?"latest/":"latest/download/")+name,name,
                name.equals(ResourcePack.MANIFEST)?ResourcePack.MAX_MANIFEST:ResourcePack.MAX_SIGNATURE,deadline,cancelled);
    }

    byte[] payload(ResourcePack.Manifest manifest,long deadline,BooleanSupplier cancelled)throws IOException{
        return get(root+(origin==Origin.R2?"resources-v":"download/resources-v")+manifest.version+"/"
                +WarehouseTerms.FILE,null,manifest.size,deadline,cancelled);
    }

    private static int timeout(long deadline,BooleanSupplier cancelled)throws IOException{
        long ms=TimeUnit.NANOSECONDS.toMillis(deadline-System.nanoTime());
        if(ms<=0 || java.lang.Thread.currentThread().isInterrupted() || cancelled.getAsBoolean())
            throw new IOException("Stopped resource download");
        return (int)Math.min(ms,5000);
    }

    private static boolean host(URI uri,String name){
        return name.equals(uri.getRawAuthority()) || (name+":443").equals(uri.getRawAuthority());
    }

    void cancel(){
        FutureTask<byte[]> current=request;
        if(current!=null)current.cancel(true);
    }

    private byte[] get(String path,String latest,int limit,long deadline,BooleanSupplier cancelled)throws IOException{
        FutureTask<byte[]> task=new FutureTask<>(()->load(path,latest,limit,deadline,cancelled));
        request=task;
        try{
            // Cover a control that arrived just before the task became visible to cancel().
            timeout(deadline,cancelled);
            transfers.execute(task);
            return task.get(deadline-System.nanoTime(),TimeUnit.NANOSECONDS);
        }catch(InterruptedException stopped){
            java.lang.Thread.currentThread().interrupt();
            throw new IOException("Interrupted resource transfer");
        }catch(ExecutionException failed){
            if(failed.getCause() instanceof Error)throw (Error)failed.getCause();
            throw new IOException("Resource transfer failed");
        }catch(CancellationException | TimeoutException | RejectedExecutionException stopped){
            throw new IOException("Stopped resource transfer");
        }finally{
            task.cancel(true);
            transfers.remove(task);
            request=null;
        }
    }

    private byte[] load(String path,String latest,int limit,long deadline,BooleanSupplier cancelled)throws IOException{
        URI uri=URI.create("https://"+domain+path);
        boolean mutable=latest!=null;
        boolean asset=false;
        for(int hop=0;hop<=4;hop++){
            timeout(deadline,cancelled);
            if(!"https".equals(uri.getScheme()) || uri.getRawFragment()!=null || uri.getRawUserInfo()!=null)
                throw new IOException("Unsafe release redirect");
            if(origin==Origin.R2){
                if(hop!=0 || !domain.equals(uri.getRawAuthority()) || !path.equals(uri.getRawPath())
                        || uri.getRawQuery()!=null)throw new IOException("Unexpected mirror URL");
            }else if(host(uri,"github.com")){
                if(asset || uri.getRawQuery()!=null)throw new IOException("Unexpected repository redirect");
                if(!path.equals(uri.getRawPath())){
                    if(latest==null || !uri.getRawPath().matches(Pattern.quote(root+"download/")
                            +"resources-v[1-9][0-9]{0,18}/"+Pattern.quote(latest)))
                        throw new IOException("Unexpected release tag");
                    path=uri.getRawPath();
                    latest=null;
                }
            }else if(host(uri,"release-assets.githubusercontent.com") || host(uri,"objects.githubusercontent.com")){
                asset=true;
            }else throw new IOException("Unknown asset host");
            HttpURLConnection c=connector.open(uri.toURL());
            try{
                c.setInstanceFollowRedirects(false);
                c.setUseCaches(false);
                c.setRequestMethod("GET");
                c.setRequestProperty("Accept-Encoding","identity");
                if(mutable)c.setRequestProperty("Cache-Control","no-cache");
                // A slow connector can swallow an interrupt. Recheck the host ticket before GET.
                c.setConnectTimeout(timeout(deadline,cancelled));
                c.setReadTimeout(timeout(deadline,cancelled));
                int status=c.getResponseCode();
                timeout(deadline,cancelled);
                if(status==200)return read(c,limit,deadline,cancelled);
                if(origin==Origin.R2)throw new IOException("Expected a direct R2 object");
                if(status!=301 && status!=302 && status!=303 && status!=307 && status!=308)
                    throw new IOException("Release unavailable");
                String location=c.getHeaderField("Location");
                if(location==null || location.isEmpty())throw new IOException("Missing release location");
                try{uri=uri.resolve(location);}catch(IllegalArgumentException e){throw new IOException("Invalid redirect");}
            }finally{c.disconnect();}
        }
        throw new IOException("Too many redirects");
    }

    private static byte[] read(HttpURLConnection c,int limit,long deadline,BooleanSupplier cancelled)throws IOException{
        String encoding=c.getContentEncoding();
        long length=c.getContentLengthLong();
        if((encoding!=null && !"identity".equalsIgnoreCase(encoding)) || length>limit || length==0)
            throw new IOException("Invalid asset size or encoding");
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] buffer=new byte[1024];
        try(InputStream input=c.getInputStream()){
            for(;;){
                timeout(deadline,cancelled);
                // One sentinel byte distinguishes an exact, chunked response from an oversized one.
                int n=input.read(buffer,0,Math.min(buffer.length,limit+1-out.size()));
                if(n<0)break;
                if(n==0 || out.size()+n>limit)throw new IOException("Invalid asset length");
                out.write(buffer,0,n);
            }
        }
        timeout(deadline,cancelled);
        if(out.size()==0 || (length>=0 && length!=out.size()))throw new IOException("Truncated release");
        return out.toByteArray();
    }
}
