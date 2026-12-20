package local.delta.collector;

import android.graphics.Color;
import android.view.*;
import android.widget.*;
import java.util.*;

final class QueuePanel extends Panel {
    private final int dept;
    private final StrategyPanel strategy;
    private Production.Queue queue;
    private RecipeSheet picker;
    private boolean dragging;

    QueuePanel(Console ui,StrategyPanel strategy,int dept){
        super(ui,"队列模式");
        this.dept=dept;this.strategy=strategy;
        TextView station=ui.strong(null,Main.DEPT[dept],14,ui.accent);
        header.addView(station,1);
        refresh();
    }

    private boolean editable(){return !queue.loop && strategy.canEdit();}
    private void store(){strategy.updateQueue(dept,queue);}

    void refresh(){
        if(picker!=null)picker.refreshCatalog();
        if(dragging)return;
        queue=strategy.queue(dept);
        content.removeAllViews();
        footer.removeAllViews();
        for(int i=0;i<queue.rows.size();i++)entryRow(i,queue.rows.get(i));
        Button add=ui.action(ui.row(content),queue.rows.isEmpty()?"新建候选 ＋":"追加候选 ＋",()->choose(-1));
        add.setTextColor(ui.accent);
        ui.press(add,ui.tint,12);
        add.setEnabled(!queue.loop);
        if(queue.loop)add.setAlpha(.45f);
        if(!queue.rows.isEmpty()){
            ui.gap(footer,8);ui.divide(footer,0);
            Switch repeat=ui.toggle(footer,"任务循环",queue.loop);
            repeat.setOnCheckedChangeListener((v,checked)->{
                if(!strategy.canEdit()){refresh();return;}
                queue.loop=checked;
                if(!checked)queue.reset();
                store();
            });
            String hint=queue.loop?"循环中已锁定编辑，关闭后恢复本轮初始次数。":"拖动左侧 ⋮ 排序，次数用完后自动移除。";
            for(Production.Entry e:queue.rows)if(e.total==0){
                hint="无限次数会一直执行该项，后面的项目将等待。";break;
            }
            ui.label(footer,hint,12,ui.muted);
        }
    }

    private void entryRow(int index,Production.Entry e){
        boolean done=e.total>0 && e.left==0;
        LinearLayout row=ui.row(content);
        row.setMinimumHeight(d(64));
        row.setBackground(ui.shape(ui.soft,13));
        if(done)row.setAlpha(.55f);
        TextView handle=ui.strong(null,"⋮",24,ui.muted);
        handle.setGravity(Gravity.CENTER);
        handle.setContentDescription("拖动排序 "+e.name);
        row.addView(handle,d(31),d(62));
        if(!queue.loop)handle.setOnTouchListener(new Move(index,row));
        LinearLayout item=new LinearLayout(app);
        item.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(item,new LinearLayout.LayoutParams(0,-2,1));
        item.setMinimumHeight(d(58));
        boolean ranked=Production.TOP.equals(e.name);
        ItemIcon icon=new ItemIcon(ui);
        icon.bind(dept,ranked?ui.bestRecipe(strategy.prefs,dept):e.name,ranked?"chart":Ui.STATION_ICONS[dept]);
        item.addView(icon,d(36),d(36));
        TextView label=ui.flex(item,ranked?strategy.rankedLabel(dept):e.name,14,ui.ink);
        label.setPadding(d(8),d(8),d(4),d(8));
        ui.press(item,Color.TRANSPARENT,10);
        if(!queue.loop)item.setOnClickListener(v->choose(index));
        TextView qty=ui.strong(null,e.count(),14,queue.loop?ui.muted:ui.accent);
        qty.setGravity(Gravity.CENTER);
        qty.setContentDescription("制造次数 "+e.count());
        ui.press(qty,ui.surface,9);
        row.addView(qty,d(48),d(40));
        if(!queue.loop)qty.setOnClickListener(v->{
            if(!editable())return;
            Production.Queue original=queue;
            Wheels.quantity(ui,e.total,n->{
                if(!editable())return;
                if(queue!=original && !unchanged(original))return;
                Production.Entry target=queue.rows.get(index);
                target.left=target.total=n;
                store();
            });
        });
        ImageView remove=iconButton(row,"trash","删除 "+e.name,ui.danger,()->{
            if(!editable())return;
            queue.rows.remove(index);store();
        });
        if(queue.loop){remove.setEnabled(false);remove.setAlpha(.35f);handle.setAlpha(.35f);}
        ui.gap(content,8);
    }

    private boolean unchanged(Production.Queue original){
        try{if(original.encode().toString().equals(queue.encode().toString()))return true;}
        catch(org.json.JSONException ignored){}
        Toast.makeText(app,"队列已更新，请重新选择",Toast.LENGTH_SHORT).show();
        return false;
    }
    private void choose(int index){
        if(!editable())return;
        Production.Queue original=queue;
        String selected=index<0?null:queue.rows.get(index).name;
        picker=new RecipeSheet(ui,strategy,dept,Collections.singletonList(Production.TOP),selected,name->{
            if(!editable() || !unchanged(original))return;
            if(index<0)queue.rows.add(new Production.Entry(name,1));
            else queue.rows.get(index).name=name;
            store();
            if(index<0)scroll.post(()->scroll.fullScroll(View.FOCUS_DOWN));
        });
        picker.setOnDismissListener(d->picker=null);
        picker.show();
    }

    // Keep the original row under the finger and move its neighbours out of the way.
    private final class Move implements View.OnTouchListener,Runnable {
        final int from;
        final View row;
        int to,initialScroll,step;
        float start,last;
        boolean running;
        Move(int index,View row){from=to=index;this.row=row;}
        @Override public boolean onTouch(View handle,MotionEvent event){
            switch(event.getActionMasked()){
                case MotionEvent.ACTION_DOWN:
                    if(!editable())return false;
                    dragging=running=true;
                    start=last=event.getRawY();
                    initialScroll=scroll.getScrollY();
                    step=content.getChildAt(1).getHeight()+row.getHeight();
                    row.setElevation(d(6));row.setBackground(ui.shape(ui.tint,13));
                    handle.getParent().requestDisallowInterceptTouchEvent(true);
                    row.postOnAnimation(this);
                    return true;
                case MotionEvent.ACTION_MOVE:last=event.getRawY();return true;
                case MotionEvent.ACTION_CANCEL:
                case MotionEvent.ACTION_UP:
                    if(!running)return true;
                    running=false;
                    row.removeCallbacks(this);
                    handle.getParent().requestDisallowInterceptTouchEvent(false);
                    boolean commit=event.getActionMasked()==MotionEvent.ACTION_UP && from!=to;
                    // Replacing children inside ACTION_UP can re-enter ACTION_CANCEL and
                    // corrupt ViewGroup's current touch target. Wait for dispatch to end.
                    root.post(()->{
                        dragging=false;
                        if(!dialog.isShowing())return;
                        if(commit && editable() && unchanged(strategy.queue(dept))){
                            queue.rows.add(to,queue.rows.remove(from));store();
                        }else refresh();
                    });
                    return true;
                default:return true;
            }
        }
        @Override public void run(){
            if(!running || !dialog.isShowing())return;
            int[] pos=new int[2];scroll.getLocationOnScreen(pos);
            if(last<pos[1]+d(24))scroll.scrollBy(0,-d(5));
            if(last>pos[1]+scroll.getHeight()-d(24))scroll.scrollBy(0,d(5));
            float dy=last-start+scroll.getScrollY()-initialScroll;
            int max=queue.rows.size()-1;
            to=Math.max(0,Math.min(max,from+Math.round(dy/step)));
            row.setTranslationY(Math.max(-from*step,Math.min(dy,(max-from)*step)));
            for(int i=0;i<=max;i++)if(i!=from){
                int offset=i>from && i<=to?-step:i<from && i>=to?step:0;
                content.getChildAt(i*2).setTranslationY(offset);
            }
            row.postOnAnimation(this);
        }
    }
}
