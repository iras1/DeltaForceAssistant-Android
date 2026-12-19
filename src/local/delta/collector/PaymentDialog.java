package local.delta.collector;

import android.graphics.Bitmap;

/** Relative to the green confirm label, never to the left-hand account control. */
final class PaymentDialog {
    final int x,y;
    PaymentDialog(int x,int y){this.x=x;this.y=y;}
    boolean same(PaymentDialog other){
        return other!=null && Math.abs(other.x-x)<=5 && Math.abs(other.y-y)<=5;
    }
    static PaymentDialog read(Bitmap b,HudFrame.Reader ocr)throws Exception{
        int mid=b.getWidth()/2;
        int[] p=new int[144*96];
        b.getPixels(p,0,144,mid+90,528,144,96);
        int l=144,r=-1,t=96,d=-1,count=0;
        int[] rows=new int[96];
        for(int i=0;i<p.length;i++){
            int c=p[i],g=c>>8&255;
            if(g>=75 && g-(c>>16&255)>=38 && g-(c&255)>=13)rows[i/144]++;
        }
        for(int i=0;i<p.length;i++){
            if(rows[i/144]>75 || rows[i/144]<7)continue;
            int c=p[i],g=c>>8&255;
            if(g<75 || g-(c>>16&255)<38 || g-(c&255)<13)continue;
            int u=i%144,v=i/144;
            // Ignore the thin border along the bottom of the button.
            if(u<2 || u>=142 || v>=94 || v<2)continue;
            int up=p[i-288],down=p[i+288];
            if((up>>8&255)<g*.65 && (down>>8&255)<g*.65)continue;
            l=Math.min(l,u);r=Math.max(r,u);t=Math.min(t,v);d=Math.max(d,v);count++;
        }
        if(count<44 || r-l<22 || r-l>64 || d-t<10 || d-t>32)return null;
        int x=mid+90+(l+r)/2,y=528+(t+d)/2;
        int yellow=0;
        b.getPixels(p,0,360,x-474,y-219,360,34);
        for(int i=0;i<360*34;i++){
            int c=p[i],red=c>>16&255,g=c>>8&255;
            if(red>88 && red>g && g-(c&255)>32)yellow++;
        }
        if(yellow<90)return null;
        String body=ocr.read("verify.body",x-476,y-301,434,35,0);
        if(!body.contains("二级密码") || !(body.contains("验证") || body.contains("完成操作")))return null;
        String button=ocr.read("verify.ok",x-29,y-16,59,33,0);
        if(!button.contains("确定"))return null;
        return new PaymentDialog(x,y);
    }
    // Retain only the visible shopping rows in memory. A changed glyph, item or
    // quantity must not authorize a second payment after a verification-only result.
    static final class Rows {
        private static final int W=1100,H=394;
        private final int[] pixels=new int[W*H];
        Rows(Bitmap b){b.getPixels(pixels,0,W,b.getWidth()/2-W/2,138,W,H);}
        boolean matches(Bitmap b){
            int[] row=new int[W];
            int detail=0,amount=0;
            for(int y=0;y<H;y++){
                b.getPixels(row,0,W,b.getWidth()/2-W/2,138+y,W,1);
                for(int x=0;x<W;x++){
                    int a=pixels[y*W+x],c=row[x];
                    if(Math.abs((a&255)-(c&255))>28 || Math.abs((a>>8&255)-(c>>8&255))>28
                            || Math.abs((a>>16&255)-(c>>16&255))>28)return false;
                    if(y<114 && (c>>8&255)>95){
                        if(x>100 && x<500)detail++;
                        if(x>875)amount++;
                    }
                }
            }
            return detail>80 && amount>24;
        }
    }
    boolean masked(Bitmap b,int length){
        if(length<=0)return false;
        int runs=0;boolean inside=false;
        for(int u=x-459;u<x+58;u++){
            int bright=0;
            for(int v=y-252;v<y-229;v++){
                int c=b.getPixel(u,v);
                if((c>>16&255)>135 && (c>>8&255)>135)bright++;
            }
            if(bright>1 && !inside)runs++;
            inside=bright>1;
        }
        return runs==length;
    }
}
