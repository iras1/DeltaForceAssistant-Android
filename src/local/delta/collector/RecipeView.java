package local.delta.collector;

import android.graphics.Bitmap;
import java.util.ArrayList;
import java.util.List;

/** Geometry of a single recipe list and its detail heading. All positions belong to this frame. */
final class RecipeView {
    static final class Box {
        final int left,top,right,bottom;
        Box(int l,int t,int r,int b){left=l;top=t;right=r;bottom=b;}
        int x(){return (left+right)/2;}
        int y(){return (top+bottom)/2;}
        int height(){return bottom-top;}
    }

    /** The task owns this temporary pixel buffer. Never reuse recognition results across frames. */
    static final class Scratch {
        private int[] data;
        int[] get(int size){
            if(data==null || data.length<size)data=new int[size];
            return data;
        }
    }
    private final Bitmap image;
    private final int inset,origin,width;
    private final HudFrame.Reader reader;
    private final float scale;
    private final List<Box> rows=new ArrayList<>();
    private final int[] pixels;
    private final int top,bottom;

    // The heading supplies a horizontal hint. Scan for actual baselines, never assume a row index.
    RecipeView(Bitmap image,int inset,HudFrame.Reader reader,Scratch scratch){
        this.image=image;this.inset=inset;this.reader=reader;
        scale=image.getHeight()/720f;
        top=px(120);bottom=px(695);
        origin=inset+px(6);
        width=px(442);
        if(inset<0 || origin+width>image.getWidth() || scale<.5f){
            pixels=null;
            return;
        }
        pixels=scratch.get(width*(bottom-top));
        image.getPixels(pixels,0,width,origin,top,width,bottom-top);
        int start=-1,last=-1,limit=px(689);
        for(int y=px(130);y<=limit;y++){
            int count=0;
            for(int x=px(105);x<px(415);x++)if(bright(at(x,y),117))count++;
            if(count>=px(3) && count<px(200)){
                if(start<0)start=y;
                last=y;
            }
            if(start>=0 && (y-last>=px(4) || y==limit)){
                if(last-start>=px(7) && last-start<=px(33) && last<limit-1){
                    Box ink=letters(start,last);
                    if(ink!=null)rows.add(ink);
                }
                start=-1;
            }
        }
    }
    private int px(int v){return Math.round(v*scale);}
    private int at(int x,int y){return pixels[(y-top)*width+x];}
    private static boolean bright(int p,int threshold){
        return (p&255)>threshold && (p>>>8&255)>threshold && (p>>>16&255)>threshold;
    }
    private Box letters(int first,int last){
        int l=-1,r=-1;
        for(int x=px(105);x<px(415);x++){
            int n=0;
            for(int y=first;y<=last;y++)if(bright(at(x,y),117))n++;
            if(n<Math.max(1,px(1)))continue;
            // Keep separated model suffixes. An apparent gap must not turn AB7 X into AB7.
            if(l<0)l=x;
            r=x;
        }
        if(l<0 || l>px(140) || r-l<px(10) || r>=px(414))return null;
        return new Box(origin+l,first,origin+r+1,last+1);
    }
    List<Box> rows(){return rows;}

    // A highlighted row has bright horizontal rules and both side rails. A small part of
    // a row may extend past the list viewport. A dim rule alone is never sufficient.
    private int rule(int center){
        int best=0;
        for(int y=Math.max(top,center-px(6));y<=Math.min(bottom-1,center+px(6));y++){
            int strong=0,weak=0;
            for(int x=px(25);x<px(414);x++){
                int p=at(x,y);
                if(bright(p,170))strong++;
                if(bright(p,92))weak++;
            }
            if(strong>=px(320))return 2;
            if(weak>=px(320))best=1;
        }
        return best;
    }
    private int rail(int center,int y){
        int score=0,gap=Math.max(1,px(3));
        for(int x=center-px(8);x<=center+px(8);x++){
            int c=at(x,y);
            if(bright(c,148))return 2;
            if(x>=gap && x+gap<width && bright(c,88)
                    && (c>>8&255)>=18+Math.max(at(x-gap,y)>>8&255,at(x+gap,y)>>8&255))score=1;
        }
        return score;
    }
    private boolean highlighted(Box line){
        int y=line.y(),a=y-px(45),b=y+px(45);
        int upper=rule(a),lower=rule(b);
        if(upper<2 && lower<2)return false;
        if(upper==0 && a>px(133) || lower==0 && b<px(687))return false;
        int paired=0,visible=0,left=0,right=0;
        for(int j=Math.max(px(132),a+px(5));j<Math.min(px(689),b-px(5));j+=2){
            visible++;
            int l=rail(px(12),j),r=rail(px(428),j);
            if(l==2 && r==2)paired++;
            if(l==2 && r>0)left++;
            if(r==2 && l>0)right++;
        }
        if(visible<px(18))return false;
        return paired*5>=visible*4 || upper==2 && lower==2 && Math.max(left,right)*5>=visible*4;
    }
    Box selected(){
        Box found=null;
        for(Box row:rows)if(highlighted(row)){
            if(found!=null)return null;
            found=row;
        }
        return found;
    }

    // Only end the title at the three horizontal strokes of the menu, never at whitespace alone.
    private boolean menu(int[] band,int w,int height,int x){
        int end=Math.min(w,x+px(22)),groups=0,strokes=0;
        boolean prev=false;
        for(int y=0;y<height;y++){
            int count=0;
            for(int i=x;i<end;i++)if(bright(band[y*w+i],128))count++;
            boolean line=count>=px(11);
            if(line){
                if(!prev)groups++;
                strokes++;
            }
            prev=line;
        }
        return groups==3 && strokes<=px(11);
    }
    // Locate the complete ink span including quantity, independent of the expected name length.
    // The colored rarity mark precedes this span and the menu glyph follows a clear gap.
    Box title(){
        if(pixels==null)return null;
        int x0=inset+px(486),y0=px(118),height=px(48);
        int w=Math.min(px(696),image.getWidth()-x0);
        if(w<px(70))return null;
        int[] band=new int[w*height];
        image.getPixels(band,0,w,x0,y0,w,height);
        int first=-1,last=-1,minY=height,maxY=-1;
        for(int x=0;x<w;x++){
            int count=0,y1=height,y2=-1;
            for(int y=0;y<height;y++)if(bright(band[y*w+x],128)){
                count++;y1=Math.min(y1,y);y2=y;
            }
            if(count<px(2))continue;
            if(first<0)first=x;
            else if(x-last>px(20) && menu(band,w,height,x))break;
            last=x;
            minY=Math.min(minY,y1);maxY=Math.max(maxY,y2);
        }
        if(first<0 || first>px(60) || last-first<px(14) || last>=w-px(3)
                || maxY-minY<px(9) || maxY-minY>px(34))return null;
        return new Box(x0+first,y0+minY,x0+last+1,y0+maxY+1);
    }
    private String read(String key,Box box,float side,float vertical)throws Exception{
        int xPad=Math.round(box.height()*side),yPad=Math.round(box.height()*vertical);
        int left=Math.max(0,box.left-xPad),right=Math.min(image.getWidth(),box.right+xPad);
        return reader.read(key,left,box.top-yPad,right-left,box.height()+2*yPad,inset).trim();
    }
    String row(Box b)throws Exception{return read("recipe.row",b,.53f,.35f);}
    String detail(Box b,boolean wider)throws Exception{
        return wider?read("station.detail",b,1.04f,.41f):read("station.detail",b,.23f,.30f);
    }
}
