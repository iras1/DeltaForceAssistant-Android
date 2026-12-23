package local.delta.collector;

/** Monotonic times, one instance per run. Gesture dispatch always remains with the host. */
final class LinkGate {
    enum Decision { PASS, PAUSE, CONFIRM, OK, EXPIRED, RESUME }
    private long started = -1, lastConfirm = -1, okAt = -1, normalAt;
    private String page = "";
    private int confirms;
    int confirmRadius(){return confirms>1?6:0;}
    boolean active() { return started >= 0; }
    boolean inWindow(long now) { return active() && now-started < 90000; }
    void notSent(Decision action) {
        if (action == Decision.OK) okAt = -1;
        if (action == Decision.CONFIRM) {lastConfirm = -1;confirms=Math.max(0,confirms-1);}
    }
    Decision step(long now, String view) {
        return step(now,view,"Overview".equals(view) || "Reward".equals(view));
    }
    Decision step(long now, String view, boolean normal) {
        boolean confirm = "Confirm".equals(view), error = "Exception".equals(view);
        if (!active()) {
            if (!error && !confirm && !"Wait".equals(view)) return Decision.PASS;
            started = now;
            confirms=0;
        }
        if (now - started >= 90000) return Decision.EXPIRED;
        if (!normal) page = "";
        else if (!view.equals(page)) {
            page = view;
            normalAt = now;
        } else if (now - normalAt >= (confirms>0?3000:500) && (okAt < 0 || now - okAt >= 1000)) {
            started = lastConfirm = okAt = -1;
            page = "";
            return Decision.RESUME;
        }
        // One acknowledgement. A second appearance ~500 ms later is not a recovery.
        // Allow a slow first normal frame to be confirmed by a second one.
        if (okAt >= 0) {
            if (error && now - okAt >= 700 || !normal && now - okAt >= 3000 || now - okAt >= 6000)
                return Decision.EXPIRED;
            return Decision.PAUSE;
        }
        if (error) {
            okAt = now;
            return Decision.OK;
        }
        if (confirm && (lastConfirm < 0 || now - lastConfirm >= 2000)) {
            lastConfirm = now;
            confirms++;
            return Decision.CONFIRM;
        }
        return Decision.PAUSE;
    }
}
