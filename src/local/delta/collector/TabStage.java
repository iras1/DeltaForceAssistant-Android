package local.delta.collector;

import android.animation.*;
import android.content.Context;
import android.view.*;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;

/** Only the two page roots move. Never detach or capture the live preview. */
final class TabStage extends FrameLayout {
    private final PathInterpolator ease=new PathInterpolator(.2f,0f,.12f,1f);
    private ValueAnimator slide;
    private int current=-1;

    TabStage(Context context){super(context);}

    void show(int index){
        if(index==current)return; // A price refresh can redraw the destination mid-slide.
        finishSlide();
        int previous=current;
        current=index;
        View next=getChildAt(index);
        next.setVisibility(VISIBLE);
        if(previous<0)return;
        View old=getChildAt(previous);
        int step=(index>previous?1:-1)*getWidth();
        if(step==0 || !isShown() || !ValueAnimator.areAnimatorsEnabled()){
            old.setVisibility(INVISIBLE);
            return;
        }
        next.setTranslationX(step);
        slide=ValueAnimator.ofFloat(0f,1f);
        slide.setDuration(160);
        slide.setInterpolator(ease);
        slide.addUpdateListener(a->{
            int dx=Math.round(step*(float)a.getAnimatedValue());
            old.setTranslationX(-dx);
            next.setTranslationX(step-dx);
        });
        slide.addListener(new AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(Animator a){
                old.setVisibility(INVISIBLE);
                old.setTranslationX(0);
                next.setTranslationX(0);
                slide=null;
            }
        });
        slide.start();
    }

    private void finishSlide(){if(slide!=null)slide.end();}

    @Override public boolean dispatchTouchEvent(MotionEvent e){
        // A tap on the moving content belongs to neither page. Navigation and Stop
        // sit outside this container and remain available throughout.
        if(slide!=null && e.getActionMasked()==MotionEvent.ACTION_DOWN)return true;
        return super.dispatchTouchEvent(e);
    }

    @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){
        super.onSizeChanged(w,h,oldw,oldh);
        if(w!=oldw)finishSlide();
    }

    @Override protected void onDetachedFromWindow(){
        finishSlide();
        super.onDetachedFromWindow();
    }
}
