package local.delta.collector;

/** Host test. No phone, network or framework stubs needed. */
public final class ScreenCompatChecks {
    private static int count;
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("screen check " + (count+1));
        count++;
    }
    public static void main(String[] args) {
        check(ScreenCompat.showRootHint(33));
        check(!ScreenCompat.showRootHint(32) && !ScreenCompat.showRootHint(34));
        SecurityException identity=new SecurityException("packageName must match the calling uid");
        check(ScreenCompat.packageMismatch(new IllegalStateException("fallback",identity)));
        check(!ScreenCompat.packageMismatch(new SecurityException("ADD_TRUSTED_DISPLAY")));
        check(!ScreenCompat.packageMismatch(new SecurityException()));
        // Allocation, denial and rollback run against VirtualDisplayManager in maa-runtime.
        for(int sdk=30;sdk<=37;sdk++)for(int tier:new int[]{0,1})
        for(int flags:new int[]{0,0x180,0x280,0x300,0x380,0x1f80})
        for(int group:new int[]{-1,0,1,2}) {
            String mode=ScreenCompat.mode(sdk,tier,flags,group);
            if(sdk<33)check(mode.equals(ScreenCompat.BASIC));
            else if(tier!=0)check(mode.equals(ScreenCompat.FALLBACK));
            else if(flags<0x380 || group<=0)check(mode.startsWith(ScreenCompat.BASIC));
            else check(mode.equals(ScreenCompat.STANDARD));
        }
        System.out.println("Screen checks passed: "+count);
    }
}
