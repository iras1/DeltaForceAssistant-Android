package local.delta.collector;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The production URL policy runs unchanged. Only the final socket is replaced by localhost. */
final class LocalRelease implements AutoCloseable, ResourceReleases.Connector {
    static final String REPO="offline/recognition";
    static final String BASE="/"+REPO+"/releases/";
    static final String LATEST=BASE+"download/recognition-v3/";
    static final String TAG=BASE+"download/resources-v";
    static final String CUSTOM="recognition.example.org";
    static final String R2="/recognition/v3/";
    private final HttpServer http;
    final List<String> requests=Collections.synchronizedList(new ArrayList<String>());
    final List<String> received=Collections.synchronizedList(new ArrayList<String>());
    final ResourceReleases client=new ResourceReleases(REPO,this);
    final ResourceReleases cloud=ResourceReleases.r2(CUSTOM,this);
    volatile byte[] raw,signature,data;
    volatile long version;
    volatile String redirect;
    volatile int failStatus;
    volatile String failPath;
    volatile boolean chunked;
    volatile String encoding;

    LocalRelease()throws IOException{
        http=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        http.createContext("/",this::serve);
        http.start();
    }

    void set(KeyPair keys,long version,byte[] rules)throws Exception{
        pack(keys,version,Collections.singletonMap(WarehouseTerms.FILE,rules));
    }

    void pack(KeyPair keys,long version,java.util.Map<String,byte[]> files)throws Exception{
        this.version=version;
        data=ResourcePackager.pack(files);
        raw=ResourcePackager.manifest(version,25,25,"测试资源 "+version,data);
        signature=ResourcePackager.sign(keys,raw);
        requests.clear();
    }

    void edit(KeyPair keys,String from,String to)throws Exception{
        String content=new String(raw,StandardCharsets.UTF_8);
        if(!content.contains(from))throw new AssertionError("test manifest did not contain "+from);
        raw=content.replace(from,to).getBytes(StandardCharsets.UTF_8);
        signature=ResourcePackager.sign(keys,raw);
    }

    ResourcePack.Verifier mirror(Path root)throws Exception{
        version=1;
        raw=Files.readAllBytes(root.resolve("releases/download/recognition-v3/manifest.json"));
        signature=Files.readAllBytes(root.resolve("releases/download/recognition-v3/manifest.sig"));
        data=Files.readAllBytes(root.resolve("releases/download/resources-v1/script.zip"));
        return new ResourcePack.Verifier(Files.readAllBytes(root.resolve("test-public.spki")),25,"test");
    }

    ResourcePack.Verifier cloudMirror(Path root)throws Exception{
        Path prefix=root.resolve("r2/recognition/v3");
        version=1;
        raw=Files.readAllBytes(prefix.resolve("latest/manifest.json"));
        signature=Files.readAllBytes(prefix.resolve("latest/manifest.sig"));
        data=Files.readAllBytes(prefix.resolve("resources-v1/script.zip"));
        return new ResourcePack.Verifier(Files.readAllBytes(root.resolve("test-public.spki")),25,"test");
    }

    @Override public HttpURLConnection open(URL url)throws IOException{
        if(!url.getProtocol().equals("https"))throw new AssertionError("Protocol");
        String host=url.getHost();
        if(host.equals(CUSTOM)){
            if(!url.getPath().startsWith(R2) || url.getQuery()!=null || url.getPort()!=-1)
                throw new AssertionError("Unexpected R2 object");
        }else if(!host.equals("github.com") && !host.equals("release-assets.githubusercontent.com"))
            throw new AssertionError("Unexpected host");
        requests.add(url.getPath());
        URL local=new URL("http","127.0.0.1",http.getAddress().getPort(),url.getFile());
        return (HttpURLConnection)local.openConnection(Proxy.NO_PROXY);
    }

    private void redirect(HttpExchange x,String to)throws IOException{
        x.getResponseHeaders().set("Location",to);
        x.sendResponseHeaders(302,-1);
    }

    private void serve(HttpExchange x)throws IOException{
        try{
            String path=x.getRequestURI().getPath();
            received.add(path);
            if(!x.getRequestMethod().equals("GET") || x.getRequestHeaders().containsKey("Authorization")
                    || x.getRequestHeaders().containsKey("Cookie"))throw new AssertionError("Unexpected request data");
            if(failStatus!=0 && (failPath==null || failPath.equals(path))){x.sendResponseHeaders(failStatus,-1);return;}
            String name=path.substring(path.lastIndexOf('/')+1);
            String versioned=TAG+version+"/";
            if(path.startsWith(LATEST)){
                redirect(x,redirect==null?"https://release-assets.githubusercontent.com/assets/"+name+"?local=1":redirect);
                return;
            }
            if(path.startsWith(versioned)){
                redirect(x,"https://release-assets.githubusercontent.com/assets/"+name+"?local=1");
                return;
            }
            if(path.startsWith(R2)){
                if(redirect!=null){redirect(x,redirect);return;}
                boolean latest=path.equals(R2+"latest/manifest.json") || path.equals(R2+"latest/manifest.sig");
                if(!latest && !path.equals(R2+"resources-v"+version+"/script.zip")){
                    x.sendResponseHeaders(404,-1);return;
                }
                if(latest && !"no-cache".equals(x.getRequestHeaders().getFirst("Cache-Control"))){
                    x.sendResponseHeaders(412,-1);return;
                }
            }else if(!path.startsWith("/assets/")){x.sendResponseHeaders(404,-1);return;}
            byte[] bytes=name.equals(ResourcePack.MANIFEST)?raw:name.equals(ResourcePack.SIGNATURE)?signature:data;
            if(encoding!=null)x.getResponseHeaders().set("Content-Encoding",encoding);
            x.getResponseHeaders().set("Connection","close");
            x.sendResponseHeaders(200,chunked?0:bytes.length);
            try(OutputStream output=x.getResponseBody()){output.write(bytes);}
        }finally{x.close();}
    }
    @Override public void close(){http.stop(0);}
}
