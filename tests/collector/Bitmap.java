package android.graphics;
public class Bitmap {
    public static int off,selected,dimRails;public static boolean two,dual,split,softBottom,softTop;
    public final String page;private boolean recycled;
    public enum Config{ARGB_8888}
    public Bitmap(String p){page=p;}
    public Bitmap copy(Config c,boolean mutable){if(recycled)throw new AssertionError();return new Bitmap(page);}
    public int getPixel(int x,int y){
        if(recycled)throw new AssertionError("recycled");
        if(page.equals("SHEET") && x>=525 && x<589 && y>=571 && y<592)return 0xff00ff00;
        x-=off;
        if(page.equals("READY") && x>=368 && x<392 && y>=195 && y<216)return 0xffffee00;
        if(!page.equals("HOME")){
            if(split && x>=325 && x<347 && y>=194 && y<209)return 0xffffffff;
            if(split && selected>0 && x>=720 && x<744 && y>=134 && y<155)return 0xffffffff;
            if(x>=121 && x<279 && (y>=194 && y<209 || two && y>=296 && y<311))return 0xffffffff;
            if(selected>0 && x>=523 && x<680 && y>=134 && y<155)return 0xffffffff;
            if(selected>0 && Math.abs(y-selected)<45 && (x==18 && (dimRails&1)!=0 || x==434 && (dimRails&2)!=0))return 0xff707070;
            if(selected>0 && border(x,y,selected) && (softTop && y==selected-45 || softBottom && y==selected+45))return 0xff808080;
            if(selected>0 && (border(x,y,selected) || dual && border(x,y,303)))return 0xffffffff;
        }
        return 0xff000000;
    }
    private boolean border(int x,int y,int center){
        return (x==18 || x==434) && Math.abs(y-center)<=45
                || (x>=18 && x<=434 && Math.abs(y-center)==45);
    }
    public void getPixels(int[] arr,int start,int stride,int x,int y,int w,int h){
        for(int r=0;r<h;r++)for(int j=0;j<w;j++)arr[start+r*stride+j]=getPixel(x+j,y+r);
    }
    public int getWidth(){return 1280;}public int getHeight(){return 720;}
    public static Bitmap createBitmap(Bitmap b,int x,int y,int w,int h){throw new AssertionError("scale base");}
    public static Bitmap createScaledBitmap(Bitmap b,int w,int h,boolean filter){throw new AssertionError("scale base");}
    public void recycle(){if(recycled)throw new AssertionError("double recycle");recycled=true;}
    public boolean isRecycled(){return recycled;}
}
