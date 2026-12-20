package local.delta.collector;

import java.net.*;
import java.io.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static java.nio.charset.StandardCharsets.*;
import static local.delta.collector.PushChannel.*;

public class PushChecks {
    static void check(boolean value){if(!value)throw new AssertionError();}
    static class Mock extends HttpURLConnection{
        ByteArrayOutputStream sent=new ByteArrayOutputStream();
        String response="{}";
        int status=200;
        Mock(URL url){super(url);}
        public void disconnect(){}
        public void connect(){}
        public boolean usingProxy(){return false;}
        public int getResponseCode(){return status;}
        public InputStream getInputStream(){return new ByteArrayInputStream(response.getBytes(UTF_8));}
        public OutputStream getOutputStream(){return sent;}
        String body(){return new String(sent.toByteArray(),UTF_8);}
    }
    static Mock mock;
    static String reply;
    static int status=200;
    public static void main(String[] args)throws Exception{
        try{run();System.out.println("PushChecks OK");}
        catch(Throwable failure){failure.printStackTrace();System.exit(1);}
        System.exit(0);
    }

    static void run()throws Exception{
        URL.setURLStreamHandlerFactory(protocol->new URLStreamHandler(){
            protected URLConnection openConnection(URL url){
                mock=new Mock(url);mock.response=reply;mock.status=status;return mock;
            }
        });
        String url="https://example.invalid/topic";
        check(!Webhook.valid("http://example.invalid") && !Webhook.valid("https://x@example.invalid"));
        check(Webhook.send(url,"中文") && mock.body().contains("中文"));
        check(!mock.getInstanceFollowRedirects() && mock.getReadTimeout()==8000);
        reply="{\"errcode\":0}";
        for(String host:new String[]{"qyapi.weixin.qq.com","oapi.dingtalk.com"}){
            check(Webhook.send("https://"+host+"/","test") && mock.body().contains("msgtype"));
        }
        reply="{\"errcode\":310000}";
        check(!Webhook.send(WECHAT,new String[]{url},"test"));
        reply="{\"StatusCode\":0}";
        check(Webhook.send("https://open.feishu.cn/","test") && mock.body().contains("msg_type"));
        check(!Webhook.accepted(FEISHU,"{\"code\":4}"));
        reply="{\"id\":\"abc\",\"event\":\"message\"}";
        check(Webhook.send(NTFY,new String[]{url,"abc"},"中文") && mock.body().endsWith("中文"));
        check("Bearer abc".equals(mock.getRequestProperty("Authorization")));
        check(NTFY.invalid(new String[]{url,"a\nb"})==1);
        reply="{\"code\":200}";
        check(Webhook.send(BARK,new String[]{url+"/push","abc"},"中文") && mock.body().contains("device_key"));
        status=302;check(!Webhook.send(url,"test"));
        check(EMAIL.invalid(new String[]{"smtp.example.org","a@b.com","abc","x@y.com\r\nCC:x"})==3);
        check(!Smtp.send("smtp.example.org",25,"a@b.com","abc","x@y.com","test"));
        String responses="220 ready\r\n250-server\r\n250 AUTH LOGIN\r\n334 user\r\n334 pass\r\n235 ok\r\n250 ok\r\n251 ok\r\n354 go\r\n250 accepted\r\n";
        for(boolean good:new boolean[]{true,false}){
            ByteArrayOutputStream sent=new ByteArrayOutputStream();
            String script=good?responses:responses.replace("235 ok","535 denied");
            Smtp client=new Smtp(new ByteArrayInputStream(script.getBytes(US_ASCII)),sent);
            try{client.submit(InetAddress.getLoopbackAddress(),"a@b.com","abc","x@y.com","中文");check(good);}
            catch(IOException e){check(!good);}
            String wire=sent.toString("US-ASCII");
            check(wire.contains("AUTH LOGIN\r\n") && wire.contains("YWJj\r\n"));
            check(wire.contains("DATA\r\n")==good);
            if(good)check(wire.contains("5Lit5paH\r\n.\r\nQUIT"));
        }
        CountDownLatch all=new CountDownLatch(3);
        AtomicInteger passed=new AtomicInteger();
        DING.execute(()->{Thread.sleep(5000);return true;},100,ok->{if(!ok)passed.incrementAndGet();all.countDown();});
        BARK.execute(()->{throw new IOException();},1500,ok->{if(!ok)passed.incrementAndGet();all.countDown();});
        FEISHU.execute(()->true,1500,ok->{if(ok)passed.incrementAndGet();all.countDown();});
        check(all.await(2,TimeUnit.SECONDS) && passed.get()==3);
        CountDownLatch queued=new CountDownLatch(3);
        for(int i=0;i<3;i++)EMAIL.execute(()->{Thread.sleep(150);return true;},350,ok->{if(ok)queued.countDown();});
        check(queued.await(2,TimeUnit.SECONDS));
    }
}
