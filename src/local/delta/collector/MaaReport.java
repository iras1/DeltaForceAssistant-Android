package local.delta.collector;

/** Notifications refer to this run only. Profile history uses its separate one-line summary. */
final class MaaReport {
    static String action(String key){
        switch(key){
            case "CLAIM":return "点击领取";
            case "CLOSE":return "关闭弹窗";
            case "UPGRADE":return "返回升级制造";
            case "CANCEL_FISH":return "取消钓鱼资源下载";
            case "CONFIRM":case "RECONNECT":return "确认重连";
            case "OK":return "确认网络异常";
            case "OPEN":return "进入制造站";
            case "SELECT":return "选择配方";
            case "TO_TOP":return "返回配方列表顶部";
            case "NEXT_PAGE":return "下翻配方列表";
            case "FILL":return "打开补齐清单";
            case "SUBMIT":return "确认补料";
            case "START":return "点击生产";
            case "BACK":return "返回总览";
            case "FOCUS_VERIFY":return "定位验证框";
            case "CONFIRM_VERIFY":return "提交验证";
            default:return key;
        }
    }
    static String log(String text){
        int split=text.lastIndexOf(' ');
        if(split<0)return text;
        String suffix;
        switch(text.substring(split+1)){
            case "SENT":suffix="已发送";break;
            case "NOT_SENT":suffix="未发送";break;
            case "UNKNOWN":suffix="结果待核对";break;
            default:return text;
        }
        int at=text.lastIndexOf(" · ",split);
        at=at<0?0:at+3;
        return text.substring(0,at)+action(text.substring(at,split))+" · "+suffix;
    }
    static String rows(Round round){
        StringBuilder body=new StringBuilder();
        String[] displayed=round.reportStates();
        for(int i=0;i<4;i++){
            if(i>0)body.append('\n');
            body.append(Summary.NAMES[i]).append("　").append(displayed[i]==null?"未检查":displayed[i]);
        }
        return body.toString();
    }
    static String failure(String end,Round round){
        if(round==null)return "已暂停："+end;
        if(Summary.REFILL_FULL.equals(end) && round.station>=0)
            return "已暂停："+Summary.NAMES[round.station]+" · "+end+"\n"+rows(round);
        if("连接超时".equals(end))return "已暂停："+Summary.build(true,round.reportStates(),0);
        return "已暂停："+end+"\n"+rows(round);
    }
    static String notice(Round round){
        if(round==null || !"完成".equals(round.end))return "";
        String notice=String.join("\n",round.notices);
        if(!round.hasMissingRecipes())return notice;
        // Keep one delivery. If there was a full station, retain its storage channel.
        String heading=notice.startsWith("仓库空间不足")?"仓库空间不足 · 本轮制造结果":"本轮制造结果";
        return heading+"\n"+rows(round);
    }
}
