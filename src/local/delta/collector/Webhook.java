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
            URL url=new URL(endpoint);
            return "https".equals(url.getProtocol()) && !url.getHost().isEmpty();
        }catch(Exception e){return false;}
    }
    static JSONObject payload(String host,String summary)throws Exception{
        String message="【特勤处助手】"+summary;
        JSONObject body=new JSONObject();
        if(host.endsWith(".feishu.cn") || host.endsWith(".larksuite.com"))
            return body.put("msg_type","text").put("content",new JSONObject().put("text",message));
        if(host.endsWith(".dingtalk.com"))
            return body.put("msgtype","text").put("text",new JSONObject().put("content",message));
        return body.put("text",message);
    }
    static boolean accepted(String host,String response)throws Exception{
        if(host.endsWith(".dingtalk.com"))return new JSONObject(response).optInt("errcode",-1)==0;
        return true;
    }
    static boolean send(String endpoint,String summary){
        if(!valid(endpoint))return false;
        HttpURLConnection c=null;
        try{
            URL url=new URL(endpoint);
            String host=url.getHost().toLowerCase(java.util.Locale.ROOT);
            c=(HttpURLConnection)url.openConnection();
            c.setRequestMethod("POST");
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type","application/json; charset=utf-8");
            byte[] data=payload(host,summary).toString().getBytes(StandardCharsets.UTF_8);
            c.setFixedLengthStreamingMode(data.length);
            try(OutputStream out=c.getOutputStream()){out.write(data);}
            if(c.getResponseCode()/100!=2)return false;
            if(!host.endsWith(".dingtalk.com"))return true;
            try(InputStream in=c.getInputStream()){
                return accepted(host,new String(ProfitPlan.bytes(in,65536),StandardCharsets.UTF_8));
            }
        }catch(Exception error){return false;}
        finally{if(c!=null)c.disconnect();}
    }
}
