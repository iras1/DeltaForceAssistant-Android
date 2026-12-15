package local.delta.collector;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import java.util.Random;

/** A small, local illustration shared by the service card and offline preview. */
final class Landscape extends Drawable {
    private final boolean delta, night, wide;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Random random = new Random();

    Landscape(boolean delta, boolean night, boolean wide) {
        this.delta = delta;
        this.night = night;
        this.wide = wide;
    }

    private int tone(int light, int dark, int green) {
        return delta ? green : night ? dark : light;
    }

    @Override public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        float width = bounds.width(), height = bounds.height();
        if (width == 0 || height == 0) return;
        canvas.save();
        canvas.translate(bounds.left,bounds.top);
        random.setSeed(712);
        float scale = width / 360f;
        canvas.scale(scale,scale);
        float h = height / scale;
        int sky = tone(0xff3564ed,0xff202d67,0xff103932);
        int haze = tone(0xffb8e7ff,0xff8298ee,0xff80d7ab);
        paint.setShader(new LinearGradient(180,0,225,h,sky,haze,Shader.TileMode.CLAMP));
        canvas.drawRect(0,0,360,h,paint);
        paint.setShader(null);
        float sunX = wide ? 261 : 260, sunY = h * .28f;
        paint.setShader(new RadialGradient(sunX,sunY,87,0x65ffffff,0x00ffffff,Shader.TileMode.CLAMP));
        canvas.drawCircle(sunX,sunY,87,paint);
        paint.setShader(null);
        paint.setColor(0xdcffffff);
        canvas.drawCircle(sunX,sunY,wide?17:13,paint);
        for(int i=0;i<54;i++){
            paint.setColor(0x66ffffff);
            canvas.drawCircle(random.nextFloat()*360,random.nextFloat()*h*.55f,random.nextFloat()*.75f,paint);
        }
        paint.setColor(0x42ffffff);
        for(int i=0;i<10;i++){
            float x=random.nextFloat()*360, y=h*(.16f+.38f*random.nextFloat());
            canvas.drawRoundRect(x,y,x+12+random.nextFloat()*36,y+1.1f,1,1,paint);
        }
        ridge(canvas,h,tone(0xff719cef,0xff566fc6,0xff46967e),false,
                0,.42f,46,.55f,86,.40f,133,.61f,190,.35f,213,.49f,243,.31f,280,.59f,320,.42f,360,.55f);
        ridge(canvas,h,tone(0xff497aea,0xff394e9a,0xff266351),false,
                0,.48f,53,.62f,94,.58f,130,.72f,190,.52f,228,.67f,260,.52f,282,.59f,335,.40f,360,.49f);
        ridge(canvas,h,tone(0xff2a57c4,0xff253674,0xff19483f),true,
                0,.64f,47,.70f,105,.76f,143,.69f,211,.87f,265,.72f,310,.58f,360,.55f);
        int shadow=tone(0xff16398d,0xff142453,0xff0a302b);
        float mastX=wide?308:292, base=h*.71f;
        tower(canvas,mastX,base,Math.min(61,h*.45f),shadow);
        ridge(canvas,h,shadow,true,
                0,.63f,40,.72f,80,.84f,151,.91f,212,.97f,258,.80f,292,.70f,325,.71f,360,.62f);
        ridge(canvas,h,tone(0xff112e78,0xff101c42,0xff072620),true,
                0,.77f,65,.87f,121,.93f,189,1.02f,260,.96f,313,.88f,360,.74f);
        if(!wide){
            paint.setShader(new LinearGradient(0,0,264,0,
                    new int[]{tone(0xff234cc7,0xff172451,0xff10332f),tone(0xee2e58da,0xee23336e,0xee124138),0x00163262},
                    new float[]{0,.47f,1},Shader.TileMode.CLAMP));
            canvas.drawRect(0,0,360,h,paint);
            paint.setShader(null);
        }
        canvas.restore();
    }

    private void ridge(Canvas canvas,float height,int color,boolean forest,float... points){
        path.reset();
        path.moveTo(0,height+1);
        for(int i=2;i<points.length;i+=2){
            float start=points[i-2], end=points[i];
            for(float x=start;x<end;x+=2){
                float t=(x-start)/(end-start);
                float y=(points[i-1]*(1-t)+points[i+1]*t)*height+random.nextFloat()*2.2f;
                path.lineTo(x,y);
                if(forest && random.nextFloat()<.72f){
                    float tree=(3+random.nextFloat()*9)*(y/height);
                    path.lineTo(x+1,y-tree);
                    path.lineTo(x+2.5f,y+.6f);
                }
            }
        }
        path.lineTo(361,height*points[points.length-1]);
        path.lineTo(361,height+1);
        path.close();
        paint.setColor(color);
        canvas.drawPath(path,paint);
    }

    private void tower(Canvas canvas,float x,float base,float height,int color){
        float y=base-height;
        paint.setColor(color);
        paint.setStrokeWidth(1.45f);
        canvas.drawLine(x,y,x,base,paint);
        for(int side:new int[]{-1,1}){
            canvas.drawLine(x,y+7,x+side*9,base+2,paint);
            for(int j=1;j<5;j++){
                float from=y+7+(height-7)*j/5;
                canvas.drawLine(x+side*j*1.7f,from,x-side*(j+1)*1.7f,from+(height-7)/5,paint);
            }
        }
        canvas.drawRect(x-6,y+10,x+6,y+12,paint);
        canvas.drawRect(x-4,y+6,x+4,y+8,paint);
        canvas.drawRect(x+8,base-7,x+19,base+3,paint);
        paint.setColor(0xffffffff);
        canvas.drawCircle(x,y,2,paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1);
        for(int radius:new int[]{6,11,16}){
            paint.setAlpha(255-radius*10);
            for(int angle:new int[]{-46,134})canvas.drawArc(x-radius,y-radius,x+radius,y+radius,angle,92,false,paint);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setAlpha(255);
    }

    @Override public int getOpacity(){return PixelFormat.OPAQUE;}
    @Override public void setAlpha(int value){}
    @Override public void setColorFilter(ColorFilter filter){}
}
