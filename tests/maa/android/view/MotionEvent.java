package android.view;
public final class MotionEvent extends InputEvent {
    public static final int TOOL_TYPE_FINGER=1,ACTION_MASK=255,ACTION_CANCEL=3,ACTION_POINTER_INDEX_SHIFT=8;
    public static final class PointerProperties { public int id,toolType; }
    public static final class PointerCoords { public float x,y,pressure,size; }
    public int action,x,y;
    public float pressure;
    public boolean recycled;
    public long down,when;
    public static MotionEvent obtain(long down,long when,int action,int n,PointerProperties[] properties,
            PointerCoords[] points,int meta,int buttons,float xScale,float yScale,int device,int edges,int source,int flags){
        if(n!=1 || properties[0].id!=0 || properties[0].toolType!=1 || source!=4098)throw new AssertionError();
        MotionEvent event=new MotionEvent();
        event.down=down;event.when=when;event.action=action;
        event.x=(int)points[0].x;event.y=(int)points[0].y;event.pressure=points[0].pressure;
        return event;
    }
    public void recycle(){if(recycled)throw new AssertionError();recycled=true;}
}
