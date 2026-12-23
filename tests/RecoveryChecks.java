package local.delta.collector;

import local.delta.collector.FlowRecovery.*;
import java.util.*;
import java.io.IOException;

/** Deterministic host tests. No device or operating system operations. */
public final class RecoveryChecks {
    static int n;
    static void test(boolean value){if(!value)throw new AssertionError("case "+(n+1));n++;}
    static Action decide(Page p,Target target,Send pending,boolean expired){
        return FlowRecovery.decide(new Scene(p,0),target,0,pending,expired);
    }
    public static void main(String[] args){
        test(new Scene(Page.MODE,-1,190).same(new Scene(Page.MODE,-1,196)));
        test(!new Scene(Page.MODE,-1,190).same(new Scene(Page.MODE,-1,255)));
        test(!new Scene(Page.STATION,0,65).same(new Scene(Page.STATION,1,65)));
        test(new Scene(Page.NOTICE,-1,801,193).same(new Scene(Page.NOTICE,-1,798,190)));
        test(!new Scene(Page.NOTICE,-1,801,193).same(new Scene(Page.NOTICE,-1,801,232)));
        for(String name:FlowRecovery.STATIONS)test(name.equals(FlowRecovery.title("◀ "+name+" Lv.2")));
        test("特勤处".equals(FlowRecovery.title("特勤处")));
        test(FlowRecovery.title("工作台 技术中心")==null);
        test(FlowRecovery.title("工作台工作台")==null);
        test(FlowRecovery.title("工作").isEmpty());
        test(!FlowRecovery.runningTimer("12:00:00","生产厂"));
        test(!FlowRecovery.runningTimer("08:00:00","一键补齐"));
        test(FlowRecovery.runningTimer("剩余时间：11:59:52","中址"));
        test(FlowRecovery.runningTimer("01:59:52","中止"));
        test(!FlowRecovery.runningTimer("剩余时间","中止"));
        for(String stop:new String[]{"中止制造","终止生产","停止制造","取消制造","暂停生产","制造中","生产中"})
            test(FlowRecovery.stopAction(stop));
        test(!FlowRecovery.stopAction("制造"));
        test(!FlowRecovery.stopAction("生产"));
        test(decide(Page.RUNNING,Target.OVERVIEW,null,false)==Action.BACK);
        test(decide(Page.RUNNING,Target.RECIPE,null,false)==Action.RESCAN);
        for(Target t:Target.values())for(Send pending:new Send[]{null,Send.BUY,Send.CLAIM,Send.START}){
            test(decide(Page.UNKNOWN,t,pending,false)==Action.WAIT);
            test(decide(Page.MODE_CONFIRM,t,pending,false)==Action.WAIT);
            test(decide(Page.MODE_CONFIRM,t,pending,true)==Action.STOP);
            test(decide(Page.UNKNOWN,t,pending,true)==Action.STOP);
            boolean payment=pending==Send.BUY || t==Target.BUY || t==Target.SHEET || t==Target.QUOTE || t==Target.CLOSE_SHEET;
            test(decide(Page.NOTICE,t,pending,false)==(payment?Action.WAIT:Action.DISMISS_NOTICE));
            if(payment)test(decide(Page.NOTICE,t,pending,true)==Action.STOP);
            test(decide(Page.MODE,t,pending,false)==Action.RESCAN);
            test(decide(Page.LOBBY,t,pending,false)==Action.RESCAN);
        }
        test(!new Scene(Page.STATION,2).same(new Scene(Page.STATION,3)));
        test(new Scene(Page.REWARD).same(new Scene(Page.REWARD)));
        test(decide(Page.STATION,Target.OVERVIEW,null,false)==Action.BACK);
        for(Target target:new Target[]{Target.IDLE,Target.PROGRESS}){
            test(decide(Page.OVERVIEW,target,null,false)==(target==Target.PROGRESS?Action.WAIT:Action.RESCAN));
            test(decide(Page.STATION,target,null,false)==Action.BACK);
        }
        test(decide(Page.SHEET,Target.OVERVIEW,null,false)==Action.CLOSE_SHEET);
        test(decide(Page.REWARD,Target.OVERVIEW,null,false)==Action.DISMISS_REWARD);
        test(decide(Page.OVERVIEW,Target.CLAIM,Send.CLAIM,false)==Action.WAIT);
        test(decide(Page.OVERVIEW,Target.CLAIM,Send.CLAIM,true)==Action.RESCAN);
        test(decide(Page.STATION,Target.BUY,Send.BUY,false)==Action.RESCAN);
        test(decide(Page.STATION,Target.QUOTE,null,false)==Action.RESCAN);
        test(decide(Page.SHEET,Target.BUY,Send.BUY,false)==Action.WAIT);
        test(decide(Page.SHEET,Target.BUY,Send.BUY,true)==Action.RESCAN);
        test(decide(Page.STATION,Target.START,Send.START,true)==Action.RESCAN);
        test(decide(Page.STATION,Target.START,Send.START,false)==Action.WAIT);
        test(decide(Page.RUNNING,Target.START,Send.START,false)==Action.WAIT);
        test(FlowRecovery.decide(new Scene(Page.STATION,1),Target.START,0,Send.START,false)==Action.RESCAN);
        test(decide(Page.OVERVIEW,Target.START,Send.START,false)==Action.RESCAN);
        for(Target target:new Target[]{Target.RECIPE,Target.STATION}){
            test(decide(Page.STATION,target,null,false)==Action.WAIT);
            test(decide(Page.STATION,target,null,true)==Action.STOP);
        }
        test(FlowRecovery.decide(new Scene(Page.STATION,1),Target.RECIPE,0,null,false)==Action.RESCAN);
        for(Send a:Send.values()){
            Guard g=new Guard();
            test(g.canClaim());
            test(!g.begin(a,true));
            test(g.begin(a,false));
            test(!g.canClaim());
            test(!g.begin(a,false));
            g.interrupted(a==Send.CLAIM?Target.CLAIM:a==Send.BUY?Target.BUY:Target.START);
            test(g.pending==null && g.skipCraft==(a!=Send.CLAIM));
            test(g.canClaim());
            test(g.retry() && !g.retry());
            test(g.begin(a,false)==(a==Send.CLAIM));
            if(a==Send.CLAIM)g.confirm(a);
            for(int i=0;i<6;i++)test(g.move());
            test(!g.move());
        }
        Guard g=new Guard();
        for(Send a:new Send[]{Send.CLAIM,Send.BUY,Send.START}){
            test(g.begin(a,false));
            g.confirm(a);
            if(a!=Send.START){test(g.begin(a,false));g.confirm(a);}
            else test(!g.begin(a,false));
        }
        Guard cancelled=new Guard();cancelled.interrupted(Target.QUOTE);
        test(cancelled.skipCraft);
        test(!cancelled.begin(Send.START,false) && !cancelled.begin(Send.BUY,false));
        for(int sdk=30;sdk<=37;sdk++){
            final List<List<String>> calls=new ArrayList<>();
            int result=HelperSetup.apply(sdk,0,~HelperSetup.READ_ONLY,argv->{
                calls.add(Arrays.asList(argv));
                if(argv[1].equals("deviceidle"))throw new IOException("not available");
                return true;
            },bit->bit!=HelperSetup.POWER);
            test(calls.size()==(sdk<31?2:sdk<33?3:4));
            test(result==(HelperSetup.supported(sdk)&~HelperSetup.POWER));
            for(List<String> c:calls){
                test(c.get(0).equals("/system/bin/cmd"));
                test(c.contains("local.delta.collector") || c.contains("+local.delta.collector"));
                test(!c.contains("settings") && !c.contains("sh"));
            }
        }
        test(HelperSetup.apply(35,0,0,argv->{throw new AssertionError();},bit->false)==0);
        test(HelperSetup.apply(35,-1,~HelperSetup.READ_ONLY,argv->{throw new AssertionError();},bit->false)==0);
        test(HelperSetup.apply(35,10,HelperSetup.POWER,argv->{throw new AssertionError();},bit->false)==0);
        test(HelperSetup.apply(35,10,HelperSetup.OVERLAY,argv->{test(Arrays.asList(argv).contains("10"));return true;},bit->true)==HelperSetup.OVERLAY);
        System.out.println("PASS "+n+" recovery, transaction and scoped setup checks");
    }
}
