package android.content;
public class Context {
    public android.hardware.input.InputManager manager;
    public android.os.PowerManager power;
    public boolean denyStart;
    public int starts;
    public ComponentName startForegroundService(Intent intent){
        if(denyStart)throw new IllegalStateException("start rejected");
        starts++;
        return new ComponentName();
    }
    public <T> T getSystemService(Class<T> type){
        if(type==android.os.PowerManager.class)return type.cast(power);
        if(type==android.hardware.input.InputManager.class)return type.cast(manager);
        throw new AssertionError("Unexpected service");
    }
}
