// Local Delta Assistant adapter, 2026-12-21 (AGPL-3.0). In-process fallback from Main.java.
// Each delayed task captures its ticket. A dequeued callback cannot deliver a replacement pass.
package com.aliothmoon.maafw.schedule;

import android.os.Handler;
import java.util.function.Consumer;

/** Main-looper fallback to the OS alarm. The receiver and the app use the same claim. */
public final class ScheduleTimer<T extends ScheduleReceiver.Ticket> {
    private final Handler handler;
    private final Consumer<T> deliver;
    private Runnable pending;

    public ScheduleTimer(Handler handler,Consumer<T> deliver){
        this.handler=handler;
        this.deliver=deliver;
    }

    public void arm(T ticket,long delayMs){
        cancel();
        if(ticket==null)return;
        pending=new Runnable(){
            @Override public void run(){
                if(this!=pending)return;
                pending=null;
                deliver.accept(ticket);
            }
        };
        if(!handler.postDelayed(pending,Math.max(0L,delayMs)))pending=null;
    }

    public void cancel(){
        Runnable previous=pending;
        pending=null;
        if(previous!=null)handler.removeCallbacks(previous);
    }
}
