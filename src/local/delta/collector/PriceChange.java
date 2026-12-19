package local.delta.collector;

import android.graphics.Bitmap;

/** A second confirmation inside a single pending refill. Never used to initiate a purchase. */
final class PriceChange {
    static final class Offer {
        final int x,y;
        Offer(int x,int y){this.x=x;this.y=y;}
    }

    private long until;
    private long lastFrame,lastTap,firstSeen,previousCapture;
    private Offer candidate;
    private boolean sent;

    PriceChange(long frame,long submitted,long timeout){
        lastFrame=frame;lastTap=submitted;until=submitted+timeout;
    }
    // Keep one deadline for the whole transaction. The server may present the same
    // warning again. Reacquire it on fresh frames instead of tapping a stored position.
    boolean ready(Offer offer,long frame,long captured,long now){
        if(frame<=lastFrame)return false;
        lastFrame=frame;
        if(offer==null || captured<=lastTap || now<captured || now-captured>3000 || now>=until){
            candidate=null;
            return false;
        }
        if(captured<=previousCapture)return false;
        boolean gap=captured-previousCapture>3000;
        previousCapture=captured;
        if(candidate==null || gap || Math.abs(offer.x-candidate.x)>3 || Math.abs(offer.y-candidate.y)>3){
            candidate=offer;firstSeen=captured;
            return false;
        }
        if(captured-firstSeen<400 || sent && captured-lastTap<1600)return false;
        // Longer initial loading must not extend the repeat window for a stuck warning.
        if(!sent)until=Math.min(until,now+30_000);
        sent=true;lastTap=now;candidate=null;
        return true;
    }
    boolean confirmedBefore(){return sent;}

    static Offer read(Bitmap image,ImageSearch.Hit close,HudFrame.Reader reader)throws Exception{
        if(close==ImageSearch.Hit.AMBIGUOUS || image.getHeight()!=720 || image.getWidth()<1280)return null;
        int width=image.getWidth(),mid=(width+1)/2;
        if(close.found() && (Math.abs(close.y-85)>38 || close.x-mid<330 || close.x>width-15))return null;
        int[] box=HudGeometry.quote(image);
        if(box==null)box=softButton(image,mid);
        if(box==null)return null;
        int x=box[0],y=box[1];
        if(Math.abs(x-mid)>48 || (close.found() && Math.abs(y-close.y-499)>44))return null;
        if(!redLine(image,x,y) || !greenLabel(image,x,y))return null;

        // On a blurred close glyph, fall back to the centered bar and require both texts.
        int left=close.found()?width-close.x+12:mid-564;
        int top=close.found()?close.y-31:y-530;
        String title=reader.read("change.title",left,top,248,51,0);
        if(!title.contains("价格变动"))return null;
        String warning=reader.read("change.warning",x-206,y-96,412,39,0);
        boolean prompt=warning.contains("确认") && warning.contains("购买");
        boolean price=warning.contains("价格") && warning.contains("变动");
        if(!prompt && !price)return null;
        if((!close.found() || !title.contains("价格变动提醒")) && !(prompt && price))return null;
        return new Offer(x,y);
    }

    // A low-resolution preview can soften the corners below the ordinary sheet threshold.
    // Keep this separate from HudGeometry.quote: never relax the first order's checks.
    private static int[] softButton(Bitmap b,int mid){
        int w=400,top=577,h=65;
        int[] pixels=new int[w*h];
        b.getPixels(pixels,0,w,mid-w/2,top,w,h);
        int[] hit=null;
        for(int j=0;j<h;j++){
            int left=w,right=-1,n=0;
            for(int i=0;i<w;i++){
                int c=pixels[j*w+i],g=c>>8&255;
                if(g>=68 && g-(c>>16&255)>=24 && g-(c&255)>=8){
                    left=Math.min(left,i);right=i;n++;
                }
            }
            int length=right-left+1;
            if(length<244 || length>277 || n*10<length*9)continue;
            int x=mid-w/2+(left+right+1)/2,y=top+j-24;
            if(hit!=null && (Math.abs(hit[0]-x)>3 || Math.abs(hit[1]-y)>3))return null;
            if(Math.abs(x-mid)>48 || !edge(b,x-134,y) || !edge(b,x+134,y))continue;
            hit=new int[]{x,y};
        }
        return hit;
    }
    private static boolean edge(Bitmap image,int x,int y){
        int rows=0;
        for(int j=y-16;j<=y+13;j+=2){
            int base=Math.max(image.getPixel(x-7,j)>>8&255,image.getPixel(x+7,j)>>8&255);
            for(int dx=-4;dx<=4;dx++){
                if((image.getPixel(x+dx,j)>>8&255)>base+14){rows++;break;}
            }
        }
        return rows>=8;
    }
    private static boolean redLine(Bitmap b,int x,int y){
        int width=412,height=39;
        int[] pixels=new int[width*height];
        b.getPixels(pixels,0,width,x-width/2,y-96,width,height);
        int[] parts=new int[3];
        for(int i=0;i<pixels.length;i++){
            int c=pixels[i],r=c>>16&255;
            if(r>=60 && r-(c>>8&255)>=20 && r-(c&255)>=14)parts[i%width*3/width]++;
        }
        return parts[0]>=45 && parts[1]>=45 && parts[2]>=45;
    }

    // The first list already checked the budget. Only verify that the button is lit.
    private static boolean greenLabel(Bitmap image,int x,int y){
        int w=224,h=32;
        int[] p=new int[w*h];
        image.getPixels(p,0,w,x-w/2,y-h/2,w,h);
        int l=w,r=-1,t=h,b=-1,n=0;
        for(int i=0;i<p.length;i++){
            int c=p[i],g=c>>8&255;
            if(g<90 || g-(c>>16&255)<32 || g-(c&255)<12)continue;
            n++;
            l=Math.min(l,i%w);r=Math.max(r,i%w);t=Math.min(t,i/w);b=Math.max(b,i/w);
        }
        return n>=16 && r-l>=5 && b-t>=8 && t>0 && b<h-1 && Math.abs((l+r)/2-w/2)<=30;
    }
}
