package local.delta.collector;
import android.graphics.Bitmap;
interface IPicker {
    String signature();
    boolean open(int displayId);
    int[] locate(in Bitmap primary);
}
