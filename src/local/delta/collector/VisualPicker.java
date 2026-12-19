package local.delta.collector;

import android.graphics.Bitmap;
import java.util.ArrayList;

/** Full display image, in its readable orientation. Positions refer to this image only. */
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
    static ArrayList<Line> lines(Bitmap f){
        int w=f.getWidth(),h=f.getHeight(),step=Math.max(3,Math.min(w,h)/200);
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
                edge[y*cols+x]=hi-lo>=48;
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
            if(z<3||z>24||a<z*2.5||a>z*11||n<a*z*.24)continue;
            int left=Math.max(0,(l-1)*step),top=Math.max(0,(t-1)*step);
            int width=Math.min(w,(r+2)*step)-left,height=Math.min(h,(b+2)*step)-top;
            out.add(new Line(left+width/2,top+height/2,width,height));
        }
        return out;
    }

    // Same one-based, row-major menu order as the node-based picker.
    // No inference about the account behind an entry.
    static final class Match {
        private final ArrayList<Line> choices;
        Match(ArrayList<Line> choices){this.choices=choices;}
        int hash(){
            ArrayList<String> labels=new ArrayList<>();
            for(Line line:choices)labels.add(line.label);
            return ChoiceGuard.hash(labels);
        }
        int count(){return choices.size();}
        Line select(int expectedCount,int index){
            if(expectedCount!=count() || index<1 || index>count())return null;
            return choices.get(index-1);
        }
    }

    static Match find(Bitmap frame,LineReader reader)throws Exception{
        ArrayList<Line> candidates=lines(frame);
        if(candidates.size()>64)return null;
        ArrayList<Line> names=new ArrayList<>();
        Line title=null;
        for(Line c:candidates){
            String text=c.read(frame,reader).replace(" ","");
            if(PickerEvidence.heading(text)){
                if(title!=null)return null;
                title=c;
            }else if(Pinky.gameLabel(text)!=null && text.length()<10){
                c.label=Pinky.gameLabel(text);
                names.add(c);
            }
        }
        if(title==null)return null;
        final int heading=title.y;
        names.removeIf(item->item.y<=heading);
        if(names.size()<2)return null;
        names.sort((a,b)->Integer.compare(a.y,b.y));
        Line first=names.get(0);
        if(first.y<=title.y || first.y-title.y>12*Math.max(first.h,title.h))return null;
        for(Line c:names)if(c.h>first.h*1.7 || first.h>c.h*1.7)return null;
        int previousY=first.y;
        for(int start=0;start<names.size();){
            Line row=names.get(start);
            if(row.y-previousY>8*first.h)return null;
            previousY=row.y;
            int end=start+1;
            while(end<names.size() && names.get(end).y-row.y<row.h*.85)end++;
            names.subList(start,end).sort((a,b)->Integer.compare(a.x,b.x));
            for(int i=start+1;i<end;i++){
                Line left=names.get(i-1),right=names.get(i);
                if(right.x-left.x<(left.w+right.w)/2)return null;
            }
            start=end;
        }
        return new Match(names);
    }
}
