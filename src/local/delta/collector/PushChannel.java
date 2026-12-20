package local.delta.collector;

import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

enum PushChannel {
    AUTO("通用 Webhook","兼容旧配置，自动识别钉钉、飞书和企业微信。","HTTPS Webhook 地址"),
    WECHAT("企业微信群机器人","粘贴群机器人完整地址，包含 key。","HTTPS Webhook 地址"),
    EMAIL("邮件","仅支持 SMTP 隐式 TLS 465 和 AUTH LOGIN。请使用邮箱授权码。","SMTP 主机，如 smtp.qq.com","发件邮箱","邮箱授权码","收件邮箱"),
    NTFY("ntfy","请用私有主题。公开主题可能被他人订阅。","HTTPS 主题地址，如 https://ntfy.sh/主题名","访问令牌（选填）"),
    BARK("Bark","支持官方及自建服务。地址不含设备密钥。","HTTPS 推送地址，如 https://api.day.app/push","设备密钥"),
    DING("钉钉","安全关键词可设为「特勤处」。","HTTPS Webhook 地址"),
    FEISHU("飞书 / Lark","支持文本机器人，不支持加签。","HTTPS Webhook 地址");

    final String title,help;
    final String[] fields;
    PushChannel(String title,String help,String... fields){
        this.title=title;this.help=help;this.fields=fields;
    }
    static PushChannel detect(String host){
        host=host.toLowerCase(Locale.ROOT);
        if(host.endsWith(".feishu.cn") || host.endsWith(".larksuite.com"))return FEISHU;
        if(host.endsWith(".dingtalk.com"))return DING;
        if(host.equals("qyapi.weixin.qq.com"))return WECHAT;
        return AUTO;
    }
    int invalid(String[] values){
        for(int i=0;i<fields.length;i++){
            String v=values[i];
            if(v.length()>4096 || v.matches("(?s).*\\p{Cntrl}.*") ||
                    (v.isEmpty() && !(this==NTFY && i==1)))return i;
        }
        if(this==EMAIL){
            if(!Smtp.domain(values[0]))return 0;
            if(!Smtp.mailbox(values[1]))return 1;
            if(values[2].getBytes(java.nio.charset.StandardCharsets.UTF_8).length>381)return 2;
            return Smtp.mailbox(values[3])?-1:3;
        }
        if(!Webhook.valid(values[0]))return 0;
        String path=URI.create(values[0]).getPath();
        if(this==NTFY){
            if(!path.matches(".*/[A-Za-z0-9_-]{1,64}"))return 0;
            if(!values[1].matches("[!-~]*"))return 1;
        }
        if(this==BARK && !path.endsWith("/push"))return 0;
        return -1;
    }

    // One bounded lane per channel. A slow server cannot occupy another channel's slot.
    private final ThreadPoolExecutor lane=new ThreadPoolExecutor(0,1,15,TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(3),r->new Thread(r,"push-"+name()));
    private final ScheduledThreadPoolExecutor clock=new ScheduledThreadPoolExecutor(1);
    { clock.setRemoveOnCancelPolicy(true); clock.setKeepAliveTime(30,TimeUnit.SECONDS); clock.allowCoreThreadTimeOut(true); }

    void dispatch(String[] values,String summary,Consumer<Boolean> result){
        execute(()->{
            if(invalid(values)!=-1)return false;
            if(this==EMAIL)return Smtp.send(values[0],465,values[1],values[2],values[3],"【特勤处助手】"+summary);
            return Webhook.send(this,values,summary);
        },35000,result);
    }
    void execute(Callable<Boolean> send,long timeout,Consumer<Boolean> result){
        AtomicBoolean done=new AtomicBoolean();
        FutureTask<Boolean> job=new FutureTask<>(send);
        Runnable expire=()->{
            if(done.compareAndSet(false,true)){
                job.cancel(true);
                result.accept(false);
            }
        };
        // Bound queue residence separately so a waiting SMTP job gets a full send window.
        ScheduledFuture<?> queued=clock.schedule(expire,timeout*3,TimeUnit.MILLISECONDS);
        Runnable work=()->{
            if(!queued.cancel(false) || done.get())return;
            ScheduledFuture<?> alarm=clock.schedule(expire,timeout,TimeUnit.MILLISECONDS);
            job.run();
            boolean ok=false;
            try{ok=job.get();}catch(Exception ignored){}
            alarm.cancel(false);
            if(done.compareAndSet(false,true))result.accept(ok);
        };
        try{lane.execute(work);}
        catch(RejectedExecutionException busy){
            queued.cancel(false);
            if(done.compareAndSet(false,true))result.accept(false);
        }
    }
}
