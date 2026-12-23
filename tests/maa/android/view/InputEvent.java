package android.view;
public class InputEvent {
    public int display=-1;
    public static boolean missing;
    public void setDisplayId(int id){
        if(missing)throw new UnsupportedOperationException();
        display=id;
    }
}
