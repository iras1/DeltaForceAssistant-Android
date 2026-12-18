package local.delta.collector;

import android.graphics.Bitmap;
import java.util.Arrays;

/** Measurements apply to one frame only. Insets translate individual controls, never scale a frame. */
final class HudGeometry {
    static final int MAX=224, MISSING=-1;
    private static int[] pixels(Bitmap b,int x,int y,int w,int h){
        int[] p=new int[w*h];
        b.getPixels(p,0,w,x,y,w,h);
        return p;
    }
    private static int g(int c){return (c>>>8)&255;}

    private static boolean standard(Bitmap b){
        return b!=null && !b.isRecycled() && b.getWidth()>=1280 && b.getHeight()==720;
    }
    private static int unique(int[] scores){
        int peak=0;
        for(int i=1;i<scores.length;i++)if(scores[i]>scores[peak])peak=i;
        if(scores[peak]<=0)return MISSING;
        for(int i=0;i<scores.length;i++)
            if(Math.abs(i-peak)>6 && scores[i]*10>=scores[peak]*9)return MISSING;
        return peak;
    }

    // Recognize the two equal-width header rails and their gap in both rows.
    static int cards(Bitmap frame){return cards(frame,new int[1]);}
    static int cards(Bitmap frame,int[] vertical){
        if(!standard(frame))return MISSING;
        final int width=890;
        int result=-1;
        int[] strip=pixels(frame,0,100,width,324);
        int[] hits=new int[MAX+1],sum=new int[width+1];
        for(int dy=-24;dy<=24;dy++){
            int hit=rails(strip,width,dy,hits,sum);
            if(hit<0)continue;
            if(result>=0 && (Math.abs(result-hit)>4 || Math.abs(vertical[0]-dy)>3))return MISSING;
            if(result<0 || Math.abs(dy)<Math.abs(vertical[0])){vertical[0]=dy;result=hit;}
        }
        return result;
    }
    private static int rails(int[] p,int width,int dy,int[] hits,int[] sum){
        int best=-1,high=0;
        Arrays.fill(hits,0);
        for(int y:new int[]{126,396}){
            int base=(y-102+dy)*width;

            for(int x=0;x<width;x++){
                int rise=Math.max(g(p[base+x+2*width]),g(p[base+x+3*width]))-g(p[base+x]);
                sum[x+1]=sum[x]+(rise>=46?1:0);
            }
            for(int i=0;i<=MAX;i++){
                int a=146+i,b=a+258;
                int one=sum[a+248]-sum[a],two=sum[b+248]-sum[b];
                int gap=sum[b]-sum[a+248],before=sum[a]-sum[a-8];
                if(one>=228 && two>=228 && gap<=3 && before<=4)
                    hits[i]+=one+two-4*(gap+before);
            }
        }
        for(int i=0;i<hits.length;i++)if(hits[i]>high){high=hits[i];best=i;}
        if(high<860)return MISSING;
        for(int i=0;i<hits.length;i++)if(Math.abs(i-best)>4 && hits[i]>=high-10)return MISSING;
        return best;
    }

    // Edge contrast along both diagonals of the upper-left return arrow.
    static int back(Bitmap frame){
        if(!standard(frame))return MISSING;
        final int w=MAX+52;
        int[] p=pixels(frame,0,16,w,34);
        int[] scores=new int[MAX+1];
        for(int dx=0;dx<=MAX;dx++){
            int sum=0,passed=0;
            for(int row=21;row<=43;row++){
                int x=16+Math.round(Math.abs(row-32.5f)*1.72f)+dx;
                int i=(row-16)*w+x;
                int inside=g(p[i+2])+g(p[i+3]),outside=g(p[i-2])+g(p[i-3]);
                int delta=inside-outside;
                if(delta>118)passed++;
                sum+=delta+g(p[i+1])-g(p[i-1]);
            }
            if(passed>=19)scores[dx]=sum;
        }
        return unique(scores);
    }

    // The production button is independently anchored to the right edge.
    // Require a left and right border with a horizontal rule between them.
    static int action(Bitmap frame){return action(frame,new int[1]);}
    static int action(Bitmap frame,int[] vertical){
        if(!standard(frame))return MISSING;
        final int from=734,w=542;
        int[] p=pixels(frame,from+frame.getWidth()-1280,605,w,115);
        int[] shifts=new int[MAX+1];
        int[] scores=new int[MAX+1];
        for(int dx=0;dx<=MAX;dx++){
            int x=966-from-dx;
            for(int dy=-24;dy<=24;dy++){
                int top=(28+dy)*w+x;
                int edges=0;
                for(int k=6;k<294;k+=12)
                    if(g(p[top+k])-g(p[top+k-2*w])>=16)edges++;
                if(edges<19)continue;
                int l=0,r=0;
                for(int y=14;y<=52;y+=2){
                    int i=(y+24+dy)*w+x;
                    l+=2*g(p[i])-g(p[i-2])-g(p[i+2]);
                    i+=297;
                    r+=2*g(p[i])-g(p[i-2])-g(p[i+2]);
                }
                if(l<650 || r<650){
                    if(Math.max(l,r)<650)continue;
                    int weak=x+(l<650?0:297);
                    if(!dimSide(p,w,weak,38+dy,39))continue;
                }
                if(scores[dx]>0 && Math.abs(shifts[dx]-dy)>6)return MISSING;
                if(l+r>scores[dx]){scores[dx]=l+r;shifts[dx]=dy;}
            }
        }
        int edge=unique(scores);
        if(edge>=0)vertical[0]=shifts[edge];
        return edge;
    }

    // First entry into Warfare: a wide green rectangle below the modal illustration.
    // Check all four edges relative to the same close glyph used to locate the title.
    static boolean modeOutline(Bitmap image,int cx,int cy){
        if(!standard(image) || cx<153 || cy<32 || cx+153>=image.getWidth() || cy+32>=720)return false;
        int w=307;
        int[] p=pixels(image,cx-153,cy-32,w,65);
        int horizontal=0,vertical=0;
        for(int x=12;x<w-12;x+=4){
            boolean upper=false,lower=false;
            for(int k=1;k<=7;k++){
                upper|=modeGreen(p[k*w+x]);
                lower|=modeGreen(p[(64-k)*w+x]);
            }
            if(upper && lower)horizontal++;
        }
        for(int y=10;y<=54;y+=2){
            boolean left=false,right=false;
            for(int k=1;k<=7;k++){
                left|=modeGreen(p[y*w+k]);
                right|=modeGreen(p[y*w+w-1-k]);
            }
            if(left && right)vertical++;
        }
        if(horizontal<48)return false;
        if(vertical>=16)return true;
        int l=0,r=0;
        for(int y=10;y<=54;y+=2){
            boolean a=false,b=false;
            for(int k=1;k<=7;k++){
                a|=modeGreen(p[y*w+k]);b|=modeGreen(p[y*w+w-1-k]);
            }
            if(a)l++;
            if(b)r++;
        }
        return l>=16 && r<16 && dimSide(p,w,w-5,10,45)
            || r>=16 && l<16 && dimSide(p,w,4,10,45);
    }
    private static boolean modeGreen(int p){
        int v=g(p);
        return v>88 && v-(p>>>16&255)>29 && v-(p&255)>7;
    }

    // Require a continuous, green-tinted ridge above both adjacent backgrounds.
    // Never use this as the sole evidence for a button.
    private static boolean dimSide(int[] p,int w,int x,int top,int height){
        if(x<4 || x+4>=w)return false;
        int required=Math.max(8,(height+1)/2);
        for(int dx=-2;dx<=2;dx++){
            int run=0;
            for(int y=top;y<top+height;y++){
                int i=y*w+x,c=p[i+dx],v=g(c);
                if(v-Math.max(g(p[i-4]),g(p[i+4]))>=12
                        && v-(c>>>16&255)>=18 && v-(c&255)>=5){
                    if(++run>=required)return true;
                }else run=0;
            }
        }
        return false;
    }

    // The quote button has a green 269 px bottom rule and two upright edges.
    // Require a single box. The same box drives both price OCR and confirmation.
    static int[] quote(Bitmap image){
        if(!standard(image))return null;
        int mid=(image.getWidth()+1)/2,w=500;
        int[] p=pixels(image,mid-250,516,w,132);
        int[] hit=null;
        int baseX=-1,baseY=-1;
        for(int y=61;y<=125;y++){
            int start=-1;
            for(int x=0;x<=w;x++){
                if(x<w && green(p[y*w+x])){
                    if(start<0)start=x;
                    continue;
                }
                if(start<0)continue;
                int length=x-start,left=start;
                start=-1;
                if(left<2 || x>w-2 || length<260 || length>276)continue;
                int cx=mid-250+left+length/2,cy=516+y-24;
                if(baseX>=0 && (Math.abs(baseX-cx)>3 || Math.abs(baseY-cy)>3))return null;
                if(baseX<0){baseX=cx;baseY=cy;}
                int edges=0,aRows=0,bRows=0;
                // Some skins only draw short corners near the lower edge.
                for(int row=y-19;row<y-2;row++){
                    boolean a=false,b=false;
                    for(int k=-2;k<=2;k++){
                        int i=row*w+k;
                        a|=green(p[i+left]);b|=green(p[i+x-1]);
                    }
                    if(a && b)edges++;
                    if(a)aRows++;
                    if(b)bRows++;
                }
                if(edges<8 && !(aRows>=8 && bRows<8 && dimSide(p,w,x-1,y-19,17)
                        || bRows>=8 && aRows<8 && dimSide(p,w,left,y-19,17)))continue;
                if(hit!=null && (Math.abs(hit[0]-cx)>3 || Math.abs(hit[1]-cy)>3))return null;
                hit=new int[]{cx,cy};
            }
        }
        return hit;
    }
    private static boolean green(int p){
        int v=g(p);
        return v>83 && v-(p>>>16&255)>39 && v-(p&255)>15;
    }

    // Project only the bottom text band. Reject large solid regions, isolated ticks
    // and words wider than this slot. OCR must still verify the whole three-character label.
    static int[] lobbyLabels(Bitmap frame){
        if(!standard(frame))return new int[0];
        final int from=421,w=434,h=25;
        int[] p=pixels(frame,from,654,w,h),out=new int[5],sum=new int[w+1];
        for(int x=0;x<w;x++){
            int n=0;
            for(int y=0;y<h;y++){
                int v=p[y*w+x],r=v>>>16&255,b=v&255,green=g(v);
                int lo=Math.min(r,Math.min(green,b)),hi=Math.max(r,Math.max(green,b));
                if(lo>=175 && hi-lo<=53)n++;
            }
            sum[x+1]=sum[x]+(n>=2 && n<h-1?1:0);
        }
        int[] scores=new int[w];
        for(int x=41;x<w-42;x++){
            int a=sum[x-11]-sum[x-30],b=sum[x+10]-sum[x-9],c=sum[x+31]-sum[x+12];
            int m=Math.min(a,Math.min(b,c));
            int nearby=sum[x-31]-sum[x-41]+sum[x+42]-sum[x+32];
            if(m>=8 && nearby<=6)scores[x]=a+b+c+m-nearby*3;
        }
        int n=0;
        while(n<out.length){
            int best=0;
            for(int x=1;x<w;x++)if(scores[x]>scores[best])best=x;
            if(scores[best]==0)break;
            out[n++]=from+best;
            Arrays.fill(scores,Math.max(0,best-69),Math.min(w,best+70),0);
        }
        return Arrays.copyOf(out,n);
    }
}
