package local.delta.collector;
import java.net.URL;
public final class UpdateChecks {
    static int n;
    static void test(boolean ok){if(!ok)throw new AssertionError(n);n++;}
    public static void main(String[] args)throws Exception{
        String tag="v0.19.15",name="TeqinchuAssistant-0.19.15-56-arm64-v8a.apk";
        test(UpdatePolicy.code("TeqinchuAssistant-1.3.1-26-arm64-v8a.apk","v1.3.1")==26);
        test(UpdatePolicy.code("TeqinchuAssistant-1.3.0-25-arm64-v8a.apk","v1.3.0")==25);
        test(UpdatePolicy.code("TeqinchuAssistant-1.2.0-24-arm64-v8a.apk","v1.2.0")==24);
        test(UpdatePolicy.code("TeqinchuAssistant-1.0.1-2-arm64-v8a.apk","v1.0.1")==2);
        test(UpdatePolicy.code("TeqinchuAssistant-1.0.2-3-arm64-v8a.apk","v1.0.2")==3);
        test(UpdatePolicy.code("TeqinchuAssistant-1.0.3-4-arm64-v8a.apk","v1.0.3")==4);
        test(UpdatePolicy.code("TeqinchuAssistant-1.0.4-5-arm64-v8a.apk","v1.0.4")==5);
        test(UpdatePolicy.code("TeqinchuAssistant-1.0.5-6-arm64-v8a.apk","v1.0.5")==6);
        test(UpdatePolicy.code("TeqinchuAssistant-1.0.6-7-arm64-v8a.apk","v1.0.6")==7);
        test(UpdatePolicy.code("TeqinchuAssistant-1.0.8-8-arm64-v8a.apk","v1.0.8")==8);
        test(UpdatePolicy.code("TeqinchuAssistant-1.1.12-12-arm64-v8a.apk","v1.1.12")==12);
        test(UpdatePolicy.code("TeqinchuAssistant-1.1.13-13-arm64-v8a.apk","v1.1.13")==13);
        test(UpdatePolicy.code("TeqinchuAssistant-1.1.14-14-arm64-v8a.apk","v1.1.14")==14);
        test(UpdatePolicy.code(name,tag)==56);
        test(UpdatePolicy.code(name,"v0.19.14")==0);
        for(String bad:new String[]{"0","056","2147483648","-1","99999999999","56x"})
            test(UpdatePolicy.code(name.replace("56",bad),tag)==0);
        test(UpdatePolicy.code(name+".zip",tag)==0);
        test(UpdatePolicy.code("../"+name,tag)==0);
        test(UpdatePolicy.allowed(new URL("https://release-assets.githubusercontent.com/a")));
        for(String bad:new String[]{"http://objects.githubusercontent.com/a","https://objects.githubusercontent.com.evil.invalid/","https://evil.invalid@objects.githubusercontent.com/","https://objects.githubusercontent.com:8080/"})
            test(!UpdatePolicy.allowed(new URL(bad)));
        test(UpdatePolicy.due(1,0));
        test(UpdatePolicy.due(3600001,1,true));
        test(!UpdatePolicy.due(3600000,1,true));
        test(!UpdatePolicy.due(3600001,1,false));
        test(UpdatePolicy.due(86400001L,1));
        test(!UpdatePolicy.due(86400000L,1));
        test(UpdatePolicy.due(1,2));
        test(UpdatePolicy.failure(404).contains("未公开"));
        test(UpdatePolicy.failure(403).equals(UpdatePolicy.failure(429)));
        test(!UpdatePolicy.failure(500).contains("已是"));
        System.out.println(n+" update checks passed");
    }
}
