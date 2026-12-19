package local.delta.collector;

import java.util.regex.*;


final class LaunchCheck {

    private static final Pattern DISPLAY=Pattern.compile("(?m)^\\h*Display\\h*#(\\d+)(?=\\s|[:(]|$)");
    private static final Pattern HISTORY=Pattern.compile("(?m)^\\h*\\*\\h*Hist\\b.*$");
    // The trailing "ResumedActivity:" summary is global, even below the last display.
    private static final Pattern RESUMED=Pattern.compile("(?m)^\\h*(?:mResumedActivity|topResumedActivity)\\h*[:=]\\h*ActivityRecord\\{.*$");
    private static final Pattern COMPONENT=Pattern.compile("(?:^|[\\s{])u(\\d+)\\s+([\\w.]+)/");
    private static final Pattern DEAD=Pattern.compile("(?m)^\\h*(?:mState|state)=DESTROYED\\b");
    static String inspect(String dump,String id,String user,String pkg){
        Matcher displays=DISPLAY.matcher(dump);
        while(displays.find()){
            if(!id.equals(displays.group(1)))continue;
            int start=displays.end();
            String block=dump.substring(start,displays.find()?displays.start():dump.length());
            Matcher live=RESUMED.matcher(block);
            boolean active=false;
            while(live.find()){
                Matcher component=COMPONENT.matcher(live.group());
                if(!component.find())return "unknown_active";
                if(!pkg.equals(component.group(2)))return "other_active";
                if(!user.equals(component.group(1)))return "other_user";
                active=true;
            }
            if(active)return "ok";
            Matcher rows=HISTORY.matcher(block);
            boolean found=rows.find();
            while(found){
                String row=rows.group();
                int from=rows.end();
                found=rows.find();
                String detail=block.substring(from,found?rows.start():block.length());
                if(DEAD.matcher(detail).find() || (detail.contains("app=null") && detail.contains("state=STOPPED")))continue;
                Matcher component=COMPONENT.matcher(row);
                if(!component.find())return "unknown_record";
                if(!pkg.equals(component.group(2)))return "other_top";
                if(!user.equals(component.group(1)))return "other_user";
                return "ok";
            }
            return "no_activity";
        }
        return "no_display";
    }
    static boolean startFailed(String output){
        return Pattern.compile("(?im)^\\h*(?:Error\\b|Failure\\b|SecurityException\\b|Permission Denial:|Exception\\b)").matcher(output).find();
    }
    // Unknown package state must never disable multi-user protection.
    static boolean needsGuard(String state,String user){
        Matcher rows=Pattern.compile("(?m)^\\h*User\\h+(\\d+):.*$").matcher(state);
        boolean selected=false;
        while(rows.find()){
            String row=rows.group();
            if(row.contains(" installed=false"))continue;
            if(!row.contains(" installed=true") || !user.equals(rows.group(1)))return true;
            selected=true;
        }
        return !selected;
    }
}
