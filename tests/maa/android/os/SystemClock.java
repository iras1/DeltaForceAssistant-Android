package android.os;
public final class SystemClock {
    private static long clock=100;
    public static long elapsedRealtime(){return System.nanoTime()/1000000L;}
    public static long uptimeMillis(){return clock;}
    public static void sleep(long ms){clock+=ms;}
}
