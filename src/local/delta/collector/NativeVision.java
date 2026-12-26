package local.delta.collector;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/** Template, colour and text queries over the recognition graph. Keeps templates and patterns, never pixels. */
final class NativeVision {
    private static final EntryMap.Hit MISS=null;
    private final JSONObject graph;
    private final MaaReader.Files assets;
    private final LegacyOcr ocr;
    private final Map<String,Template> templates=new HashMap<>();
    private final Map<String,Pattern> patterns=new HashMap<>();

    NativeVision(JSONObject graph,MaaReader.Files assets,LegacyOcr ocr){
        this.graph=graph;this.assets=assets;this.ocr=ocr;
    }

    /** First matching node of the entry's list. x and y are the top left corner of the match. */
    EntryMap.Hit query(String entry,String changes,int[] pixels,int width,int height)throws Exception{
        Query q=new Query(new JSONObject(changes),pixels,width,height);
        JSONArray next=q.node(entry).getJSONArray("next");
        for(int i=0;i<next.length();i++){
            String name=next.getString(i);
            EntryMap.Hit hit=q.match(name);
            if(hit!=MISS)return new EntryMap.Hit(name,hit.x,hit.y,hit.text);
        }
        return new EntryMap.Hit("Unknown",0,0);
    }

    private final class Query {
        final JSONObject changes;
        final int[] pixels;
        final int width,height;
        // Alert nodes test the same crop under several names.
        final Map<String,Object> seen=new HashMap<>();
        Query(JSONObject changes,int[] pixels,int width,int height){
            this.changes=changes;this.pixels=pixels;this.width=width;this.height=height;
        }
        JSONObject node(String name)throws Exception{
            JSONObject base=graph.optJSONObject(name),over=changes.optJSONObject(name);
            if(over==null)return base;
            if(base==null)return over;
            JSONObject merged=new JSONObject();
            for(JSONObject part:new JSONObject[]{base,over})
                for(Iterator<String> keys=part.keys();keys.hasNext();){String k=keys.next();merged.put(k,part.get(k));}
            return merged;
        }
        EntryMap.Hit match(String name)throws Exception{
            JSONObject n=node(name);
            switch(n.optString("recognition")){
                case "":return new EntryMap.Hit(name,0,0);
                case "And":{
                    JSONArray all=n.getJSONArray("all_of");
                    EntryMap.Hit first=MISS;
                    for(int i=0;i<all.length();i++){
                        EntryMap.Hit hit=match(all.getString(i));
                        if(hit==MISS)return MISS;
                        if(i==0)first=hit;
                    }
                    return first;
                }
                case "Or":{
                    JSONArray any=n.getJSONArray("any_of");
                    for(int i=0;i<any.length();i++){
                        EntryMap.Hit hit=match(any.getString(i));
                        if(hit!=MISS)return hit;
                    }
                    return MISS;
                }
            }
            JSONArray r=n.getJSONArray("roi");
            int x=Math.max(0,r.getInt(0)),y=Math.max(0,r.getInt(1));
            int w=Math.min(width,r.getInt(0)+r.getInt(2))-x,h=Math.min(height,r.getInt(1)+r.getInt(3))-y;
            if(w<=0 || h<=0)return MISS;
            switch(n.getString("recognition")){
                case "TemplateMatch":return template(name,n,x,y,w,h);
                case "OCR":return text(name,n,x,y,w,h);
                case "ColorMatch":return color(name,n,x,y,w,h);
                default:throw new IllegalArgumentException("recognition: "+name);
            }
        }
        EntryMap.Hit template(String name,JSONObject n,int x,int y,int w,int h)throws Exception{
            String file=n.getString("template"),key=file+" "+x+" "+y+" "+w+" "+h;
            Template.Match best=(Template.Match)seen.get(key);
            if(best==null){
                Template t=templates.get(file);
                if(t==null)templates.put(file,t=load(file));
                seen.put(key,best=t.search(pixels,width,x,y,w,h));
            }
            return best.score>n.getDouble("threshold")?new EntryMap.Hit(name,best.x,best.y):MISS;
        }
        EntryMap.Hit text(String name,JSONObject n,int x,int y,int w,int h)throws Exception{
            String key=x+" "+y+" "+w+" "+h;
            LegacyOcr.Line line=(LegacyOcr.Line)seen.get(key);
            if(line==null)seen.put(key,line=ocr.line(pixels,width,x,y,w,h));
            if(line.text.isEmpty() || line.score<n.optDouble("threshold",.3))return MISS;
            JSONArray expected=n.getJSONArray("expected");
            for(int i=0;i<expected.length();i++){
                String word=expected.getString(i);
                Pattern p=patterns.get(word);
                if(p==null)patterns.put(word,p=Pattern.compile(word));
                if(p.matcher(line.text).find())return new EntryMap.Hit(name,x,y,line.text);
            }
            return MISS;
        }
        EntryMap.Hit color(String name,JSONObject n,int x,int y,int w,int h)throws Exception{
            JSONArray lo=n.getJSONArray("lower").getJSONArray(0),hi=n.getJSONArray("upper").getJSONArray(0);
            int a0=lo.getInt(0),b0=lo.getInt(1),c0=lo.getInt(2),a1=hi.getInt(0),b1=hi.getInt(1),c1=hi.getInt(2);
            boolean hsv=n.getInt("method")==40;
            int count=0,left=x+w,top=-1;
            for(int v=y;v<y+h;v++)for(int u=x;u<x+w;u++){
                int p=pixels[v*width+u],a=p>>16&255,b=p>>8&255,c=p&255;
                if(hsv){
                    int max=Math.max(a,Math.max(b,c)),span=max-Math.min(a,Math.min(b,c));
                    float hue=span==0?0:max==a?(b-c)*30f/span:max==b?60+(c-a)*30f/span:120+(a-b)*30f/span;
                    a=Math.round(hue<0?hue+180:hue)%180;
                    b=max==0?0:Math.round(span*255f/max);
                    c=max;
                }
                if(a<a0 || a>a1 || b<b0 || b>b1 || c<c0 || c>c1)continue;
                count++;
                if(top<0)top=v;
                if(u<left)left=u;
            }
            return count>=n.getInt("count")?new EntryMap.Hit(name,left,top):MISS;
        }
    }
    private Template load(String file)throws IOException{
        try(InputStream in=assets.open("maa_"+file)){
            Bitmap image=BitmapFactory.decodeStream(in);
            if(image==null)throw new IOException("template "+file);
            int w=image.getWidth(),h=image.getHeight();
            int[] pixels=new int[w*h];
            image.getPixels(pixels,0,w,0,0,w,h);
            image.recycle();
            return new Template(pixels,w,h);
        }
    }

    /** Mean-free correlation, so a dimmed screen scores the same. A blurred grey pass picks a few
     *  places, then full colour decides. */
    static final class Template {
        static final class Match {
            final int x,y;final double score;
            Match(int x,int y,double score){this.x=x;this.y=y;this.score=score;}
        }
        private static final int CANDIDATES=6;
        private final int w,h,cell,step,columns,rows;
        private final int[] pixels,coarse;
        private final int[] mean=new int[3];
        private final double norm,coarseNorm;
        private final long coarseSum;

        Template(int[] pixels,int w,int h){
            this.pixels=pixels;this.w=w;this.h=h;
            cell=Math.max(1,Math.min(8,Math.min(w,h)/8));
            step=Math.max(1,cell/2);
            columns=w/cell;rows=h/cell;
            int[] grey=blur(pixels,w,0,0,w,h,cell);
            coarse=new int[columns*rows];
            long sum=0,squares=0;
            for(int r=0;r<rows;r++)for(int c=0;c<columns;c++){
                int v=grey[r*cell*w+c*cell];
                coarse[r*columns+c]=v;sum+=v;squares+=v*v;
            }
            coarseSum=sum;
            coarseNorm=Math.sqrt((double)coarse.length*squares-(double)sum*sum);
            double total=0;
            for(int k=0;k<3;k++){
                long s=0,q=0;
                for(int p:pixels){int v=p>>8*k&255;s+=v;q+=v*v;}
                total+=q-(double)s*s/pixels.length;
                mean[k]=(int)Math.round((double)s/pixels.length);
            }
            norm=Math.sqrt(total);
        }
        /** Average grey (times four) of the cell starting at each pixel. */
        private static int[] blur(int[] image,int stride,int x,int y,int w,int h,int cell){
            int[] out=new int[w*h],sums=new int[w];
            for(int r=h-1;r>=0;r--){
                int run=0;
                for(int c=w-1;c>=0;c--){
                    sums[c]+=grey(image[(y+r)*stride+x+c]);
                    if(r+cell<h)sums[c]-=grey(image[(y+r+cell)*stride+x+c]);
                    run+=sums[c];
                    if(c+cell<w)run-=sums[c+cell];
                    out[r*w+c]=run/(cell*cell);
                }
            }
            return out;
        }
        private static int grey(int p){return ((p>>16&255)*77+(p>>8&255)*150+(p&255)*29)>>6;}

        Match search(int[] image,int stride,int x,int y,int width,int height){
            Match best=new Match(0,0,0);
            int across=width-w,down=height-h;
            if(across<0 || down<0)return best;
            int[] grey=blur(image,stride,x,y,width,height,cell);
            int nx=across/step+1,ny=down/step+1,n=coarse.length;
            float[] scores=new float[nx*ny];
            for(int j=0;j<ny;j++)for(int i=0;i<nx;i++){
                long sum=0,squares=0,dot=0;
                for(int r=0,t=0;r<rows;r++){
                    int at=(j*step+r*cell)*width+i*step;
                    for(int c=0;c<columns;c++,at+=cell){
                        int v=grey[at];sum+=v;squares+=v*v;dot+=v*coarse[t++];
                    }
                }
                double spread=(double)n*squares-(double)sum*sum;
                scores[j*nx+i]=spread<=0?0:(float)((n*(double)dot-(double)sum*coarseSum)/(Math.sqrt(spread)*coarseNorm));
            }
            int nearX=Math.max(1,w/2/step),nearY=Math.max(1,h/2/step);
            for(int k=0;k<CANDIDATES;k++){
                int at=0;
                for(int i=1;i<scores.length;i++)if(scores[i]>scores[at])at=i;
                if(scores[at]<=0)break;
                int ci=at%nx,cj=at/nx;
                for(int v=Math.max(0,cj*step-step);v<=Math.min(down,cj*step+step);v++)
                    for(int u=Math.max(0,ci*step-step);u<=Math.min(across,ci*step+step);u++){
                        double s=score(image,stride,x+u,y+v);
                        if(s>best.score)best=new Match(x+u,y+v,s);
                    }
                for(int v=Math.max(0,cj-nearY);v<=Math.min(ny-1,cj+nearY);v++)
                    for(int u=Math.max(0,ci-nearX);u<=Math.min(nx-1,ci+nearX);u++)scores[v*nx+u]=0;
            }
            return best;
        }
        private double score(int[] image,int stride,int x,int y){
            long s0=0,s1=0,s2=0,q=0,dot=0;
            int m0=mean[0],m1=mean[1],m2=mean[2];
            long t0=0,t1=0,t2=0;
            for(int r=0,i=0;r<h;r++){
                int at=(y+r)*stride+x,rowDot=0,rowSquares=0;
                for(int c=0;c<w;c++,i++){
                    int p=image[at+c],t=pixels[i];
                    int a=p&255,b=p>>8&255,d=p>>16&255,ta=(t&255)-m0,tb=(t>>8&255)-m1,td=(t>>16&255)-m2;
                    s0+=a;s1+=b;s2+=d;t0+=ta;t1+=tb;t2+=td;
                    rowSquares+=a*a+b*b+d*d;
                    rowDot+=a*ta+b*tb+d*td;
                }
                q+=rowSquares;dot+=rowDot;
            }
            double n=pixels.length;
            double spread=q-((double)s0*s0+(double)s1*s1+(double)s2*s2)/n;
            if(spread<=n*.01 || norm<=0)return 0;
            return (dot-((double)s0*t0+(double)s1*t1+(double)s2*t2)/n)/(Math.sqrt(spread)*norm);
        }
    }
}
