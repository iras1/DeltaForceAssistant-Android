package local.delta.collector;

import android.app.*;
import android.content.*;
import android.graphics.Bitmap;
import android.os.Binder;

/** One launch only. The model is loaded lazily after the node path fails. */
final class PickerSession extends IPicker.Stub implements AutoCloseable {
    private final Main app;
    private final GameFrames frames;
    private final IScreen owner;
    private final String savedSignature;
    private boolean current(){
        return !closed && owner==app.service && owner.asBinder().isBinderAlive();
    }
    private final int ordinal;
    private boolean started,closed;
    private LineReader reader;

    PickerSession(Main app,IScreen owner,GameFrames frames,int ordinal){
        this.owner=owner;
        savedSignature=app.getPreferences(0).getString("pickerSignature","");
        this.app=app;this.frames=frames;this.ordinal=ordinal;
    }
    public synchronized String signature(){
        return current() && started?savedSignature:"";
    }
    public synchronized boolean open(int id){
        if(!current()||started||id<0||(id==0)!=(frames==null))return false;
        started=true;
        long token=Binder.clearCallingIdentity();
        try{
            Intent intent=app.getPackageManager().getLaunchIntentForPackage(GuidePolicy.GAME);
            if(intent==null||intent.getComponent()==null||
                    !GuidePolicy.GAME.equals(intent.getComponent().getPackageName()))return false;
            if(id!=0&&!app.getSystemService(ActivityManager.class).isActivityStartAllowedOnDisplay(app,id,intent))return false;
            Context caller=id==0?app:app.getApplicationContext();
            caller.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    ActivityOptions.makeBasic().setLaunchDisplayId(id).toBundle());
            return true;
        }catch(RuntimeException e){return false;}
        finally{Binder.restoreCallingIdentity(token);}
    }
    public synchronized int[] locate(Bitmap primary){
        Bitmap image=primary;
        long token=Binder.clearCallingIdentity();
        try{
            if(!current()||!started||(frames==null)!=(primary!=null))return null;
            if(frames!=null)image=frames.pickerSnapshot();
            if(image==null)return null;
            android.util.Log.i("DeltaControl","picker frame received "+image.getWidth()+"x"+image.getHeight());
            if(reader==null)reader=new LineReader(app);
            VisualPicker.Match m=VisualPicker.find(image,reader);
            if(m==null)return new int[0];
            VisualPicker.Line line=m.select(m.count(),Math.max(1,ordinal));
            // A removed ordinal still supplies count evidence, never substitute another target.
            if(line==null)return new int[]{-1,-1,image.getWidth(),image.getHeight(),m.count(),m.hash()};
            return new int[]{line.x,line.y,image.getWidth(),image.getHeight(),m.count(),m.hash()};
        }catch(Exception e){
            android.util.Log.w("DeltaControl","picker OCR "+e.getClass().getSimpleName());
            return null;
        }finally{
            if(image!=null)image.recycle();
            Binder.restoreCallingIdentity(token);
        }
    }
    public synchronized void close(){
        closed=true;
        if(reader!=null)try{reader.close();}catch(Exception ignored){}
    }
}
