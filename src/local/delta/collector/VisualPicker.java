package local.delta.collector;

import android.graphics.Bitmap;
import java.util.ArrayList;

/** Positions always refer to the received display image. */
final class VisualPicker {
    static final class Line {
        String label;
        final int x,y,w,h;
        Line(int x,int y,int w,int h){this.x=x;this.y=y;this.w=w;this.h=h;}
        String read(Bitmap f,LineReader reader)throws Exception{
            int left=Math.max(0,x-w/2-h/2),right=Math.min(f.getWidth(),x-w/2+w+h/2);
            return reader.read(f,left,y-h/2,right-left,h);
        }
    }

    // Local contrast works for either text polarity. Group edge tiles into lines,
    // bridging a small horizontal gap between adjacent characters.
    static ArrayList<Line> lines(Bitmap f){return regions(f,false);}
    private static ArrayList<Line> regions(Bitmap f,boolean icons){
        int w=f.getWidth(),h=f.getHeight(),side=Math.min(w,h);
        int step=Math.max(3,icons?Math.round(side/180f):side/200);
        int cols=w/step,rows=h/step;
        boolean[] edge=new boolean[cols*rows];
        int[] strip=new int[w*step],queue=new int[edge.length];
        for(int y=0;y<rows;y++){
            f.getPixels(strip,0,w,0,y*step,w,step);
            for(int x=0;x<cols;x++){
                int lo=255,hi=0;
                for(int v=0;v<step;v++)for(int u=0;u<step;u++){
                    int c=strip[v*w+x*step+u];
                    int a=(((c>>16)&255)+2*((c>>8)&255)+(c&255))/4;
                    lo=Math.min(lo,a);hi=Math.max(hi,a);
                }
                edge[y*cols+x]=hi-lo>=(icons?36:48);
            }
        }
        ArrayList<Line> out=new ArrayList<>();
        for(int i=0;i<edge.length;i++){
            if(!edge[i])continue;
            int n=1,l=cols,r=0,t=rows,b=0;
            queue[0]=i;edge[i]=false;
            for(int k=0;k<n;k++){
                int p=queue[k],x=p%cols,y=p/cols;
                l=Math.min(l,x);r=Math.max(r,x);t=Math.min(t,y);b=Math.max(b,y);
                for(int dy=-1;dy<=1;dy++)for(int dx=-2;dx<=2;dx++){
                    int q=p+dy*cols+dx;
                    if(q<0||q>=edge.length||x+dx<0||x+dx>=cols||!edge[q])continue;
                    edge[q]=false;queue[n++]=q;
                }
            }
            int a=r-l+1,z=b-t+1;
            if(icons){
                // Larger tiles and lower contrast join faint caption fragments to the icon.
                if(Math.min(a,z)>=9 && Math.max(a,z)<=Math.min(cols,rows)/3
                        && Math.max(a,z)<=2*Math.min(a,z) && n>=a*z*.16)
                    out.add(new Line(l*step+a*step/2,t*step+z*step/2,a*step,z*step));
                continue;
            }
            if(z<3||z>24||a<z*2.5||a>z*11||n<a*z*.24)continue;
            int left=Math.max(0,(l-1)*step),top=Math.max(0,(t-1)*step);
            int width=Math.min(w,(r+2)*step)-left,height=Math.min(h,(b+2)*step)-top;
            out.add(new Line(left+width/2,top+height/2,width,height));
        }
        return out;
    }

    // One menu, ordered top-to-bottom then left-to-right. Same-name entries
    // require a layout fingerprint since their text alone cannot identify a slot.
    static final class Match {
        private final ArrayList<Line> choices;
        private final int signature;
        Match(ArrayList<Line> choices,ArrayList<Integer> rows){
            this.choices=choices;
            ArrayList<String> labels=new ArrayList<>();
            for(Line line:choices)labels.add(line.label);
            int key=ChoiceGuard.hash(labels);
            if(key==0){
                key=31*labels.hashCode()+rows.hashCode();
                if(key==0)key=1;
            }
            signature=key;
        }
        int hash(){return signature;}
        int count(){return choices.size();}
        Line select(int expectedCount,int index){
            if(expectedCount!=count() || index<1 || index>count())return null;
            return choices.get(index-1);
        }
    }

    private static boolean aligned(Line a,Line b){
        int tolerance=Math.max(a.h,b.h);
        return Math.abs(a.x-b.x)<=tolerance || Math.abs((a.x-a.w/2)-(b.x-b.w/2))<=tolerance;
    }
    private static boolean neighbors(Line a,Line b){
        int dx=Math.abs(a.x-b.x),dy=Math.abs(a.y-b.y);
        int h=Math.max(a.h,b.h),width=Math.max(a.w,b.w);
        if(h>Math.min(a.h,b.h)*1.7 || width>Math.min(a.w,b.w)*2.2)return false;
        if(dy<=h*.75)return dx>=(a.w+b.w)/2 && dx<=width*4.5;
        return dy>=(a.h+b.h)/2 && dy<=h*9 && aligned(a,b);
    }
    private static boolean paired(Line a,ArrayList<Line> options){
        for(Line b:options)if(a!=b && neighbors(a,b))return true;
        return false;
    }

    static Match find(Bitmap frame,LineReader reader)throws Exception{
        ArrayList<Line> candidates=lines(frame);
        ArrayList<Line> names=new ArrayList<>();
        // A title is optional. Screen unrelated text by geometry before running OCR.
        for(Line c:candidates){
            if(!paired(c,candidates))continue;
            String label=Pinky.gameLabel(c.read(frame,reader));
            if(label!=null){c.label=label;names.add(c);}
        }
        Match direct=arrange(names);
        // Do not reinterpret a successful or conflicting text menu.
        if(direct!=null || names.size()>=2)return direct;
        return captions(frame,reader,regions(frame,true));
    }

    // A tightly spaced icon and its caption may form a single near-square component.
    // Work in readable coordinates. Only rotate the small OCR crop, never the frame.
    private static Line turn(Line a,int w,int h,int quarter){
        switch(quarter){
            case 1:return new Line(a.y,w-a.x,a.h,a.w);
            case 2:return new Line(w-a.x,h-a.y,a.w,a.h);
            case 3:return new Line(h-a.y,a.x,a.h,a.w);
            default:return a;
        }
    }
    private static String caption(Bitmap frame,Line band,int q,Line raw,LineReader reader)throws Exception{
        int left=raw.x-raw.w/2,top=raw.y-raw.h/2;
        if(q==0)return reader.read(frame,left,top,raw.w,raw.h);
        int[] pixels=new int[raw.w*raw.h],upright=new int[pixels.length];
        frame.getPixels(pixels,0,raw.w,left,top,raw.w,raw.h);
        for(int y=0;y<raw.h;y++)for(int x=0;x<raw.w;x++){
            int i=q==1?(raw.w-1-x)*raw.h+y:q==2?pixels.length-1-y*raw.w-x:x*raw.h+raw.h-1-y;
            upright[i]=pixels[y*raw.w+x];
        }
        Bitmap crop=Bitmap.createBitmap(upright,band.w,band.h,Bitmap.Config.ARGB_8888);
        try{return reader.read(crop,0,0,band.w,band.h);}
        finally{crop.recycle();}
    }
    private static Match captions(Bitmap frame,LineReader reader,ArrayList<Line> blocks)throws Exception{
        if(blocks.size()<2)return null;
        Match result=null;
        for(int q=0;q<4;q++){
            int w=q%2==0?frame.getWidth():frame.getHeight();
            int h=q%2==0?frame.getHeight():frame.getWidth();
            ArrayList<Line> bands=new ArrayList<>();
            for(Line block:blocks){
                Line a=turn(block,frame.getWidth(),frame.getHeight(),q);
                if(a.w*10<a.h*9 || a.w>2*a.h)continue;
                int half=Math.min(a.w/2+a.w/10,Math.min(a.x,w-a.x));
                int height=Math.max(4,Math.round(Math.min(a.w*.13f,a.h*.16f)));
                int center=a.y+a.h/2-Math.round(height*.65f);
                if(center-height>=0 && center+height<=h)bands.add(new Line(a.x,center,half*2,height*2));
            }
            ArrayList<Line> names=new ArrayList<>();
            for(Line a:bands){
                boolean row=false;
                for(Line b:bands)if(a!=b && Math.abs(a.y-b.y)<=Math.max(a.h,b.h)*.75 && neighbors(a,b)){
                    row=true;break;
                }
                if(!row)continue;
                Line raw=turn(a,w,h,(4-q)%4);
                String label=Pinky.gameLabel(caption(frame,a,q,raw,reader));
                if(label!=null){a.label=label;names.add(a);}
            }
            Match found=arrange(names);
            if(found==null)continue;
            if(result!=null)return null;
            // Keep the readable ordering and signature, but dispatch in original pixels.
            for(int i=0;i<found.count();i++){
                Line a=found.choices.get(i),raw=turn(a,w,h,(4-q)%4);
                raw.label=a.label;
                found.choices.set(i,raw);
            }
            result=found;
        }
        return result;
    }

    static Match arrange(ArrayList<Line> names){
        ArrayList<Line> menu=new ArrayList<>();
        for(Line name:names)if(paired(name,names))menu.add(name);
        if(menu.size()<2 || menu.size()>99)return null;
        menu.sort((a,b)->Integer.compare(a.y,b.y));
        ArrayList<Integer> rows=new ArrayList<>();
        int columns=0,previous=0,lastGap=0;
        for(int start=0;start<menu.size();){
            Line row=menu.get(start);
            int end=start+1;
            while(end<menu.size() && menu.get(end).y-row.y<=Math.max(row.h,menu.get(end).h)*.75)end++;
            menu.subList(start,end).sort((a,b)->Integer.compare(a.x,b.x));
            int count=end-start;
            if(start==0)columns=count;
            else{
                if(count>columns || (count<columns && end!=menu.size()))return null;
                int gap=menu.get(start).y-menu.get(previous).y;
                int height=Math.max(menu.get(start).h,menu.get(previous).h);
                if(gap<height*.85 || gap>height*9)return null;
                if(lastGap>0 && Math.max(gap,lastGap)>Math.min(gap,lastGap)*1.8)return null;
                lastGap=gap;
            }
            int lastDx=0;
            for(int i=start;i<end;i++){
                Line c=menu.get(i);
                if(start>0 && !aligned(c,menu.get(i-start)))return null;
                if(i==start)continue;
                Line left=menu.get(i-1);
                int dx=c.x-left.x;
                if(!neighbors(left,c) || dx<(c.w+left.w)/2)return null;
                if(lastDx>0 && Math.max(dx,lastDx)>Math.min(dx,lastDx)*1.8)return null;
                lastDx=dx;
            }
            rows.add(count);
            previous=start;
            start=end;
        }
        return new Match(menu,rows);
    }
}
