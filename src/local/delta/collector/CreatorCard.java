package local.delta.collector;

import android.animation.ValueAnimator;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.view.*;
import android.widget.*;

/** Local artwork only. No network request until an explicit link tap. */
final class CreatorCard {
    private static final Uri SUPPORT=Uri.parse("https://afdian.com/a/Ciallmiu");
    private static final String NAME="Ciallmiu";
    private static Bitmap portrait;
    private final Console ui;
    private final Main app;
    private final int violet;
    private boolean opening;

    CreatorCard(Console ui){
        this.ui=ui;
        app=ui.app;
        violet=ui.dark?0xffc5aeff:0xff6742bf;
    }

    void home(LinearLayout parent){
        LinearLayout card=ui.card(parent);
        GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                ui.delta?new int[]{0xff1a302d,0xff242635}:
                ui.dark?new int[]{0xff222c46,0xff28243e}:new int[]{0xfff5f9ff,0xffeee9ff});
        bg.setCornerRadius(ui.d(ui.radius(18)));
        bg.setStroke(Math.max(1,ui.d(.7f)),ui.dark?0x35bba5ff:0x30684bca);
        card.setBackground(bg);
        card.setPadding(ui.d(16),ui.d(16),ui.d(16),ui.d(13));
        LinearLayout header=ui.row(card);
        FrameLayout badge=new FrameLayout(app);
        header.addView(badge,ui.d(68),ui.d(62));
        ImageView face=new ImageView(app);
        if(portrait==null){
            BitmapFactory.Options opt=new BitmapFactory.Options();
            opt.inSampleSize=4;
            int res=app.getResources().getIdentifier("creator_avatar","drawable",app.getPackageName());
            portrait=BitmapFactory.decodeResource(app.getResources(),res,opt);
        }
        face.setImageBitmap(portrait);
        face.setBackground(ui.shape(0xffeaf4ff,100));
        face.setClipToOutline(true);
        face.setOutlineProvider(new ViewOutlineProvider(){
            public void getOutline(View v,Outline outline){outline.setOval(0,0,v.getWidth(),v.getHeight());}
        });
        face.setPadding(ui.d(4),ui.d(4),ui.d(4),ui.d(4));
        badge.addView(face,new FrameLayout.LayoutParams(ui.d(56),ui.d(56),Gravity.CENTER_VERTICAL));
        ImageView small=heart(badge,10,0xfff18cae);
        ImageView large=heart(badge,15,0xffad83ff);

        LinearLayout intro=ui.column();
        header.addView(intro,new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout line=ui.row(intro);
        TextView name=ui.strong(line,NAME,19,ui.ink);
        name.setPadding(0,0,ui.d(8),0);
        TextView tag=ui.label(line,"开发者",11,violet);
        tag.setBackground(ui.shape(ui.dark?0x336a55cc:0x166045bc,7));
        tag.setPadding(ui.d(7),ui.d(3),ui.d(7),ui.d(3));
        ui.gap(intro,4);
        ui.label(intro,"Ciallo～(∠・ω< )⌒☆",14,ui.accent);

        ui.gap(card,10);
        TextView message=ui.label(card,"如果特勤处助手帮你省了时间，欢迎点个 Star，或者请我喝杯奶茶～感谢每一位干员的支持！",14,ui.ink);
        message.setLineSpacing(ui.d(3),1);
        ui.gap(card,12);
        LinearLayout buttons=ui.row(card);
        boolean stack=app.getResources().getConfiguration().fontScale>1.3f
                || app.getResources().getConfiguration().screenWidthDp<340;
        if(stack)buttons.setOrientation(LinearLayout.VERTICAL);
        Button git=ui.action(buttons,"GitHub",app.updates::project);
        Button support=ui.action(buttons,"为我发电",()->celebrate(face,small,large));
        style(git,"github",ui.accent,ui.dark?0x443e6197:0xbaffffff,stack);
        style(support,"heart",Color.WHITE,0xff7550d6,stack);
        support.setContentDescription("为我发电，打开爱发电主页");
    }

    private void style(Button b,String icon,int ink,int fill,boolean stack){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(stack?-1:0,-2,stack?0:1);
        lp.setMargins(ui.d(3),ui.d(3),ui.d(3),ui.d(3));
        b.setLayoutParams(lp);
        b.setMinimumHeight(ui.d(46));
        b.setTextColor(ink);
        b.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        ui.press(b,fill,13);
        // Put icon and label in a centered inline group, including at larger text sizes.
        android.text.SpannableString text=new android.text.SpannableString("  "+b.getText());
        text.setSpan(new android.text.style.ImageSpan(ui.icon(icon,17,ink),
                android.text.style.ImageSpan.ALIGN_CENTER),0,1,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        b.setText(text);
        b.setGravity(Gravity.CENTER);
    }

    void footer(LinearLayout parent){
        TextView link=ui.label(parent,"喜欢收益榜？请作者喝杯奶茶吧  ↗",13,violet);
        link.setGravity(Gravity.CENTER);
        link.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));
        link.setMinimumHeight(ui.d(48));
        ui.press(link,Color.TRANSPARENT,12);
        link.setOnClickListener(v->open());
        ui.gap(parent,10);
    }

    private ImageView heart(FrameLayout badge,int size,int color){
        ImageView v=new ImageView(app);
        v.setImageDrawable(ui.icon("heart",size,color));
        v.setAlpha(0f);
        badge.addView(v,new FrameLayout.LayoutParams(ui.d(size),ui.d(size),Gravity.TOP|Gravity.END));
        return v;
    }

    private void celebrate(View face,View small,View large){
        if(opening)return;
        if(!ValueAnimator.areAnimatorsEnabled()){open();return;}
        opening=true;
        ValueAnimator pulse=ValueAnimator.ofFloat(0f,1f);
        pulse.setDuration(390);
        pulse.setInterpolator(null);
        pulse.addUpdateListener(a->{
            float t=a.getAnimatedFraction();
            float bounce=(float)Math.sin(t*Math.PI);
            face.setTranslationY(-ui.d(3)*bounce);
            face.setRotation(-7*bounce);
            large.setAlpha(bounce);
            large.setTranslationY(ui.d(18)*(1-t));
            small.setAlpha(bounce);
            small.setTranslationX(-ui.d(13)*t);
            small.setTranslationY(ui.d(10)*(1-t));
        });
        pulse.addListener(new android.animation.AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(android.animation.Animator a){
                opening=false;
                if(face.isShown() && face.hasWindowFocus() && !app.isFinishing() && !app.isDestroyed())open();
            }
        });
        pulse.start();
    }

    void open(){
        try{
            app.startActivity(new Intent(Intent.ACTION_VIEW,SUPPORT).addCategory(Intent.CATEGORY_BROWSABLE));
        }catch(ActivityNotFoundException | SecurityException unavailable){
            try{
                app.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("爱发电",SUPPORT.toString()));
                Toast.makeText(app,"无法打开浏览器，爱发电网址已复制",Toast.LENGTH_SHORT).show();
            }catch(RuntimeException error){Toast.makeText(app,SUPPORT.toString(),Toast.LENGTH_LONG).show();}
        }
    }
}
