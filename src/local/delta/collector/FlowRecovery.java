package local.delta.collector;

import java.util.regex.Pattern;

/** Decisions here never issue a tap. Only the original task may confirm a transaction. */
final class FlowRecovery {
    private static final Pattern TIME=Pattern.compile("(\\d{1,3})[:：]([0-5]\\d)[:：]([0-5]\\d)");
    static boolean runningTimer(String timer,String action){
        // The very same rectangle shows e.g. "12:00:00" before production.
        return TIME.matcher(timer).find() && (timer.contains("剩余")
                || action.contains("中止") || action.contains("终止") || action.contains("停止制造"));
    }
    static boolean stopAction(String action){
        return action.contains("中止") || action.contains("终止") || action.contains("停止")
                || action.contains("取消") || action.contains("暂停") || action.contains("制造中")
                || action.contains("生产中");
    }
    enum Page {
        UNKNOWN("未知画面"), MODE("模式选择"), LOBBY("游戏大厅"), NOTICE("活动公告"),
        OVERVIEW("制造总览"), STATION("制造页"), RUNNING("制造中详情"), SHEET("补齐清单"), REWARD("获得奖励");
        final String label;
        Page(String label){this.label=label;}
    }
    enum Target { OVERVIEW, IDLE, PROGRESS, STATION, RECIPE, SHEET, QUOTE, CLOSE_SHEET, CLAIM, DISMISS, BUY, START }
    enum Action { WAIT, DISMISS_NOTICE, DISMISS_REWARD, CLOSE_SHEET, BACK, RESCAN, STOP }
    enum Send { CLAIM, BUY, START }
    static final class Scene {
        final Page page;
        final int dept;
        Scene(Page page){this(page,-1);}
        Scene(Page page,int dept){this.page=page;this.dept=dept;}
        boolean same(Scene previous){return previous!=null && previous.page==page && previous.dept==dept;}
    }

    // One guard per station, not per attempt. Navigation retries cannot reset transaction state.
    static final class Guard {
        private int sent;
        private int moves, retries;
        boolean skipCraft;
        Send pending;
        boolean sent(Send action){return (sent & (1<<action.ordinal()))!=0;}
        boolean canClaim(){return pending==null && sent==0;}
        boolean begin(Send action,boolean readOnly){
            if(readOnly || pending!=null || sent(action) || sent(Send.START) || (skipCraft && action!=Send.CLAIM)
                    || action==Send.CLAIM && sent(Send.BUY))return false;
            sent|=1<<action.ordinal();
            pending=action;
            return true;
        }
        void confirm(Send action){
            if(pending!=action)throw new IllegalStateException("待确认操作不一致");
            pending=null;
        }
        void interrupted(Target target){
            // The player can also cancel a dialog or collect manually.
            if(pending==Send.BUY || pending==Send.START || target==Target.QUOTE
                    || target==Target.SHEET || target==Target.CLOSE_SHEET)skipCraft=true;
            pending=null;
        }
        boolean retry(){return pending==null && ++retries<=2;}
        boolean move(){return ++moves<=6;}
    }

    // Called only after the expected condition missed. Do not infer success from a page name.
    static Action decide(Scene actual,Target target,int dept,Send pending,boolean expired){
        Page p=actual.page;
        Action wait=expired?Action.STOP:Action.WAIT;
        if(p==Page.UNKNOWN)return wait;
        if(p==Page.NOTICE)return Action.DISMISS_NOTICE;
        if(pending!=null){
            if(pending==Send.CLAIM && target==Target.DISMISS && p==Page.REWARD)
                return Action.DISMISS_REWARD;
            // A known transition can be resumed without a receipt or resending the action.
            boolean sameScreen=pending==Send.BUY && p==Page.SHEET;
            return sameScreen && !expired?Action.WAIT:Action.RESCAN;
        }
        if(p==Page.LOBBY || p==Page.MODE)return Action.RESCAN;
        if(p==Page.REWARD)return Action.DISMISS_REWARD;
        if(p==Page.SHEET){
            if(target==Target.SHEET || target==Target.QUOTE)return wait;
            if(target==Target.CLOSE_SHEET)return expired?Action.RESCAN:Action.WAIT;
            return Action.CLOSE_SHEET;
        }
        if(p==Page.OVERVIEW)return target==Target.OVERVIEW ? wait : Action.RESCAN;
        if(p==Page.RUNNING || p==Page.STATION){
            if(target==Target.OVERVIEW || target==Target.IDLE || target==Target.PROGRESS)return Action.BACK;
            if(p==Page.RUNNING)return Action.RESCAN;
            if(actual.dept!=dept)return Action.RESCAN;
            if(target==Target.QUOTE)return Action.RESCAN;
            if(expired && target==Target.CLOSE_SHEET)return Action.RESCAN;
            if(target==Target.SHEET || expired && (target==Target.RECIPE || target==Target.STATION))
                return Action.RESCAN;
        }
        return wait;
    }
}
