package local.delta.collector;

/** The privileged interface accepts a bit mask for this application only. */
final class HelperSetup {
    static final int OVERLAY=1, POWER=2, NOTIFICATIONS=4, ALARMS=8;
    static final String ENABLED="autoSetupHelpers";
    static final int RUN=16, RUN_ANY=32, AUTO=64, POPUP=128;
    static final int BACKGROUND=RUN|RUN_ANY, VENDOR=AUTO|POPUP;
    static final int READ_ONLY=1<<16;
    private static final String SELF="local.delta.collector";
    static int supported(int sdk){
        return OVERLAY|POWER|(sdk>=33?NOTIFICATIONS:0)|(sdk>=31?ALARMS:0);
    }
    interface Command { boolean run(String... argv)throws Exception; }
    interface Read { String read(String... argv)throws Exception; }

    // Only recognise results for the individual operation being checked. A timestamp
    // of an old rejection may follow the current mode and is not the current state.
    static int state(String op,String output){
        if(output==null)return -1;
        String key=op.matches("\\d+")?"MIUIOP("+op+")":op;
        int result=-1;
        for(String row:output.split("\\R")){
            String line=row.trim();
            if(line.isEmpty() || line.equals("No operations."))continue;
            if(result!=-1)return -1;
            String prefix=key+":";
            if(line.startsWith("Default mode:"))prefix="Default mode:";
            if(!line.startsWith(prefix))return -1;
            String mode=line.substring(prefix.length()).split(";",2)[0].trim();
            if("allow".equals(mode))result=1;
            else if("ignore".equals(mode) || "deny".equals(mode))result=0;
            else return -1;
        }
        return result;
    }
    interface VendorOps {
        int check(int code) throws Exception;
        void allow(int code) throws Exception;
    }
    // A successful call alone does not prove a grant. Unknown modes need a fresh read.
    private static void settle()throws InterruptedException {
        // On HyperOS changing the popup policy may also refresh the auto-start policy.
        Thread.sleep(350);
    }
    private static int vendorState(VendorOps ops,int code,boolean apply)throws InterruptedException {
        int mode=-1;
        try{mode=ops.check(code);}catch(Exception ignored){}
        if(apply && mode!=0){
            try{ops.allow(code);}catch(Exception ignored){}
            settle();
            try{mode=ops.check(code);}catch(Exception ignored){mode=-1;}
        }
        // AppOps MODE_ALLOWED, MODE_IGNORED, MODE_ERRORED.
        return mode==0?1:(mode==1 || mode==2)?0:-1;
    }
    static int background(int user,boolean xiaomi,int mask,Read read,Command write,VendorOps ops){
        if(user<0)return 0;
        String id=Integer.toString(user);
        int result=0;
        // Let Security Center finish the popup change before checking auto-start.
        for(int bit:new int[]{RUN,RUN_ANY,POPUP,AUTO}){
            if((mask&bit)==0 || ((bit&VENDOR)!=0 && !xiaomi))continue;
            String op=bit==RUN?"RUN_IN_BACKGROUND":bit==RUN_ANY?"RUN_ANY_IN_BACKGROUND":bit==AUTO?"10008":"10021";
            boolean vendor=(bit&VENDOR)!=0,apply=(mask&READ_ONLY)==0;
            int current=-1;
            if(vendor && ops!=null)try{current=vendorState(ops,Integer.parseInt(op),apply);}
            catch(InterruptedException stop){Thread.currentThread().interrupt();break;}
            if(current==1 || (current==0 && !apply)){
                result|=bit<<8;
                if(current==1)result|=bit;
                continue;
            }
            String[] get={"/system/bin/cmd","appops","get","--user",id,SELF,op};
            try{
                try{current=state(op,read.read(get));}
                catch(InterruptedException e){throw e;}
                catch(Exception unavailable){current=-1;}
                if(apply && (current==0 || (vendor && current<0))){
                    write.run("/system/bin/cmd","appops","set","--user",id,SELF,op,"allow");
                    if(vendor)settle();
                    current=state(op,read.read(get));
                }
                if(current>=0)result|=bit<<8;
                if(current==1)result|=bit;
            }catch(InterruptedException e){Thread.currentThread().interrupt();break;}
            catch(Exception ignored){ /* Unknown means manual confirmation. */ }
        }
        return result;
    }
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
