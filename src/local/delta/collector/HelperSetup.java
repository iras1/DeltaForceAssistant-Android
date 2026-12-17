package local.delta.collector;

/** The privileged interface accepts a bit mask for this application only. */
final class HelperSetup {
    static final int OVERLAY=1, POWER=2, NOTIFICATIONS=4, ALARMS=8;
    static final String ENABLED="autoSetupHelpers";
    static final String DONE="helpersAttemptedV1";
    private static final String SELF="local.delta.collector";
    static int supported(int sdk){
        return OVERLAY|POWER|(sdk>=33?NOTIFICATIONS:0)|(sdk>=31?ALARMS:0);
    }
    interface Command { boolean run(String... argv)throws Exception; }
    static int apply(int sdk,int user,int requested,Command command){
        if(user<0)return 0;
        int allowed=requested & supported(sdk),success=0;
        for(int bit:new int[]{OVERLAY,POWER,NOTIFICATIONS,ALARMS}){
            if((allowed&bit)==0)continue;
            try{
                String id=Integer.toString(user);
                boolean ok;
                if(bit==POWER){
                    // deviceidle's allowlist is device-wide. A secondary profile must use Settings.
                    ok=user==0 && command.run("/system/bin/cmd","deviceidle","whitelist","+"+SELF);
                }else if(bit==NOTIFICATIONS){
                    ok=command.run("/system/bin/cmd","package","grant","--user",id,SELF,"android.permission.POST_NOTIFICATIONS");
                }else{
                    String op=bit==OVERLAY?"SYSTEM_ALERT_WINDOW":"SCHEDULE_EXACT_ALARM";
                    ok=command.run("/system/bin/cmd","appops","set","--user",id,SELF,op,"allow");
                }
                if(ok)success|=bit;
            }catch(InterruptedException stop){Thread.currentThread().interrupt();break;}
            catch(Exception unavailable){ /* Each permission is optional and independently verified. */ }
        }
        return success;
    }
}
