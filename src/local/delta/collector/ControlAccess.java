package local.delta.collector;

/** A saved Root preference alone cannot prove that su is still available. */
enum ControlAccess {
    SHIZUKU("已授权", "", "", "可选"),
    ROOT("", "可选", "已授权", ""),
    VERIFY_ROOT("", "可选", "待验证", "验证"),
    VERIFY_ONLY("未授权", "授权", "待验证", "验证"),
    VERIFY_OFFLINE("未运行", "授权", "待验证", "验证"),
    NONE("未授权", "授权", "未授权", "授权"),
    OFFLINE("未运行", "授权", "未授权", "授权");

    final String shizukuState, shizukuAction, rootState, rootAction;
    ControlAccess(String state,String action,String root,String request){
        shizukuState=state;
        shizukuAction=action;
        rootState=root;
        rootAction=request;
    }

    enum ManagerAction { INSTALL, OPEN, AUTHORIZE }

    // A live binder may outlast the manager APK. Preserve already granted access.
    static ManagerAction managerAction(boolean installed,boolean running,boolean granted){
        if(!installed && !(running && granted))return ManagerAction.INSTALL;
        return running?ManagerAction.AUTHORIZE:ManagerAction.OPEN;
    }

    static ControlAccess resolve(boolean root,boolean verified,boolean running,boolean granted){
        if(root && verified)return ROOT;
        if(root)return granted?VERIFY_ROOT:running?VERIFY_ONLY:VERIFY_OFFLINE;
        return granted?SHIZUKU:running?NONE:OFFLINE;
    }
}
