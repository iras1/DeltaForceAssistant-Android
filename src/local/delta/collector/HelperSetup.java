package local.delta.collector;

import com.aliothmoon.maafw.remote.internal.AppOpsHelper;
import com.aliothmoon.maafw.remote.internal.PermissionGrantHelper;

/** The privileged interface accepts a bit mask for this application only. */
final class HelperSetup {
    static final int OVERLAY=PermissionGrantHelper.OVERLAY, POWER=PermissionGrantHelper.POWER,
            NOTIFICATIONS=PermissionGrantHelper.NOTIFICATIONS, ALARMS=PermissionGrantHelper.ALARMS;
    static final String ENABLED="autoSetupHelpers";
    static final int RUN=16, RUN_ANY=32, AUTO=64, POPUP=128;
    static final int BACKGROUND=RUN|RUN_ANY, VENDOR=AUTO|POPUP;
    static final int READ_ONLY=1<<16;
    private static final String SELF="local.delta.collector";
    static int supported(int sdk){
        return PermissionGrantHelper.supported(sdk);
    }
    interface Command extends PermissionGrantHelper.Command {}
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
    interface VendorOps extends AppOpsHelper.Service {}
    // A successful call alone does not prove a grant. Unknown modes need a fresh read.
    private static void settle()throws InterruptedException {
        // On HyperOS changing the popup policy may also refresh the auto-start policy.
        Thread.sleep(350);
    }
    static int background(int user,boolean xiaomi,int mask,Read read,Command write,VendorOps ops){
        if(user<0)return 0;
        String id=Integer.toString(user);
        int result=0;
        // Let Security Center finish the popup change before checking auto-start.
        for(int bit:new int[]{RUN,RUN_ANY,POPUP,AUTO}){
            if(Thread.currentThread().isInterrupted())break;
            if((mask&bit)==0 || ((bit&VENDOR)!=0 && !xiaomi))continue;
            String op=bit==RUN?"RUN_IN_BACKGROUND":bit==RUN_ANY?"RUN_ANY_IN_BACKGROUND":bit==AUTO?"10008":"10021";
            boolean vendor=(bit&VENDOR)!=0,apply=(mask&READ_ONLY)==0;
            int current=-1;
            if(vendor && ops!=null)try{current=AppOpsHelper.ensureAllowed(ops,Integer.parseInt(op),apply,HelperSetup::settle);}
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
                if(Thread.currentThread().isInterrupted())break;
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
    static int apply(int sdk,int user,int requested,Command command,PermissionGrantHelper.Verify verify){
        if((requested&READ_ONLY)!=0)return 0;
        return PermissionGrantHelper.grant(SELF,sdk,user,requested,command,verify);
    }

    static boolean verify(android.content.Context context,int user,int bit,Read read)throws Exception {
        if(bit==NOTIFICATIONS)return context.getPackageManager().checkPermission(
                PermissionGrantHelper.POST_NOTIFICATIONS,SELF)==android.content.pm.PackageManager.PERMISSION_GRANTED;
        if(bit==POWER)return context.getSystemService(android.os.PowerManager.class)
                .isIgnoringBatteryOptimizations(SELF);
        String op=PermissionGrantHelper.appOp(bit);
        return state(op,read.read("/system/bin/cmd","appops","get","--user",Integer.toString(user),SELF,op))==1;
    }
}
