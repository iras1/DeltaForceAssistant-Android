package local.delta.collector;

import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;

final class Webhook {
    static final String TEST="推送测试成功。这是一条测试消息，无需处理。";
    static String failureMessage(String report){
        // Only the first line is the stop reason. Later lines contain partial station results.
        String reason=report.split("\\n",2)[0].replaceFirst("^已暂停[：:]?","").trim();
        return "任务异常\n"+(reason.isEmpty()?"未能完成当前任务":reason);
    }
    static boolean valid(String endpoint){
        try{
            URI uri=new URI(endpoint);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost()!=null &&
                    uri.getRawUserInfo()==null && uri.getRawFragment()==null &&
                    uri.getPort()!=0 && uri.getPort()<=65535;
        }catch(Exception e){return false;}
    }
    static JSONObject payload(String host,String summary)throws Exception{
        return payload(PushChannel.detect(host),"",summary);
    }
    static JSONObject payload(PushChannel type,String key,String summary)throws Exception{
        String message="【特勤处助手】"+summary;
        JSONObject body=new JSONObject();
        switch(type){
            case FEISHU:return body.put("msg_type","text").put("content",new JSONObject().put("text",message));
            case WECHAT:
            case DING:return body.put("msgtype","text").put("text",new JSONObject().put("content",message));
            case BARK:return body.put("title","特勤处助手").put("body",summary).put("device_key",key);
            default:return body.put("text",message);
        }
    }
    static boolean accepted(String host,String response)throws Exception{
        return accepted(PushChannel.detect(host),response);
    }
    static boolean accepted(PushChannel type,String response)throws Exception{
        if(type==PushChannel.AUTO)return true;
        JSONObject obj=new JSONObject(response);
        switch(type){
            case WECHAT:
            case DING:return obj.optInt("errcode",-1)==0;
            case FEISHU:return obj.optInt("code",obj.optInt("StatusCode",-1))==0;
            case BARK:return obj.optInt("code",-1)==200;
            case NTFY:return !obj.optString("id","").isEmpty() && "message".equals(obj.optString("event"));
            default:return false;
        }
    }
    static boolean send(String endpoint,String summary){
        return send(PushChannel.AUTO,new String[]{endpoint},summary);
    }
    static boolean send(PushChannel type,String[] values,String summary){
        if(!valid(values[0]))return false;
        HttpURLConnection c=null;
        try{
            URL url=new URL(values[0]);
            if(type==PushChannel.AUTO)type=PushChannel.detect(url.getHost());
            c=(HttpURLConnection)url.openConnection();
            c.setRequestMethod("POST");
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            c.setDoOutput(true);
            boolean plain=type==PushChannel.NTFY;
            c.setRequestProperty("Content-Type",(plain?"text/plain":"application/json")+"; charset=utf-8");
            if(plain && !values[1].isEmpty())c.setRequestProperty("Authorization","Bearer "+values[1]);
            String body=plain?"【特勤处助手】"+summary:payload(type,values.length>1?values[1]:"",summary).toString();
            byte[] data=body.getBytes(StandardCharsets.UTF_8);
            c.setFixedLengthStreamingMode(data.length);
            try(OutputStream out=c.getOutputStream()){out.write(data);}
            if(c.getResponseCode()/100!=2)return false;
            if(type==PushChannel.AUTO)return true;
            try(InputStream in=c.getInputStream()){
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                byte[] buffer=new byte[2048];
                for(int n;(n=in.read(buffer))!=-1;){
                    if(bytes.size()+n>65536 || Thread.currentThread().isInterrupted())return false;
                    bytes.write(buffer,0,n);
                }
                return accepted(type,new String(bytes.toByteArray(),StandardCharsets.UTF_8));
            }
        }catch(Exception error){return false;}
        finally{if(c!=null)c.disconnect();}
    }
}
