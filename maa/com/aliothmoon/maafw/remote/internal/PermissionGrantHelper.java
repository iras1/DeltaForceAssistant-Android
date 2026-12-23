// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/remote/internal/PermissionGrantHelper.kt
// Self-only grants via the bounded Android cmd adapter. Preserve product SDK gates and verify results.
package com.aliothmoon.maafw.remote.internal;

/** Only the four optional capabilities already offered in the app's permission UI. */
public final class PermissionGrantHelper {
    private PermissionGrantHelper() {}
    public static final int OVERLAY=1, POWER=2, NOTIFICATIONS=4, ALARMS=8;
    public static final String POST_NOTIFICATIONS="android.permission.POST_NOTIFICATIONS";
    public interface Command { boolean run(String... argv) throws Exception; }
    public interface Verify { boolean granted(int capability) throws Exception; }

    public static int supported(int sdk) {
        return OVERLAY|POWER|(sdk>=33?NOTIFICATIONS:0)|(sdk>=31?ALARMS:0);
    }

    public static String appOp(int capability) {
        switch(capability) {
            case OVERLAY: return "SYSTEM_ALERT_WINDOW";
            case ALARMS: return "SCHEDULE_EXACT_ALARM";
            default: throw new IllegalArgumentException("not an app op");
        }
    }

    /** Called only after the service resolved its own package and verified its caller. */
    public static int grant(String self,int sdk,int user,int requested,Command command,Verify verify) {
        if(self==null || self.isEmpty() || user<0 || verify==null)return 0;
        int allowed=requested & supported(sdk), confirmed=0;
        String id=Integer.toString(user);
        for(int bit:new int[]{OVERLAY,POWER,NOTIFICATIONS,ALARMS}) {
            if((allowed&bit)==0)continue;
            if(Thread.currentThread().isInterrupted())break;
            // Device idle exemption is global, never change it for a secondary profile.
            if(bit==POWER && user!=0)continue;
            try {
                if(bit==POWER) {
                    command.run("/system/bin/cmd","deviceidle","whitelist","+"+self);
                } else if(bit==NOTIFICATIONS) {
                    command.run("/system/bin/cmd","package","grant","--user",id,self,POST_NOTIFICATIONS);
                } else {
                    command.run("/system/bin/cmd","appops","set","--user",id,self,appOp(bit),"allow");
                }
            } catch(InterruptedException stop) { Thread.currentThread().interrupt();break; }
            catch(Exception lostReply) { /* a reply is neither necessary nor sufficient */ }
            if(Thread.currentThread().isInterrupted())break;
            try {
                if(verify.granted(bit))confirmed|=bit;
            } catch(InterruptedException stop) { Thread.currentThread().interrupt();break; }
            catch(Exception unavailable) { /* the UI still checks each effective permission */ }
        }
        return confirmed;
    }
}
