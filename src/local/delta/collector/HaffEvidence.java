package local.delta.collector;

/** Read-only station header, in the same 720-high canvas as HudFrame. */
final class HaffEvidence {
    // 720-high displays may be up to 1920 wide, with the currency strip inset.
    static final int W=768,H=80;
    // 4x4 luminance means across a 24px silver icon. Match local contrast,
    // not absolute brightness. The gold icon is optional for suffixed values.
    private static final int[] SILVER={
        44,54,100,81,46,40,58,177,198,152,101,54,
        100,194,166,137,96,70,79,146,113,113,114,81,
        51,88,91,95,118,72,45,52,69,85,73,44};
    private static final java.util.regex.Pattern AMOUNT=java.util.regex.Pattern.compile(
            "(?:0|[1-9][0-9]{0,2}(?:,[0-9]{3})*)[KMB]");
    private static final java.util.regex.Pattern SMALL=java.util.regex.Pattern.compile("0|[1-9][0-9]{0,2}");
    static boolean valid(String s){
        return s!=null && (AMOUNT.matcher(s).matches() || SMALL.matcher(s).matches());
    }
    static String firstAmount(String line){
        if(line==null)return null;
        // Start at the first currency. Never skip a malformed first value to try the next one.
        java.util.regex.Matcher m=AMOUNT.matcher(line);
        return m.lookingAt()?m.group():null;
    }

    private long id=-1,time;
    private String last;
    boolean confirm(long frame,long captured,long now,String text){
        if(frame<=id || captured<=time || captured>now || now-captured>3000 || !valid(text)){
            last=null;
            return false;
        }
        boolean ok=text.equals(last) && captured-time<=3000;
        last=text;time=captured;id=frame;
        return ok;
    }
    interface Reader {String read(int x,int y,int w,int h)throws Exception;}

    void reset(){last=null;}
    private final int[] sums=new int[(W+1)*(H+1)];
    String detect(int[] pixels,Reader reader)throws Exception{
        for(int y=0;y<H;y++){
            int row=0;
            for(int x=0;x<W;x++){
                int p=pixels[y*W+x];
                row+=((p>>16&255)+2*(p>>8&255)+(p&255))/4;
                sums[(y+1)*(W+1)+x+1]=row+sums[y*(W+1)+x+1];
            }
        }
        // Probe the normal row first, then nearby rows if the header shifted.
        for(int offset=0;offset<=2*(H-14-32);offset++){
            int y=32+(offset%2==0?offset/2:-(offset+1)/2);
            if(y<14)continue;
            for(int x=12;x<=W-54;x++){
                if(match(sums,x,y)>.89)return readAt(pixels,reader,x,y);
            }
        }
        return null;
    }
    private String readAt(int[] pixels,Reader reader,int x,int y)throws Exception{
        int sx=x,cy=y;
        double best=0;
        for(int j=Math.max(14,y-3);j<=Math.min(H-14,y+3);j++){
            for(int i=Math.max(12,x-3);i<=Math.min(W-54,x+3);i++){
                double score=match(sums,i,j);
                if(score>best){best=score;sx=i;cy=j;}
            }
        }
        // Keep a small bare balance separate even if the following currency says 2K.
        // Otherwise read the line once and stop at its first K/M/B.
        int gap=smallBoundary(pixels,sx,cy);
        int width=gap>0?gap-23:Math.min(210,W-sx-12);
        String line=reader.read(sx+12,cy-12,width,24);
        String value=firstAmount(line);
        if(value!=null)return value;
        if(gap>0 && line!=null && SMALL.matcher(line).matches()
                && Math.abs(gap-(45+14*line.length()))<=5)return line;
        return null;
    }
    private static int smallBoundary(int[] pixels,int sx,int cy){
        // A bare 1–3 digit amount has an icon gap of about 59–87 px on this canvas.
        int first=-1,last=-1,count=0;
        for(int x=sx+42;x<Math.min(W,sx+106);x++){
            for(int y=cy-12;y<cy+12;y++){
                int p=pixels[y*W+x],r=p>>16&255,g=p>>8&255,b=p&255;
                if(r>80 && r-b>42 && g>b+15){
                    if(first<0)first=x;
                    last=x;count++;
                }
            }
        }
        int gap=(first+last+1)/2-sx;
        return count>=55 && last-first>=14 && last-first<=24 && gap>=54 && gap<=92?gap:-1;
    }
    private static double match(int[] sums,int x,int y){
        // The icon's bright 8x8 patch must exceed its 24x24 mean. Skip flat
        // backgrounds before computing all 36 cells of the correlation.
        int stride=W+1,outer=(y-12)*stride+x-12,inner=outer+4*stride+4;
        int area=sums[outer+24*stride+24]-sums[outer+24*stride]-sums[outer+24]+sums[outer];
        int patch=sums[inner+8*stride+8]-sums[inner+8*stride]-sums[inner+8]+sums[inner];
        if(9*patch<=area)return 0;
        double a=0,b=0,aa=0,bb=0,ab=0;
        for(int i=0;i<36;i++){
            int pos=(y-12+i/6*4)*(W+1)+x-12+i%6*4,end=pos+4*(W+1);
            int v=(sums[end+4]-sums[end]-sums[pos+4]+sums[pos])/16,t=SILVER[i];
            a+=v;b+=t;aa+=v*v;bb+=t*t;ab+=v*t;
        }
        double variance=aa-a*a/36;
        return variance<36*18*18?0:(ab-a*b/36)/Math.sqrt(variance*(bb-b*b/36));
    }
}
