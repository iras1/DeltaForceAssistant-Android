package local.delta.collector;

import android.graphics.Bitmap;

/** Locate a small UI glyph anywhere inside a search area. Green-channel normalized correlation
 * tolerates dimming. Only candidates with the template's local contrast get a full comparison. */
final class ImageSearch {
    static final class Hit {
        static final Hit NONE=new Hit(-1,-1,0), AMBIGUOUS=new Hit(-2,-2,0);
        final int x,y,score;
        Hit(int x,int y,int quality){this.x=x;this.y=y;score=quality;}
        boolean found(){return x>=0;}
        boolean near(Hit other){return found() && other!=null && other.found() && Math.abs(x-other.x)<=6 && Math.abs(y-other.y)<=6;}
        Hit merge(Hit other){
            if(this==NONE)return other;
            if(other==NONE)return this;
            if(!found() || !other.found() || !near(other))return AMBIGUOUS;
            return other.score>score?other:this;
        }
    }
    private static final int STRIPE=64;
    // Reject pathological textures instead of spending a full frame time on each possible match.
    private static final int MAX_COMPARISONS=12_000_000;
    private final int w,h;
    private final int[] values;
    private final int[] bright=new int[10],dark=new int[10];
    private int pairs;
    private final long sum,variance;
    private final double minimum;
    private int[] pixels=new int[0];
    private static int green(int argb){return (argb>>>8)&255;}

    ImageSearch(Bitmap template,double minimum){
        this.minimum=minimum;
        w=template.getWidth();h=template.getHeight();
        values=new int[w*h];
        template.getPixels(values,0,w,0,0,w,h);
        long total=0,squares=0;
        for(int i=0;i<values.length;i++){
            int g=green(values[i]);
            values[i]=g;total+=g;squares+=g*g;
        }
        sum=total;variance=values.length*squares-total*total;
        // Draw anchors from both halves, never depend on one particular bright pixel.
        for(int col:new int[]{0,4,2,1,3})for(int row=0;row<2;row++){
            int a=row*h/2*w+col*w/5,b=a;
            for(int y=row*h/2;y<(row+1)*h/2;y++)for(int x=col*w/5;x<(col+1)*w/5;x++){
                int i=y*w+x;
                if(values[i]>values[a])a=i;
                if(values[i]<values[b])b=i;
            }
            if(values[a]-values[b]>=55){bright[pairs]=a;dark[pairs++]=b;}
        }
    }

    Hit find(Bitmap frame,int minimumCenterX){
        return find(frame,minimumCenterX,minimum);
    }
    Hit find(Bitmap frame,int minimumCenterX,double minimum){
        if(frame==null || frame.isRecycled() || variance<=0 || pairs<4)return Hit.NONE;
        int from=Math.max(0,minimumCenterX-w/2),width=frame.getWidth()-from,height=frame.getHeight();
        if(width<w || height<h)return Hit.NONE;
        int length=width*(STRIPE+h-1);
        if(pixels.length<length)pixels=new int[length];
        int[] hi=new int[pairs],lo=new int[pairs];
        for(int i=0;i<pairs;i++){
            hi[i]=bright[i]/w*width+bright[i]%w;
            lo[i]=dark[i]/w*width+dark[i]%w;
        }
        Hit first=Hit.NONE,best=Hit.NONE;
        int budget=MAX_COMPARISONS/values.length;
        for(int top=0;top<=height-h;top+=STRIPE){
            int rows=Math.min(STRIPE,height-h-top+1);
            frame.getPixels(pixels,0,width,from,top,width,rows+h-1);
            for(int y=0;y<rows;y++)for(int x=0;x<=width-w;x++){
                int at=y*width+x;
                if(green(pixels[at+hi[0]])-green(pixels[at+lo[0]])<18
                        && green(pixels[at+hi[1]])-green(pixels[at+lo[1]])<18)continue;
                int missed=0;
                for(int k=0;k<pairs;k++)
                    if(green(pixels[at+hi[k]])-green(pixels[at+lo[k]])<18 && ++missed>pairs/3)break;
                // Busy game scenes often pass the contrast test. Reject them on a small grid
                // before spending the full comparison budget on an unrelated texture.
                if(missed>pairs/3 || !coarseMatch(at,width))continue;
                if(--budget<0)return Hit.AMBIGUOUS;
                double score=correlation(at,width);
                if(score<minimum)continue;
                Hit match=new Hit(from+x+w/2,top+y+h/2,(int)Math.round(1000*score));
                if(first==Hit.NONE)first=match;
                if(!first.near(match))return Hit.AMBIGUOUS;
                if(match.score>best.score)best=match;
            }
        }
        return best;
    }
    private boolean coarseMatch(int start,int stride){
        long a=0,b=0,aa=0,bb=0,ab=0,n=0;
        int dx=Math.max(1,w/10),dy=Math.max(1,h/8);
        for(int y=dy/2;y<h;y+=dy)for(int x=dx/2;x<w;x+=dx){
            int v=green(pixels[start+y*stride+x]),t=values[y*w+x];
            a+=v;b+=t;aa+=v*v;bb+=t*t;ab+=v*t;n++;
        }
        return n*ab-a*b>.4*Math.sqrt((double)(n*aa-a*a)*(n*bb-b*b));
    }
    private double correlation(int start,int stride){
        long total=0,squares=0,dot=0;
        int n=values.length;
        for(int y=0,i=0;y<h;y++){
            int pos=start+y*stride;
            for(int x=0;x<w;x++){
                int v=green(pixels[pos+x]);total+=v;squares+=v*v;dot+=v*values[i++];
            }
        }
        long v=n*squares-total*total;
        if(v<16L*16*n*n)return 0;
        return (n*dot-sum*total)/Math.sqrt((double)v*variance);
    }
}
