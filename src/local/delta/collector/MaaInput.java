package local.delta.collector;

import android.content.Context;
import android.os.Binder;
import android.util.Log;
import com.aliothmoon.maafw.bridge.InputControlUtils;
import java.util.function.BooleanSupplier;

/** Only game gestures enter this bridge. Credential, editor and system gestures stay separate. */
final class MaaInput {
    private final Context context;
    private String lastRoute="";
    MaaInput(Context context){this.context=context;}

    String send(int displayId,int x,int y,int endX,int endY,int ms,BooleanSupplier current) {
        if(displayId<0 || !current.getAsBoolean())return "任务已取消，手势未发送";
        InputControlUtils.Outcome result;
        long identity=Binder.clearCallingIdentity();
        try{
            result=InputControlUtils.gesture(context,displayId,x,y,endX,endY,ms,current);
        }catch(RuntimeException | LinkageError unknown){
            return "触控结果不明，未重发";
        }finally{Binder.restoreCallingIdentity(identity);}
        switch(result){
            case DELIVERED: route(displayId,"Maa");return "";
            case DENIED: return "SecurityException: INJECT_EVENTS permission denied";
            case CANCELLED: return "任务已取消，手势已停止";
            case UNAVAILABLE:
                if(!current.getAsBoolean())return "任务已取消，手势未发送";
                route(displayId,"input");
                try{
                    String id=Integer.toString(displayId);
                    if(ms<=0)ScreenService.inputCommand(current,"/system/bin/input","-d",id,"tap",""+x,""+y);
                    else ScreenService.inputCommand(current,"/system/bin/input","-d",id,"swipe",""+x,""+y,
                            ""+endX,""+endY,""+Math.min(2000,ms));
                    return "";
                }catch(Exception failed){
                    if("系统输入未发送".equals(failed.getMessage()))return "系统输入未发送，请检查任务状态";
                    if(failed.getMessage()!=null && failed.getMessage().contains("INJECT_EVENTS")
                            && (failed.getMessage().contains("SecurityException")
                            || failed.getMessage().contains("Permission Denial")))
                        return "SecurityException: INJECT_EVENTS permission denied";
                    return "系统输入结果不明，未重发";
                }
            default:return "触控已请求，结果不明，未重发";
        }
    }
    private void route(int displayId,String name){
        String route="display="+displayId+" input="+name;
        if(!route.equals(lastRoute)){Log.i("MaaInput",route);lastRoute=route;}
    }
}
