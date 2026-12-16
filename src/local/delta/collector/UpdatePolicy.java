package local.delta.collector;

import java.net.URL;
import java.util.regex.*;

final class UpdatePolicy {
    private static final Pattern APK=Pattern.compile("TeqinchuAssistant-([0-9]+\\.[0-9]+\\.[0-9]+)-([1-9][0-9]{0,9})-arm64-v8a\\.apk");
    static int code(String name,String tag){
        Matcher m=APK.matcher(name);
        if(!m.matches() || !tag.equals("v"+m.group(1)))return 0;
        long code=Long.parseLong(m.group(2));
        return code<=2100000000? (int)code:0;
    }
    static boolean allowed(URL url){
        String host=url.getHost();
        return "https".equals(url.getProtocol()) && url.getUserInfo()==null && (url.getPort()==-1 || url.getPort()==443)
            && ("release-assets.githubusercontent.com".equals(host) || "objects.githubusercontent.com".equals(host));
    }
    static boolean due(long now,long last){return due(now,last,false);}
    static boolean due(long now,long last,boolean retry){
        return last==0 || now<last || now-last>=(retry?3600000L:86400000L);
    }
    static String failure(int status){
        if(status==404)return "暂无可访问的正式版本。仓库可能尚未公开，或还没有发布正式版。";
        if(status==403 || status==429)return "GitHub 暂时限制访问，请稍后再试。";
        return "无法获取版本信息，请稍后再试。";
    }
}
