package local.delta.collector;

import java.io.IOException;
import java.util.ArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Check the foreground input stack without depending on vendor or window names. */
final class NativeLayers {
    static final String STOP_TITLE="DeltaNativeStop";
    private static final String CONFIG="displayId=0, inputConfig=";
    private static final Pattern REGION=Pattern.compile(
            "touchableRegion=\\[([0-9]+),([0-9]+)\\]\\[([0-9]+),([0-9]+)\\](?:, |$)");

    static boolean canWait(boolean attempted,long age,long blocked){
        return !attempted && age>=0 && age<20000 && blocked>=0 && blocked<4000;
    }

    static final class Unsettled extends IOException {
        Unsettled(String message){super(message);}
    }
    // False means covered. Only startup may retry a failed observation.
    // Only a narrow system edge or the controller's own stop button may coexist. Reject a tap
    // or swipe whose bounding rectangle could reach any such touchable region.
    static boolean clear(String input,String name,int w,int h,int rotation,int[] path)throws IOException{
        return clear(input,name,w,h,rotation,path,-1);
    }
    static boolean clear(String input,String name,int w,int h,int rotation,int[] path,int controllerUid)throws IOException{
        if(!input.contains("FocusedDisplayId: 0") || !input.contains("displayId=0, name='"+name+"'"))
            throw new Unsettled("主屏输入焦点已变化");
        ArrayList<String> regions=new ArrayList<>();
        boolean blocked=false;
        for(String line:input.split("\n")){
            int begin=line.indexOf(CONFIG);
            if(begin<0)continue;
            begin+=CONFIG.length();
            int end=line.indexOf(',',begin);
            String flags=line.substring(begin,end<0?line.length():end);
            if(flags.contains("NOT_VISIBLE") || flags.contains("NO_INPUT_CHANNEL"))continue;
            if(line.contains("name="+name+",")){
                if(flags.contains("NOT_TOUCHABLE") || flags.contains("NOT_FOCUSABLE"))break;
                if(blocked)return false;
                if(regions.isEmpty())return true;
                boolean portrait=line.contains("frame=[0,0]["+h+","+w+"]");
                if(!portrait && !line.contains("frame=[0,0]["+w+","+h+"]"))return false;
                for(String region:regions)if(!edgeSafe(region,portrait?h:w,portrait?w:h,portrait?rotation:0,path))return false;
                return true;
            }
            if(!flags.contains("NOT_FOCUSABLE"))throw new Unsettled("存在其他可聚焦窗口");
            if(!flags.contains("TRUSTED_OVERLAY")){
                // Verify UID, title and the same narrow edge/path exclusion used for system UI.
                if(controllerUid>=10000 && line.contains(" ownerUid="+controllerUid+",")
                        && line.contains(" "+STOP_TITLE+",") && !flags.contains("NOT_TOUCHABLE"))
                    regions.add(line);
                else blocked=true;
                continue;
            }
            if(flags.contains("NOT_TOUCHABLE") || flags.contains("SPY") || line.contains("touchableRegion=<empty>"))continue;
            regions.add(line);
        }
        throw new Unsettled("未确认游戏输入窗口");
    }

    private static boolean edgeSafe(String line,int w,int h,int rotation,int[] path){
        Matcher m=REGION.matcher(line);
        if(!m.find())return false;
        int l=Integer.parseInt(m.group(1)),t=Integer.parseInt(m.group(2));
        int r=Integer.parseInt(m.group(3)),b=Integer.parseInt(m.group(4));
        if(l>=r || t>=b || r>w || b>h || m.find())return false;
        int limit=Math.min(w,h)/11;
        if(!((l==0 || r==w) && r-l<=limit || (t==0 || b==h) && b-t<=limit))return false;
        if(path==null)return true;
        int x1=path[0],y1=path[1],x2=path[2],y2=path[3];
        if(w<h){
            if(rotation==1){
                x1=w-1-path[1];y1=path[0];x2=w-1-path[3];y2=path[2];
            }else if(rotation==3){
                x1=path[1];y1=h-1-path[0];x2=path[3];y2=h-1-path[2];
            }else return false;
        }
        return Math.max(x1,x2)+2<l || Math.min(x1,x2)-2>=r ||
               Math.max(y1,y2)+2<t || Math.min(y1,y2)-2>=b;
    }
}
