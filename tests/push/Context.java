package android.content;

// JVM substitute for the Android context constructor.
public class Context {
    public <T> T getSystemService(Class<T> type){throw new AssertionError();}
}
