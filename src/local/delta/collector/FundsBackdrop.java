package local.delta.collector;

import android.graphics.*;
import android.graphics.drawable.Drawable;

/** Background of the liquid assets card: a deep accent gradient, a soft glow and fine diagonal hatching. */
final class FundsBackdrop extends Drawable {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    // The translucent hatch must never change the gradient alpha on the next draw.
    private final Paint hatch=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int from,to,glow;
    private final float density;

    FundsBackdrop(Ui ui){
        density=ui.app.getResources().getDisplayMetrics().density;
        hatch.setColor(Color.WHITE);
        hatch.setStrokeWidth(Math.max(1,density*.8f));
        if(ui.delta){from=0xff0f5a45;to=0xff123230;glow=0x5549edac;}
        else if(ui.dark){from=0xff2c4c9e;to=0xff1b2645;glow=0x4492b3ff;}
        else{from=0xff3a6cf0;to=0xff1d3fae;glow=0x55a9c8ff;}
    }

    @Override public void draw(Canvas canvas){
        Rect b=getBounds();
        float w=b.width(),h=b.height();
        if(w<=0 || h<=0)return;
        canvas.save();
        canvas.translate(b.left,b.top);
        paint.setShader(new LinearGradient(0,0,w,h,from,to,Shader.TileMode.CLAMP));
        canvas.drawRect(0,0,w,h,paint);
        float r=h*1.15f;
        paint.setShader(new RadialGradient(w*.92f,-h*.1f,r,glow,glow&0x00ffffff,Shader.TileMode.CLAMP));
        canvas.drawCircle(w*.92f,-h*.1f,r,paint);
        paint.setShader(null);
        // Hatching fades toward the text on the left so the amount stays easy to read.
        float step=density*9;
        for(float x=w*.45f;x<w+h;x+=step){
            float t=(x-w*.45f)/(w*.55f+h);
            int opacity=(int)(10+16*Math.min(1,t));
            hatch.setAlpha((opacity*paint.getAlpha()+127)/255);
            canvas.drawLine(x,0,x-h,h,hatch);
        }
        canvas.restore();
    }
    @Override public int getAlpha(){return paint.getAlpha();}
    @Override public void setAlpha(int alpha){
        if(alpha==paint.getAlpha())return;
        paint.setAlpha(alpha);
        invalidateSelf();
    }
    @Override public void setColorFilter(ColorFilter filter){
        paint.setColorFilter(filter);
        hatch.setColorFilter(filter);
        invalidateSelf();
    }
    @Override public int getOpacity(){
        return paint.getAlpha()==255 && paint.getColorFilter()==null?PixelFormat.OPAQUE:PixelFormat.TRANSLUCENT;
    }
}
