package local.delta.collector;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.*;

final class Console extends Ui {
    final LinearLayout root, body, nav, taskHead, content, taskPage;
    private final LinearLayout[] pages=new LinearLayout[4];
    private final TabStage layers;
    private LinearLayout overlay;
    private final ArrayList<Account> accounts=new ArrayList<>();
    private final Map<String,TextView> dots=new LinkedHashMap<>();
    final Button[] tabs=new Button[4];
    TextView session, history;
    FrameLayout idle;
    Button run, quick;
    LinearLayout planRow;
    TextView planMode,planHint,planDetail;
    Button planButton;
    boolean showingOutput;
    final RunLog runLog;
    LinearLayout footer, overview, strategyHost, logHost, settingsGroup;
    final Button[] sections=new Button[3];
    int section;
    final HomePanel home;


    int active, marketLevel=2, marketDept;
    ProfitPlan snapshot;
    String marketError="";
    private MarketGate.Cooldown cooldown;
    private TextView cooldownHint;
    boolean loading;
    long fetched;
    final android.os.Handler timer=new android.os.Handler(android.os.Looper.getMainLooper());
    final Runnable tick=new Runnable(){public void run(){refresh();timer.postDelayed(this,1000);}};
    Console(Main app){
        super(app);
        runLog=new RunLog(app.profileFile("run_log"));
        root=column();
        app.setContentView(root);
        layers=new TabStage(app);
        root.addView(layers,new LinearLayout.LayoutParams(-1,0,1));
        taskPage=column();
        for(int i=0;i<pages.length;i++){
            ScrollView scroll=new ScrollView(app);
            if(i==1)taskPage.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
            View page=i==1?taskPage:scroll;
            page.setVisibility(View.INVISIBLE);
            layers.addView(page,-1,-1);
            pages[i]=sheet(scroll);
        }
        body=pages[1];
        overlay=pages[0];
        taskHead=column();
        body.addView(taskHead);
        content=column();
        footer=column();
        footer.setPadding(d(16),0,d(16),d(6));
        taskPage.addView(footer,-1,-2);
        nav=row(root);
        nav.setPadding(d(6),d(3),d(6),d(3));
        home=new HomePanel(app,this);

        if(prefs.contains("history"))prefs.edit().remove("history").apply();
    }

    private LinearLayout sheet(ScrollView scroll){
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout container=column();
        container.setPadding(d(16),d(12),d(16),d(12));
        scroll.addView(container);
        return container;
    }
    void buildTaskPanels(){
        if(content.getParent()==null)body.addView(content);
        root.setBackgroundColor(bg);
        nav.setBackgroundColor(surface);
        footer.setBackgroundColor(surface);
        String[] names={"首页","任务台","收益榜","设置"};
        for(int i=0;i<4;i++){
            final int n=i;
            Button button=action(nav,names[i],()->{if(n==2 || (n==1 && section==1))ensureStrategyPrices();tab(n);});
            tabs[i]=button;
            button.setTextSize(12);
            button.setCompoundDrawablePadding(d(4));
            button.setLayoutParams(new LinearLayout.LayoutParams(0,d(58),1));
            press(button,Color.TRANSPARENT,14);
        }
        LinearLayout header=pageTitle(taskHead,"任务台");
        session=label(header,"",12,muted);
        session.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        session.setMaxWidth(d(205));
        connectionColor=0;
        app.frame.setBackgroundColor(Color.BLACK);
        gap(content,12);
        LinearLayout selectors=segmentGroup(content);
        String[] labels={"制造总览","制造策略","日志"};
        for(int i=0;i<3;i++){
            final int index=i;
            sections[i]=action(selectors,labels[i],()->showSection(index));
        }
        gap(content,12);
        overview=column();content.addView(overview);
        strategyHost=column();content.addView(strategyHost);
        logHost=column();content.addView(logHost);
        accounts.clear();
        rebuildAccounts();
        planRow=row(footer);
        planRow.setMinimumHeight(d(48));
        LinearLayout summary=column();
        summary.setPadding(0,d(5),d(4),d(5));
        planRow.addView(summary,new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout headline=row(summary);
        planMode=strong(headline,"",14,ink);
        planHint=flex(headline,"",12,muted);
        planHint.setPadding(d(6),0,0,0);
        planDetail=label(summary,"",12,muted);
        planDetail.setPadding(0,d(3),0,0);
        planDetail.setFontFeatureSettings("'tnum' 1");
        planDetail.setTextLocale(Locale.SIMPLIFIED_CHINESE);
        planDetail.setTextDirection(View.TEXT_DIRECTION_LTR);
        planButton=compact(planRow,"任务计划",()->new PlanPanel(this).show());
        planButton.setCompoundDrawables(null,null,icon("up",14,accent),null);
        planButton.setCompoundDrawablePadding(d(4));
        LinearLayout commands=row(footer);
        run=action(commands,"开始任务",app::startFromConsole);
        run.setTextSize(16);
        run.setTypeface(null,Typeface.BOLD);
        quick=action(commands,"更多选项",this::quickOptions);
        quick.setTextColor(accent);
        press(quick,tint,14);
        LinearLayout.LayoutParams mainSize=new LinearLayout.LayoutParams(0,d(48),1.65f);
        mainSize.rightMargin=d(10);
        run.setLayoutParams(mainSize);
        quick.setLayoutParams(new LinearLayout.LayoutParams(0,d(48),1));
        renderSection(section);
    }
    void showSection(int index){
        if(index==1)ensureStrategyPrices();
        renderSection(index);
    }
    private void renderSection(int index){
        section=index;
        rebuildAccounts();
        dots.clear();
        overview.setVisibility(index==0?View.VISIBLE:View.GONE);
        strategyHost.setVisibility(index==1?View.VISIBLE:View.GONE);
        logHost.setVisibility(index==2?View.VISIBLE:View.GONE);
        for(int i=0;i<sections.length;i++)segment(sections[i],i==index);
        if(index==0)refreshStations();
        if(index==1)showStrategies();
        if(index==2)showLogs();
        if(app.status!=null)app.status.setVisibility(index==2?View.GONE:View.VISIBLE);
    }
    void showLogs(){
        logHost.removeAllViews();history=null;
        app.feedback.header(logHost);
        dots.clear();
        if(!showingOutput){
            history=label(logHost,"",14,ink);
            history.setBackground(shape(surface,16));
            history.setPadding(d(15),d(14),d(15),d(14));
            history.setLineSpacing(d(2),1);
            history.setTextIsSelectable(true);
            renderHistory();return;
        }
        for(Account account:accounts){
            LinearLayout switches=row(logHost);
            switches.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
            TextView name=account.heading(switches);
            if(name!=null)name.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
            outputLog(switches,account.prefs,account.id);
        }
    }
    private void outputLog(LinearLayout switches,SharedPreferences prefs,String profile){
        Button clear=compact(switches,"清空产出日志",()->new AlertDialog.Builder(app)
            .setTitle(accounts.size()>1?"清空"+Profiles.label(app,profile)+"的产出日志？":"清空产出日志？").setMessage("将删除四个制造站的全部产出统计。队列进度会保留。")
            .setNegativeButton("取消",null).setPositiveButton("清空",(dialog,id)->{
                Production.clear(prefs);showLogs();
            }).show());
        clear.setTextColor(danger);press(clear,Color.TRANSPARENT,12);
        org.json.JSONObject data=Production.counts(prefs);
        org.json.JSONObject quantities=Production.quantities(prefs);
        LinearLayout summary=row(card(logHost));
        leading(flex(summary,"预收入合计",15,ink),"wallet",17,accent);
        String total=BatchIncome.logTotal(data,quantities);
        int color=total.startsWith("−")?danger:total.startsWith("+")?good:muted;
        strong(summary,total,18,color).setFontFeatureSettings("tnum");
        clear.setEnabled(data.length()!=0);
        if(data.length()==0){
            label(card(logHost),"暂无产出，脚本确认开工后会在这里累计。",14,muted);
            clear.setAlpha(.45f);
        }
        for(int i=0;i<4;i++){
            org.json.JSONObject station=data.optJSONObject(String.valueOf(i));
            if(station==null || station.length()==0)continue;
            org.json.JSONObject amounts=quantities.optJSONObject(String.valueOf(i));
            LinearLayout group=card(logHost);
            stationName(group,i);
            ArrayList<String> keys=new ArrayList<>();
            station.keys().forEachRemaining(keys::add);
            Collections.sort(keys);
            for(String name:keys){
                divide(group,0);
                LinearLayout line=row(group);line.setMinimumHeight(d(52));
                ItemIcon image=new ItemIcon(this);image.bind(i,name,STATION_ICONS[i]);
                line.addView(image,d(34),d(34));
                long starts=station.optLong(name);
                LinearLayout product=column();
                product.setPadding(d(10),d(7),d(8),d(7));
                line.addView(product,new LinearLayout.LayoutParams(0,-2,1));
                label(product,name,14,ink);
                String estimate=Production.estimate(amounts,name,starts);
                if(!estimate.isEmpty())label(product,estimate,12,muted);
                strong(line,starts+" 次",15,accent);
            }
        }
    }
    void productionChanged(){
        if(app.isDestroyed())return;
        refreshStrategy();
        if(section==2 && showingOutput)showLogs();
    }
    void clearRunLog(){
        runLog.reset();
        if(history!=null && section==2)renderHistory();
    }
    private void renderHistory(){
        if(accounts.size()<2){
            history.setText(runLog.styled(muted,danger,warning));
            return;
        }
        ProfileHistory merged=new ProfileHistory(stamp(System.currentTimeMillis()).substring(0,5));
        for(Account account:accounts){
            String id=account.id;
            String text=id.equals(app.profileId())?runLog.text():
                    app.getSharedPreferences(ProfileQueue.file("run_log",id),0).getString("lastRun","");
            merged.add(Profiles.label(app,id),text);
        }
        history.setText(RunLog.styled(merged.text(),muted,danger,warning));
    }
    private void forAccount(Runnable action){
        List<String> ids=Profiles.visible(app);
        if(ids.size()==1){action.run();return;}
        String[] names=new String[ids.size()];
        for(int i=0;i<names.length;i++)names[i]=Profiles.label(app,ids.get(i));
        new AlertDialog.Builder(app).setTitle("选择游戏入口").setItems(names,(d,i)->
                app.withProfile(ids.get(i),action)).setNegativeButton("取消",null).show();
    }
    private void chooseFlowTest(){forAccount(()->app.desk.flowTime());}
    private void flowTime(){
        new AlertDialog.Builder(app)
                    .setTitle("选择流程测试开始时间")
                    .setItems(new String[]{"1 分钟后","2 分钟后","5 分钟后","10 分钟后","30 分钟后"},
                        (dialog,index)->app.scheduleFlowTest(new int[]{1,2,5,10,30}[index]))
                    .setNegativeButton("取消",null).show();
    }
    void quickOptions(){
        Dialog dialog=new Dialog(app);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel=column();panel.setPadding(d(18),d(16),d(18),d(14));panel.setBackground(shape(surface,16));
        label(panel,"更多选项",20,ink).setTypeface(null,Typeface.BOLD);gap(panel,10);
        LinearLayout first=new LinearLayout(app);panel.addView(first);
        action(first,"流程测试",()->{dialog.dismiss();chooseFlowTest();});
        action(first,"重置配方",()->{dialog.dismiss();ManualRecipePanel.reset(this);});
        LinearLayout second=new LinearLayout(app);panel.addView(second);
        action(second,"二级密码",()->{dialog.dismiss();forAccount(()->GameSecret.show(app.desk));});
        action(second,"登号时间",()->{dialog.dismiss();forAccount(()->app.desk.scheduleSettings());});
        LinearLayout stopRow=new LinearLayout(app);panel.addView(stopRow);
        action(stopRow,app.nativeMode()?"关闭原生屏游戏":"关闭虚拟屏并停止游戏",()->{dialog.dismiss();app.closeGameNow();}).setTextColor(danger);
        Switch mute=toggle(panel,"静音",app.devicePrefs().getBoolean(RoundAudio.KEY,true));
        SpannableString caption=new SpannableString("静音　上号时静音，结束后保持静音");
        caption.setSpan(new android.text.style.RelativeSizeSpan(12f/14f),3,caption.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        caption.setSpan(new android.text.style.ForegroundColorSpan(muted),3,caption.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        mute.setText(caption);
        mute.setOnCheckedChangeListener((v,on)->{
            app.devicePrefs().edit().putBoolean(RoundAudio.KEY,on).apply();
            app.refreshGameAudio();
        });
        label(panel,"无法单独静音游戏时，全部媒体都会保持静音。需要声音时请手动恢复。",12,muted);
        Switch tidy=toggle(panel,"上号自动整理仓库",app.devicePrefs().getBoolean(WarehouseSort.KEY,false));
        label(panel,"所有账号共用。普通任务上号后整理一次，轮末再读余额。同步四站和流程测试不整理。",12,muted);
        tidy.setOnCheckedChangeListener((v,on)->app.devicePrefs().edit().putBoolean(WarehouseSort.KEY,on).apply());
        Switch lock=toggle(panel,"任务结束后自动锁屏",app.devicePrefs().getBoolean(RoundLockPolicy.KEY,false));
        label(panel,"每轮收菜成功后锁屏。定时上线前手机已亮屏解锁，或执行中操作了助手时跳过。",12,muted);
        lock.setOnCheckedChangeListener((v,on)->app.devicePrefs().edit().putBoolean(RoundLockPolicy.KEY,on).apply());
        ScrollView options=new ScrollView(app);
        options.addView(panel);
        dialog.setContentView(options);Window window=dialog.getWindow();
        window.setBackgroundDrawableResource(android.R.color.transparent);window.setGravity(Gravity.BOTTOM);
        dialog.show();window.setLayout(-1,-2);
    }


    private void previewCover(){
        idle=new FrameLayout(app);
        TextView open=strong(null,"打开游戏",15,0xff182640);
        open.setGravity(Gravity.CENTER);
        open.setCompoundDrawables(icon("play",15,0xff182640),null,null,null);
        open.setCompoundDrawablePadding(d(7));
        open.setPadding(d(19),0,d(19),0);
        press(open,0xf5ffffff,24);
        FrameLayout.LayoutParams size=new FrameLayout.LayoutParams(-2,d(44),Gravity.CENTER);
        idle.addView(open,size);
        app.frame.addView(idle,-1,-1);
        idle.setOnClickListener(v->{if((!app.live || app.nativeMode()) && !app.busy && !app.taskActive())app.open();});
        idle.setBackground(new Landscape(delta,dark,true));
        app.frame.setOutlineProvider(new ViewOutlineProvider(){
            public void getOutline(View v,Outline o){
                o.setRoundRect(0,0,v.getWidth(),v.getHeight(),d(radius(17)));
            }
        });
        app.frame.setClipToOutline(true);
    }
    void finish(){
        previewCover();
        tab(0);
        tick.run();
    }
    void changeTheme(){
        applyPalette();
        int scrollY=((ScrollView)overlay.getParent()).getScrollY();
        nav.removeAllViews();footer.removeAllViews();taskHead.removeAllViews();
        content.removeAllViews();
        app.frame.removeView(idle);
        history=null;
        buildTaskPanels();
        previewCover();
        app.status.setTextColor(muted);
        tab(active);
        refresh();
        ((ScrollView)overlay.getParent()).post(()->((ScrollView)overlay.getParent()).scrollTo(0,scrollY));
    }
    void displayChoices(LinearLayout parent){
        String[] labels={"虚拟屏运行","原生屏运行"};
        LinearLayout group=row(parent);
        for(int i=0;i<labels.length;i++){
            final boolean nativeScreen=i==1;
            Button b=action(group,labels[i],()->{
                if(nativeScreen!=app.nativeMode() && app.changeMode(nativeScreen))tab(active);
            });
            boolean selected=app.nativeMode()==nativeScreen;
            press(b,selected?accent:soft,12);
            b.setTextColor(selected?onAccent:ink);
            b.setSelected(selected);
            b.setTextSize(13);
            b.setTypeface(null,selected?Typeface.BOLD:Typeface.NORMAL);
            b.setSingleLine(false);
            b.setMaxLines(2);
            b.setGravity(Gravity.CENTER);
            b.setContentDescription(labels[i]);
            b.setMinHeight(d(42));
            b.setPadding(d(3),d(7),d(3),d(7));
            LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(0,-2,0.84f);
            params.setMarginEnd(d(6));b.setLayoutParams(params);
        }
        TextView description=flex(group,app.nativeMode()?"占用手机前台":"可实现后台运行",12,muted);
        // Pass the width previously reserved for the Beta suffix to the description.
        ((LinearLayout.LayoutParams)description.getLayoutParams()).weight=1.48f;
        description.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        description.setTextAlignment(View.TEXT_ALIGNMENT_GRAVITY);
    }
    private void chooseTheme(){
        Dialog dialog=new Dialog(app);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel=column();
        panel.setPadding(d(20),d(20),d(20),d(20));
        panel.setBackground(shape(surface,22));
        strong(panel,"外观主题",21,ink);
        gap(panel,14);
        for(int i=0;i<THEMES.length;i++){
            final int index=i;
            LinearLayout item=row(panel);
            press(item,theme==i?tint:Color.TRANSPARENT,14);
            item.setPadding(d(10),d(9),d(12),d(9));
            View swatch=new View(app);
            if(i==0){
                GradientDrawable half=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                        new int[]{0xffdee8ff,0xffdee8ff,0xff1c2541,0xff1c2541});
                half.setCornerRadius(d(9));
                swatch.setBackground(half);
            }else{
                swatch.setBackground(new Landscape(i==3,i!=1,false));
                swatch.setOutlineProvider(new ViewOutlineProvider(){
                    public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),d(9));}
                });
                swatch.setClipToOutline(true);
            }
            item.addView(swatch,d(88),d(42));
            TextView name=flex(item,THEMES[i],16,theme==i?accent:ink);
            name.setPadding(d(14),0,0,0);
            if(i==theme)name.setTypeface(null,Typeface.BOLD);
            RadioButton mark=new RadioButton(app);
            mark.setChecked(i==theme);
            mark.setClickable(false);
            mark.setFocusable(false);
            mark.setButtonTintList(android.content.res.ColorStateList.valueOf(i==theme?accent:muted));
            item.addView(mark);
            item.setSelected(theme==i);
            item.setOnClickListener(v->{
                dialog.dismiss();
                if(index==theme)return;
                app.devicePrefs().edit().putInt("appearance",index).apply();
                changeTheme();
            });
        }
        dialog.setContentView(panel);
        Window window=dialog.getWindow();
        window.setBackgroundDrawableResource(android.R.color.transparent);
        window.setGravity(Gravity.BOTTOM);
        dialog.show();
        window.setLayout(-1,-2);
    }
    private void group(String name){
        TextView title=strong(overlay,name,13,muted);
        title.setPadding(d(4),d(2),0,d(8));
        settingsGroup=card(overlay);
        settingsGroup.setPadding(d(14),d(3),d(14),d(3));
    }
    private void option(String symbol,String name,String desc,Runnable click){
        if(settingsGroup.getChildCount()>0)divide(settingsGroup,42);
        LinearLayout item=row(settingsGroup);
        item.setPadding(0,d(10),0,d(10));
        item.setMinimumHeight(d(54));
        press(item,Color.TRANSPARENT,10);
        ImageView icon=symbol(item,symbol,accent,32);
        icon.setPadding(d(7),d(7),d(7),d(7));
        icon.setBackground(shape(tint,10));
        LinearLayout texts=column();
        texts.setPadding(d(11),0,d(8),0);
        item.addView(texts,new LinearLayout.LayoutParams(0,-2,1));
        label(texts,name,16,ink);
        if(!desc.isEmpty()){
            gap(texts,2);
            label(texts,desc,12,muted);
        }
        if(click!=null){
            symbol(item,"right",muted,15);
            item.setOnClickListener(v->click.run());
        }
    }
    void tab(int n){
        if(Diagnostics.enabled())Diagnostics.event("ui.tab="+n);
        cooldownHint=null;
        boolean enteringHome=n==0 && active!=0;
        active=n;
        if(enteringHome)app.catalog.refresh(false);
        app.updatePreviewTarget();
        String[] icons={"home","task","chart","settings"};
        for(int i=0;i<4;i++){
            int color=i==n?accent:muted;
            tabs[i].setTextColor(color);
            tabs[i].setSelected(i==n);
            tabs[i].setTypeface(null,i==n?Typeface.BOLD:Typeface.NORMAL);
            tabs[i].setCompoundDrawables(null,icon(icons[i],22,color),null,null);
        }
        layers.show(n);
        refreshRunControl();
        if(n!=1){
            overlay=pages[n];
            overlay.removeAllViews();
            ((ScrollView)overlay.getParent()).scrollTo(0,0);
        }
        if(n==0)home.show(overlay);
        if(n==1)renderSection(section);
        if(n==2)market();
        if(n==3){
            pageTitle(overlay,"设置");
            group("偏好设置");
            option("phone","安卓控制器","",null);
            displayChoices(settingsGroup);
            gap(settingsGroup,10);
            option("palette","外观主题",THEMES[theme],this::chooseTheme);
            option("phone","游戏启动入口",prefs.getString("entryLabel","选择已安装的游戏"),()->{app.chooseApp();});
            option("sliders","制造策略","四站配方、队列模式与补料预算",()->{tab(1);showSection(1);});
            option("clock","登号时间","上线时间与收菜后的游戏关闭时间",()->forAccount(()->app.desk.scheduleSettings()));
            group("工具与通知");
            option("lock","二级密码","补齐材料时自动填写游戏二级密码",()->forAccount(()->GameSecret.show(app.desk)));
            option("play","流程测试","模拟定时自动上号，确认进入特勤处后，前往仓库读取哈夫币余额，再返回大厅。",this::chooseFlowTest);

            option("bell","消息推送",(app.devicePrefs().getBoolean("localAlerts",true)?"本机通知已开启":"本机通知已关闭")+" · 已启用 "+PushStore.count(app)+" 个推送渠道",this::alerts);
            option("plus","手动添加配方","按制造站添加，所有账号共用",()->new ManualRecipePanel(this).show());
            option("refresh","重置配方","恢复所有账号的配方目录，清除排除记录、手动配方及对应的制造目标和队列项",()->ManualRecipePanel.reset(this));
            group("帮助与关于");
            option("book","使用指南","快速上手与安全说明",app::reviewGuide);
            final String qqGroup=FeedbackPanel.GROUP;
            option("copy","更新与反馈QQ群","群号："+qqGroup,()->{
                try{
                    android.content.ClipboardManager clipboard=app.getSystemService(android.content.ClipboardManager.class);
                    if(clipboard==null)throw new IllegalStateException();
                    clipboard.setPrimaryClip(ClipData.newPlainText("QQ群号",qqGroup));
                    Toast.makeText(app,"已复制到剪贴板",Toast.LENGTH_SHORT).show();
                }catch(RuntimeException unavailable){
                    Toast.makeText(app,"无法复制，请手动输入群号 "+qqGroup,Toast.LENGTH_LONG).show();
                }
            });
            option("info","关于","特勤处助手 "+versionLabel(),()->new AlertDialog.Builder(app).setTitle("关于特勤处助手")
                    .setNegativeButton("资源更新",(dialog,which)->new ResourcePanel(this).show())
                    .setNeutralButton("爱发电",(dialog,which)->new CreatorCard(this).open()).setMessage("应用版本　"+versionLabel()+"\n资源版本　"+app.recognition.status().state.active.displayVersion()+"\n\n作者 Ciallmiu · 免费开源\n\n安卓运行层改编自 MaaFwApp。配方目录与 OCR 模型来自 MaaDeltaForce v1.0.3（MIT）。使用 Shizuku API、libsu 与 ONNX Runtime。行情来源为 moligod。").setPositiveButton("关闭",null).show());
            new CreatorCard(this).home(overlay);
            gap(overlay,12);
        }
    }
    void alerts(){
        Panel panel=new Panel(this,"消息推送");
        LinearLayout form=panel.content;
        SharedPreferences device=app.devicePrefs();
        LinearLayout title=row(form);
        TextView name=flex(title,"本机通知",17,ink);
        name.setTypeface(null,Typeface.BOLD);
        leading(name,"bell",19,accent);
        Switch master=toggle(title,"",device.getBoolean("localAlerts",true));
        master.setLayoutParams(new LinearLayout.LayoutParams(-2,d(44)));
        master.setContentDescription("本机通知");
        label(form,"选择在这台设备上接收的提醒。关闭后，运行中的任务仍会保留通知栏停止入口。",13,muted);
        Button drawer=action(row(form),"展开推送选项",()->{});
        LinearLayout details=column();
        form.addView(details,-1,-2);
        details.setVisibility(View.GONE);
        HomePermissions.styleDrawer(this,drawer,false);
        drawer.setOnClickListener(v->{
            boolean open=details.getVisibility()!=View.VISIBLE;
            details.setVisibility(open?View.VISIBLE:View.GONE);
            drawer.setText(open?"关闭推送选项":"展开推送选项");
            HomePermissions.styleDrawer(this,drawer,open);
        });
        String[] keys={"start","error","full"},labels={"任务开始时","任务出错时","账号满仓时"};
        for(int i=0;i<keys.length;i++){
            String key="local."+keys[i];
            Switch option=toggle(details,labels[i],device.getBoolean(key,i!=0));
            option.setEnabled(master.isChecked());
            option.setAlpha(master.isChecked()?1f:.45f);
            option.setOnCheckedChangeListener((v,on)->device.edit().putBoolean(key,on).apply());
        }
        master.setOnCheckedChangeListener((v,on)->{
            device.edit().putBoolean("localAlerts",on).apply();
            for(int i=0;i<details.getChildCount();i++){
                details.getChildAt(i).setEnabled(on);
                details.getChildAt(i).setAlpha(on?1f:.45f);
            }
            if(active==3)tab(3);
        });
        gap(form,14);
        divide(form,0);
        gap(form,14);
        strong(form,"外部推送",16,ink);
        gap(form,6);
        label(form,"收菜完成、任务异常或满仓时，发送到已开启的渠道。外部推送独立于本机通知，所有账号共用新配置。",13,muted);
        for(PushChannel channel:PushChannel.values()){
            gap(form,8);
            boolean on=PushStore.enabled(PushStore.source(app,channel),channel);
            Button entry=action(row(form),channel.title+"    ·    "+(on?"已启用":"未启用"),()->{
                panel.dialog.dismiss();
                editPush(channel);
            });
            if(on){entry.setTextColor(accent);press(entry,tint,12);}
        }
        panel.show();
    }
    private void editPush(PushChannel channel){
        Panel panel=new Panel(this,channel.title);
        panel.dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout form=panel.content;
        SharedPreferences settings=PushStore.source(app,channel);
        Switch enabled=toggle(form,"启用此渠道",PushStore.enabled(settings,channel));
        label(form,channel.help,13,muted);
        if(channel==PushChannel.AUTO && PushStore.scoped(app))
            label(form,"当前显示此账号的旧地址。保存后，所有账号共用本页地址和开关，其他旧地址停用。",13,ink);
        String[] saved;
        try{saved=PushStore.read(settings,channel);}
        catch(Exception error){
            label(form,"无法解密，请重新填写。关闭并清空保存将删除原配置。",13,ink);
            saved=new String[channel.fields.length];
        }
        EditText[] fields=new EditText[channel.fields.length];
        for(int i=0;i<fields.length;i++){
            gap(form,10);
            label(form,channel.fields[i],12,muted);
            EditText field=fields[i]=new EditText(app);
            field.setSingleLine(true);
            field.setSaveEnabled(false);
            field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
            boolean secret=channel!=PushChannel.EMAIL || i==2;
            field.setInputType(InputType.TYPE_CLASS_TEXT|(secret?InputType.TYPE_TEXT_VARIATION_PASSWORD:InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));
            field.setText(saved[i]);
            field.setTextSize(14);
            field.setTextColor(ink);
            field.setBackground(shape(soft,12));
            field.setPadding(d(12),0,d(12),0);
            form.addView(field,-1,d(46));
        }
        gap(form,12);
        // Changing the destination must never forward a saved credential to a new server.
        if(channel==PushChannel.EMAIL || channel==PushChannel.NTFY || channel==PushChannel.BARK){
            int credential=channel==PushChannel.EMAIL?2:1;
            fields[0].addTextChangedListener(new TextWatcher(){
                public void beforeTextChanged(CharSequence s,int start,int count,int after){}
                public void onTextChanged(CharSequence s,int start,int before,int count){}
                public void afterTextChanged(Editable s){fields[credential].setText("");}
            });
            label(form,"修改服务器地址后需重新输入凭据。",12,muted);
        }
        Button test=action(row(form),"发送测试通知",()->{});
        test.setTextColor(accent);
        press(test,tint,12);
        gap(form,6);
        label(form,"测试会立即向填写的渠道发送一条消息，不保存配置。关闭并清空全部字段后保存可删除配置。",12,muted);
        gap(panel.footer,12);
        LinearLayout buttons=row(panel.footer);
        action(buttons,"返回",()->{panel.dialog.dismiss();alerts();});
        panel.primary(action(buttons,"保存",()->{
            String[] values=pushValues(channel,fields,!enabled.isChecked());
            if(values==null)return;
            try{PushStore.save(PushStore.device(app),channel,values.length==0?null:values,enabled.isChecked());}
            catch(Exception error){
                Toast.makeText(app,"无法加密保存，请检查系统密钥库",Toast.LENGTH_LONG).show();
                return;
            }
            panel.dialog.dismiss();
            tab(3);
            alerts();
        }));
        test.setOnClickListener(v->{
            String[] values=pushValues(channel,fields,false);
            if(values==null)return;
            test.setEnabled(false);
            test.setText("发送中…");
            channel.dispatch(values,Webhook.TEST,ok->app.runOnUiThread(()->{
                if(app.desk!=this || app.isDestroyed())return;
                test.setEnabled(true);
                test.setText("发送测试通知");
                Toast.makeText(app,channel.title+(ok?" 已受理测试消息":" 未确认送达，请检查网络与配置"),Toast.LENGTH_LONG).show();
            }));
        });
        panel.show();
    }
    private String[] pushValues(PushChannel channel,EditText[] fields,boolean allowClear){
        String[] values=new String[fields.length];
        boolean empty=true;
        for(int i=0;i<fields.length;i++){
            values[i]=fields[i].getText().toString().trim();
            if(!values[i].isEmpty())empty=false;
        }
        if(empty && allowClear)return new String[0];
        int bad=channel.invalid(values);
        if(bad<0)return values;
        fields[bad].setError("请检查"+channel.fields[bad]);
        fields[bad].requestFocus();
        return null;
    }
    void scheduleSettings(){new TimingDialog(this).show();}
    private void marketHeader(){
        LinearLayout top=new LinearLayout(app);
        top.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setMinimumHeight(d(44));
        TextView title=flex(top,"收益榜",26,ink);
        title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        Button refresh=compact(top,loading?"刷新中…":"刷新行情",this::loadMarket);
        refresh.setEnabled(!loading);
        refresh.setMinimumHeight(d(38));
        refresh.getLayoutParams().height=ViewGroup.LayoutParams.WRAP_CONTENT;

        String prefix="数据来源：";
        SpannableString text=new SpannableString(prefix+"moligod.com ↗");
        text.setSpan(new android.text.style.ForegroundColorSpan(accent),prefix.length(),text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        TextView source=label(null,"",11,muted);
        source.setText(text);
        source.setMinimumHeight(d(36));
        source.setGravity(Gravity.CENTER_VERTICAL);
        source.setOnClickListener(v->{
            try{
                app.startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse("https://moligod.com/crafting"))
                        .addCategory(Intent.CATEGORY_BROWSABLE));
            }catch(ActivityNotFoundException | SecurityException error){
                Toast.makeText(app,"无法打开浏览器，请手动访问 moligod.com/crafting",Toast.LENGTH_LONG).show();
            }
        });
        FrameLayout header=new FrameLayout(app){
            @Override protected void onMeasure(int widthSpec,int heightSpec){
                top.measure(widthSpec,MeasureSpec.UNSPECIFIED);
                source.measure(MeasureSpec.UNSPECIFIED,MeasureSpec.UNSPECIFIED);
                int offset=(int)Math.ceil(title.getPaint().measureText(title.getText().toString()))+d(10);
                boolean inline=offset+source.getMeasuredWidth()+d(8)<=title.getMeasuredWidth();
                FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)source.getLayoutParams();
                lp.leftMargin=inline?offset:0;
                lp.topMargin=inline?Math.max(0,(top.getMeasuredHeight()-source.getMeasuredHeight())/2):top.getMeasuredHeight();
                super.onMeasure(widthSpec,heightSpec);
            }
        };
        header.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        header.addView(top,-1,-2);
        header.addView(source,-2,-2);
        overlay.addView(header,-1,-2);
        gap(overlay,12);
    }
    private String versionLabel(){
        try{
            android.content.pm.PackageInfo info=app.getPackageManager().getPackageInfo(app.getPackageName(),0);
            return "v"+info.versionName;
        }catch(android.content.pm.PackageManager.NameNotFoundException ignored){return "";}
    }
    void market(){
        marketHeader();
        LinearLayout departments=segmentGroup(overlay);
        for(int i=0;i<4;i++){
            final int dept=i;
            Button button=action(departments,Main.DEPT[i],()->{marketDept=dept;tab(2);});
            segment(button,i==marketDept);
            button.setTextSize(13);
        }
        gap(overlay,10);
        LinearLayout filter=row(overlay);
        for(int i=1;i<=3;i++){
            final int level=i;
            Button b=compact(filter,"Lv."+i,()->{marketLevel=level;tab(2);});
            b.setTextColor(i==marketLevel?onAccent:muted);
            press(b,i==marketLevel?accent:Color.TRANSPARENT,16);
        }
        if(snapshot!=null){
            TextView time=flex(filter,"更新于 "+stamp(fetched).substring(6),12,muted);
            time.setGravity(Gravity.END);
        }
        gap(overlay,12);
        if(snapshot!=null && !app.market.usable(app.market.peek()))label(overlay,"历史行情，仅供参考",13,warning);
        if(cooldown!=null){
            cooldownHint=label(overlay,"",14,warning);
            cooldownHint.setPadding(0,0,0,d(10));
            refreshCooldown();
        }
        if(!marketError.isEmpty()){
            label(overlay,marketError,14,warning);
            gap(overlay,10);
        }
        if(snapshot==null){
            if(marketError.isEmpty()){
                label(overlay,loading?"正在获取行情…":"暂无行情，请点击刷新行情",14,muted).setGravity(Gravity.CENTER);
            }
            return;
        }
        LinearLayout list=card(overlay);
        LinearLayout header=row(list);
        flex(header,"排名    制造物品",13,muted);
        label(header,"预计净利 / 小时",13,muted);
        gap(list,10);
        int rank=0;
        for(Map.Entry<String,Double> entry:snapshot.ranking(marketDept,marketLevel).entrySet()){
            rank++;
            divide(list,0);
            LinearLayout item=row(list);
            item.setMinimumHeight(d(53));
            TextView number=strong(null,Integer.toString(rank),13,rank<=3?accent:muted);
            number.setGravity(Gravity.CENTER);
            if(rank<=3)number.setBackground(shape(tint,8));
            item.addView(number,d(26),d(26));
            ItemIcon thumbnail=new ItemIcon(this);
            thumbnail.bind(marketDept,entry.getKey(),STATION_ICONS[marketDept]);
            LinearLayout.LayoutParams iconSize=new LinearLayout.LayoutParams(d(36),d(36));
            iconSize.leftMargin=d(8);
            item.addView(thumbnail,iconSize);
            TextView name=flex(item,entry.getKey(),14,ink);
            name.setPadding(d(10),d(7),d(8),d(7));
            TextView profit=strong(item,String.format(Locale.CHINA,"%,.0f",entry.getValue()),15,rank==1?good:ink);
            profit.setFontFeatureSettings("tnum");
        }
        if(rank==0)label(list,"该等级暂无收益数据",14,muted);
    }
    private final class Account {
        final String id;
        final SharedPreferences prefs;
        final StrategyPanel strategy;
        final TextView[] recipes=new TextView[4], clocks=new TextView[4], levels=new TextView[4];
        TextView fundsValue,fundsTime,fundsUnit,fundsNote,overviewTitle;
        LinearLayout strategyView;
        Account(String id){
            this.id=id;
            prefs=Profiles.prefs(app,id);
            strategy=new StrategyPanel(app,Console.this,prefs,id);
        }
        TextView heading(LinearLayout host){
            if(accounts.size()==1)return null;
            TextView title=strong(host,Profiles.label(app,id),13,muted);
            title.setPadding(d(2),d(12),0,d(8));
            title.setCompoundDrawablePadding(d(7));
            dots.put(id,title);
            dot(title);
            return title;
        }
        void dot(TextView title){
            if(title==null)return;
            String note=app.rotationNote(id);
            update(title,Profiles.label(app,id)+(note.isEmpty()?"":" · "+note));
            int color=app.hasWork(id)?good:muted;
            if(Objects.equals(title.getTag(),color))return;
            GradientDrawable dot=shape(color,5);
            dot.setBounds(0,0,d(7),d(7));
            title.setCompoundDrawables(dot,null,null,null);
            title.setTag(color);
        }
        void build(){
            overviewTitle=heading(overview);
            fundsCard(overview);
            for(int row=0;row<2;row++){
                LinearLayout pair=row(overview);
                pair.setGravity(Gravity.TOP);
                for(int k=0;k<2;k++){
                    int i=row*2+k;
                    LinearLayout card=column();
                    card.setPadding(d(13),d(11),d(10),d(11));
                    press(card,surface,16);
                    LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(0,-1,1);
                    size.setMargins(k*d(5),0,(1-k)*d(5),d(10));
                    pair.addView(card,size);
                    stationHeader(card,i);
                    recipes[i]=label(card,"",13,muted);
                    recipes[i].setMaxLines(2);
                    recipes[i].setEllipsize(TextUtils.TruncateAt.END);
                    gap(card,4);
                    clocks[i]=strong(card,"",19,accent);
                    clocks[i].setFontFeatureSettings("tnum");
                    card.setOnClickListener(v->{
                        showSection(1);
                        if(strategyView!=null)strategyView.post(()->((ScrollView)body.getParent()).smoothScrollTo(0,
                                content.getTop()+strategyHost.getTop()+Math.max(0,strategyView.getTop()-d(38))));
                    });
                }
            }
            action(row(overview),"同步四站状态",()->app.withProfile(id,app::syncStations));
        }
        private void fundsCard(LinearLayout parent){
            LinearLayout card=column();
            card.setPadding(d(16),d(10),d(14),d(11));
            card.setBackground(new FundsBackdrop(Console.this));
            card.setClipToOutline(true);
            card.setOutlineProvider(new ViewOutlineProvider(){
                public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),d(radius(18)));}
            });
            if(!dark){
                card.setElevation(d(3));
                card.setOutlineAmbientShadowColor(0x3a1c3266);
                card.setOutlineSpotShadowColor(0x3a1c3266);
            }
            LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1,-2);
            size.bottomMargin=d(10);
            parent.addView(card,size);
            LinearLayout top=row(card);
            TextView caption=flex(top,"您的流动资产为",13,0xd9ffffff);
            leading(caption,"wallet",16,0xd9ffffff);
            caption.setCompoundDrawablePadding(d(6));
            fundsTime=label(top,"",11,0xb3ffffff);
            fundsTime.setFontFeatureSettings("tnum");
            gap(card,4);
            // Amount and its change share one line so the four stations stay on the first screen.
            LinearLayout amount=row(card);
            amount.setGravity(Gravity.BOTTOM);
            fundsValue=strong(amount,"",27,Color.WHITE);
            fundsValue.setFontFeatureSettings("tnum");
            fundsValue.setLetterSpacing(.01f);
            fundsValue.setSingleLine();
            fundsUnit=flex(amount,"",12,0xccffffff);
            fundsUnit.setSingleLine();
            fundsUnit.setEllipsize(TextUtils.TruncateAt.END);
            fundsUnit.setPadding(d(6),0,d(8),d(3));
            fundsNote=label(amount,"",12,0xe6ffffff);
            fundsNote.setFontFeatureSettings("tnum");
            fundsNote.setSingleLine();
            fundsNote.setPadding(d(9),d(4),d(9),d(4));
            fundsNote.setBackground(shape(0x24ffffff,10));
            LinearLayout.LayoutParams chip=(LinearLayout.LayoutParams)fundsNote.getLayoutParams();
            chip.bottomMargin=d(2);
            card.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            fundsValue.setAutoSizeTextTypeUniformWithConfiguration(16,27,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            fundsValue.setMaxWidth(d(145));
            fundsNote.setMaxWidth(d(136));
            fundsNote.setEllipsize(TextUtils.TruncateAt.END);
        }
        private void refreshFunds(String pkg,long now){
            String entry=prefs.getString("entry","");
            HaffBalance value=HaffBalance.latest(prefs,entry,now);
            update(fundsValue,value==null?"— —":value.display);
            fundsValue.setTextColor(value==null?0x99ffffff:Color.WHITE);
            update(fundsUnit,"哈夫币");
            update(fundsTime,value==null?"同步四站时读取":"更新于 "+stamp(value.capturedAt).substring(0,11));
            String income=BatchIncome.display(prefs,pkg,now);
            String label="预净利 "+income;
            if(!label.contentEquals(fundsNote.getText())){
                SpannableString styled=new SpannableString(label);
                if(!income.equals("—")){
                    int color=income.startsWith("−")?0xffffb3b3:0xff8ff5c9;
                    styled.setSpan(new android.text.style.ForegroundColorSpan(color),4,styled.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    styled.setSpan(new android.text.style.StyleSpan(Typeface.BOLD),4,styled.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                fundsNote.setText(styled);
            }
        }
        private void stationHeader(LinearLayout card,int dept){
            LinearLayout header=row(card);
            TextView title=flex(header,Main.DEPT[dept],14,ink);
            title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
            stationIcon(title,dept,true);
            title.setCompoundDrawablePadding(d(4));
            TextView pill=levels[dept]=label(null,"",11,accent);
            pill.setSingleLine();
            pill.setGravity(Gravity.CENTER);
            pill.setPadding(d(7),0,d(4),0);
            pill.setCompoundDrawables(null,null,icon("down",13,accent),null);
            pill.setCompoundDrawablePadding(d(2));
            press(pill,tint,14);
            header.addView(pill,-2,d(26));
            pill.setOnClickListener(v->chooseLevel(dept,pill));
            gap(card,4);
        }
        private void chooseLevel(int dept,View anchor){
            if(!strategy.canEdit())return;
            choiceMenu(anchor,d(132),Arrays.asList("Lv.1","Lv.2","Lv.3"),StationLevel.current(prefs,dept)-1,index->{
                if(!strategy.canEdit())return;
                StationLevel.choose(prefs,configuredPackage(prefs),dept,index+1);
                refreshStations();
                refreshStrategy();
            });
        }
        void refresh(){
            String pkg=configuredPackage(prefs);
            long now=System.currentTimeMillis();
            refreshFunds(pkg,now);
            for(int i=0;i<4;i++){
                StationStatus station=new StationStatus(prefs,pkg,i,now);
                int level=StationLevel.current(prefs,i);
                String caption="Lv."+level;
                update(levels[i],caption);
                levels[i].setContentDescription(Main.DEPT[i]+"等级，"+caption);
                update(recipes[i],station.item);
                clocks[i].setTextColor(station.warning?warning:station.running?accent:muted);
                update(clocks[i],station.status);
            }
        }
    }
    private void rebuildAccounts(){
        List<String> ids=Profiles.visible(app);
        boolean same=ids.size()==accounts.size();
        for(int i=0;same && i<ids.size();i++)same=accounts.get(i).id.equals(ids.get(i));
        if(same)return;
        accounts.clear();dots.clear();overview.removeAllViews();
        for(String id:ids)accounts.add(new Account(id));
        for(Account account:accounts)account.build();
    }
    private void showStrategies(){
        dots.clear();
        strategyHost.removeAllViews();
        for(Account account:accounts){
            account.heading(strategyHost);
            account.strategyView=column();
            strategyHost.addView(account.strategyView,-1,-2);
            account.strategy.show(account.strategyView);
        }
    }
    void ensureStrategyPrices(){
        requestMarket(MarketGate.Trigger.DEMAND);
    }
    String actualRecipe(SharedPreferences prefs,int dept){
        return prefs.getLong("end"+dept,0)>System.currentTimeMillis()
                ?prefs.getString(StationStatus.itemKey(configuredPackage(prefs),dept),""):"";
    }
    static String configuredPackage(SharedPreferences prefs){
        String entry=prefs.getString("entry","");
        int slash=entry.indexOf('/');
        return slash>0?entry.substring(0,slash):prefs.getString("pkg","");
    }
    String bestRecipe(SharedPreferences prefs,int dept){
        int level=StationLevel.current(prefs,dept);
        MarketGate.Snapshot<ProfitPlan> current=app.market.peek();
        if(!app.market.usable(current) || snapshot!=current.value)return "";
        List<String> choices=RecipeAccess.remaining(prefs,configuredPackage(prefs),level,dept,snapshot.ranking(dept,level).keySet());
        return choices.isEmpty()?"":choices.get(0);
    }
    void refreshStrategy(){if(active==1 && section==1 && !app.isDestroyed())showStrategies();}
    private void refreshCooldown(){
        if(cooldownHint==null || cooldown==null)return;
        String hint=app.market.countdown(cooldown);
        if(hint.isEmpty()){
            cooldownHint.setVisibility(View.GONE);
            cooldownHint=null;
            cooldown=null;
        }else update(cooldownHint,hint);
    }
    void loadMarket(){requestMarket(MarketGate.Trigger.MANUAL);}
    private int marketRequest;
    void requestMarket(MarketGate.Trigger trigger){
        MarketGate.Snapshot<ProfitPlan> cached=app.market.peek();
        if(trigger==MarketGate.Trigger.DEMAND && app.market.usable(cached) && snapshot==cached.value)return;
        int request=++marketRequest;
        if(Diagnostics.enabled())Diagnostics.event("market.request "+trigger+" cached="+(cached!=null));
        loading=true;
        if(trigger==MarketGate.Trigger.MANUAL && active==2)tab(2);
        app.market.request(trigger).whenComplete((result,error)->timer.post(()->{
            if(app.desk!=this)return;
            if(app.isDestroyed() || request!=marketRequest)return;
            loading=false;
            Throwable reason=error==null?null:error.getCause()==null?error:error.getCause();
            if(reason==null)Diagnostics.event("market.ready");else Diagnostics.error("market",reason);
            if(Diagnostics.enabled() && reason instanceof MarketGate.HttpFailure)
                Diagnostics.event("market.http="+((MarketGate.HttpFailure)reason).status);
            cooldown=reason instanceof MarketGate.Cooldown?(MarketGate.Cooldown)reason:null;
            marketError=reason==null || cooldown!=null?"":String.valueOf(reason.getMessage());
            if(reason!=null && trigger==MarketGate.Trigger.MANUAL && (cooldown==null || active!=2))
                Toast.makeText(app,reason.getMessage(),Toast.LENGTH_SHORT).show();
            displayMarket();
        }));
    }
    void displayMarket(){
        if(app.isDestroyed())return;
        MarketGate.Snapshot<ProfitPlan> current=app.market.peek();
        if(current!=null && snapshot!=current.value){
            snapshot=current.value;
            fetched=current.fetched;
            for(Account account:accounts)snapshot.cacheNames(account.prefs);
        }
        if(active==2)tab(2);else refreshStrategy();
    }
    static String stamp(long time){return new SimpleDateFormat("MM-dd HH:mm:ss",Locale.CHINA).format(new Date(time));}
    void log(String s){
        Diagnostics.step("task.log",s);
        if(Diagnostics.enabled() && app.taskActive())Diagnostics.event("run "+DebugStore.safeRun(s).trim());
        if(!app.taskActive())return;
        appendLog(s);
    }
    void serviceAdvice(String message){
        if(app.taskActive())log(message);
        else{appendLog(message);runLog.save();}
    }
    void pushFailed(int generation,String channel){
        Diagnostics.event("notification.failed");
        if(generation!=runLog.generation() || app.isDestroyed())return;
        appendLog(channel+" 推送未确认，请检查网络和渠道设置");
        runLog.save();
    }
    private void appendLog(String s){
        String time=stamp(System.currentTimeMillis());
        runLog.add(time,s);
        if(Diagnostics.enabled())Diagnostics.recordLine(time,s);
        if(history!=null && section==2)renderHistory();
    }
    void update(TextView text,String value){if(!value.contentEquals(text.getText()))text.setText(value);}
    int connectionColor;
    void refreshRunControl(){
        boolean activeTask=app.taskActive();
        boolean inTaskTab=active==1;
        // Idle controls belong to the sliding task page. The live controls stay above nav.
        LinearLayout owner=activeTask?root:taskPage;
        if(footer.getParent()!=owner){
            ((ViewGroup)footer.getParent()).removeView(footer);
            owner.addView(footer,activeTask?root.indexOfChild(nav):-1,new LinearLayout.LayoutParams(-1,-2));
        }
        planButton.setVisibility(!activeTask || inTaskTab?View.VISIBLE:View.GONE);

        PatrolState state=app.patrolState();
        update(planMode,app.planLabel());
        update(planHint,state.status);
        planHint.setTextColor(state.alert?warning:activeTask?accent:muted);
        update(planDetail,state.detail.replace(" 上线 · 剩余 ","\u00a0上线  ·  剩余\u00a0"));
        planDetail.setVisibility(state.detail.isEmpty()?View.GONE:View.VISIBLE);
        quick.setVisibility(!activeTask || inTaskTab?View.VISIBLE:View.GONE);
        if(run.getTag()==null || run.isSelected()!=activeTask){
            run.setTag(true);
            run.setSelected(activeTask);
            press(run,activeTask?0xffd83e50:accent,14);
            run.setTextColor(activeTask?Color.WHITE:onAccent);
        }
        update(run,state.button);
        run.setEnabled(activeTask || app.canStartTask());
        planButton.setEnabled(app.canStartTask());
        planButton.setAlpha(planButton.isEnabled()?1f:.55f);
    }
    void refresh(){
        int color=app.nextPass>0?accent:app.live?good:app.busy?warning:muted;
        if(color!=connectionColor){connectionColor=color;GradientDrawable dot=shape(color,5);dot.setBounds(0,0,d(7),d(7));session.setCompoundDrawables(dot,null,null,null);session.setCompoundDrawablePadding(d(6));}
        update(session,app.repeat && app.nextPass>0?"下次上线时间   "+stamp(app.nextPass):app.taskActive() || app.busy?"任务处理中":app.nativeMode()?(app.live?"原生屏已启动":"原生屏未启动"):app.live?"虚拟屏已连接":"虚拟屏未连接");
        refreshRunControl();
        if(active==0)home.refresh();
        if(active==2)refreshCooldown();
        int visibility=app.live && !app.nativeMode()?View.GONE:View.VISIBLE;
        if(idle!=null && idle.getVisibility()!=visibility)idle.setVisibility(visibility);
        if(active==1){
            for(Account account:accounts)account.dot(section==0?account.overviewTitle:dots.get(account.id));
            if(section==0)refreshStations();
        }
    }
    void refreshStations(){
        for(Account account:accounts)account.refresh();
    }
}
