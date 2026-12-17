package local.delta.collector;
import android.graphics.Bitmap;
final class HudGeometry {
    static final int MAX=224;
    static int action(Bitmap b,int[] vertical){return action(b);}
    static int cards(Bitmap b,int[] vertical){return cards(b);}
    static boolean modeOutline(Bitmap b,int x,int y){return b.page.equals("CONFIRM") || b.page.equals("OTHER_MODE");}
    static int[] quote(Bitmap b){return new int[]{640,585};}
    static int cards(Bitmap b){return b.page.equals("HOME")||b.page.equals("PROGRESS")?Bitmap.off:-1;}
    static int back(Bitmap b){return Main.active.scenario.equals("noArrow")&&b.page.equals("LIST")?-1:Bitmap.off;}
    static int action(Bitmap b){return Main.active.scenario.equals("noBorder")||b.page.equals("LIST")?-1:Bitmap.off;}
    static int[] lobbyLabels(Bitmap b){return b.page.equals("LOBBY")?new int[]{575+Bitmap.off}:new int[0];}
}
