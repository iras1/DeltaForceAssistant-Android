package android.os;
public final class Binder {
    public static boolean clear;
    public static long clearCallingIdentity(){
        if(clear)throw new AssertionError();
        clear=true;
        return 42L;
    }
    public static void restoreCallingIdentity(long token){
        if(!clear || token!=42L)throw new AssertionError();
        clear=false;
    }
}
