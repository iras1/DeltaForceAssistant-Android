package local.delta.collector;

import java.util.*;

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
        int[] identityAttempts={0};
        try{
            ScreenCompat.create(33,(flags,hz)->{identityAttempts[0]++;throw identity;});
            throw new AssertionError();
        }catch(SecurityException expected){check(expected==identity && identityAttempts[0]==1);}
        for (int sdk=30; sdk<=37; sdk++) {
            List<Integer> attempts=new ArrayList<>();
            ScreenCompat.Result<Integer> result=ScreenCompat.create(sdk,(flags,rate)->{
                attempts.add(flags);
                check(rate == ((flags & 0x4000)!=0));
                return flags;
            });
            int base=0x149;
            int expected=sdk<33?base:(sdk==33?0x3d49:0x1fd49);
            check(attempts.equals(Arrays.asList(expected)));
            check(result.display==expected);
            if(sdk<33)continue;
            attempts.clear();
            result=ScreenCompat.create(sdk,(flags,rate)->{
                attempts.add(flags);
                if((flags&1024)!=0)throw new SecurityException("ADD_TRUSTED_DISPLAY");
                check(!rate);
                return flags;
            });
            check(attempts.equals(Arrays.asList(expected,0x2149)));
            check(result.mode.equals(ScreenCompat.FALLBACK));
        }
        List<Integer> attempts=new ArrayList<>();
        ScreenCompat.create(35,(flags,rate)->{
            attempts.add(flags);
            if(rate)throw new IllegalArgumentException("refresh rate");
            return flags;
        });
        check(attempts.equals(Arrays.asList(0x1fd49,0x1fd49)));
        attempts.clear();
        try {
            ScreenCompat.create(33,(flags,rate)->{attempts.add(flags);throw new SecurityException();});
            throw new AssertionError();
        }catch(IllegalStateException failure){check(failure.getCause() instanceof SecurityException);}
        check(attempts.size()==2);
        attempts.clear();
        try {
            ScreenCompat.create(35,(flags,rate)->{attempts.add(flags);return null;});
            throw new AssertionError();
        }catch(IllegalStateException failure){check(attempts.size()==1);}
        check(ScreenCompat.STANDARD.equals(ScreenCompat.effectiveMode(ScreenCompat.STANDARD,0x1f80)));
        check(ScreenCompat.effectiveMode(ScreenCompat.STANDARD,0x180).startsWith(ScreenCompat.BASIC));
        System.out.println("Screen checks passed: "+count);
    }
}
