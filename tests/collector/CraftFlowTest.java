package local.delta.collector;

import static local.delta.collector.CraftFlow.Move.*;
import static local.delta.collector.Pending.Send.*;
import static local.delta.collector.StartCheck.Button;

/** Simulated inputs only. Neither the Android controller nor any credential API is reachable. */
public final class CraftFlowTest {
    static int checks;
    final int w,side,station;
    final String a="物品甲",b="物品乙";
    Round r;
    CraftFlow f;
    CraftFlowTest(int width,int station){this.w=width;this.station=station;side=w==1280?0:w==1565?58:141;}
    void ok(boolean pass){
        if(!pass)throw new AssertionError("check "+(checks+1)+" @ "+w+"/"+station+" "+(f==null?"":f.log));
        checks++;
    }
    CraftView page(long t,String label){
        boolean overview=label.length()==1;
        String page=overview?"Overview":label;
        String cards=overview?new StringBuilder("IIII").replace(station,station+1,label).toString():"----";
        long[] left={-1,-1,-1,-1};
        if(label.equals("T"))left[station]=43200000;
        Round.Frame frame=new Round.Frame(t,t,page,cards,left,w,side,0);
        boolean back=page.equals("Station");
        CraftView v=new CraftView(new EntryMap.View(frame,page,back?29+side:w/2+576,back?32:85,
            back?Summary.NAMES[station]:""));
        if(f!=null)v.target=f.target();
        return v;
    }
    CraftView recipe(long t,Button button){
        CraftView v=page(t,"Station");
        v.button=button;v.title=f.target();v.units=150;
        if(button==Button.START || button==Button.FILL){v.actionX=w-side-165;v.actionY=662;}
        return v;
    }
    CraftView list(long t,boolean top,String... names){
        CraftView v=page(t,"Station");
        v.top=top;
        for(String name:names)v.rows.add(new CraftView.Row(name,side+160,160+100*v.rows.size(),name.equals(f.target())));
        return v;
    }
    CraftView quote(long t,String label){
        boolean changed=label.startsWith("~");
        CraftView v=page(t,changed?"Requote":"Sheet");
        if(label.startsWith("!"))v.restriction=label.substring(1);
        v.quote=changed?label.substring(1):label;v.quoteX=w/2;v.quoteY=585;
        return v;
    }
    void expect(CraftView one,CraftFlow.Move expected){
        CraftFlow.Move actual=f.step(one.frame.captured,one);
        if(expected!=actual)throw new AssertionError(one.frame.id+" "+one.page+" "+one.quote+" "+one.button+
            " expected "+expected+" got "+actual+" @ "+w+"/"+station+" "+f.log);
        checks++;
    }
    void send(CraftView one,CraftView check,CraftFlow.Move move){
        expect(one,move);
        if(f.usesDecisionFrame())ok(f.useDecision(one));
        else{
            ok(!f.relocate(one.frame.captured,one));
            ok(f.relocate(check.frame.captured,check));
        }
        ok(f.x>=0 && f.y>=0 && f.x<w && f.y<720);
        f.ack(check.frame.captured+1,SENT);
    }
    void init(long cap,String... targets){
        r=new Round(Round.Mode.ONCE,1<<station,null,1<<station);
        ok(r.step(0,page(0,"I").frame)==Round.Action.WAIT);
        f=new CraftFlow(r.idleStation(),new CraftPass.Plan(targets,cap),0);
        send(page(50,"I"),page(80,"I"),OPEN);
        ok(f.x==269+side+258*(station%2) && f.y==260+270*(station/2));
    }
    void fill(long cap,String... targets){
        init(cap,targets);
        send(recipe(150,Button.FILL),recipe(180,Button.FILL),FILL);
    }
    void submit(long t,String label){
        send(quote(t,label),quote(t+50,label),SUBMIT);
    }
    void singleFrame(){
        r=new Round(Round.Mode.ONCE,1<<station,null,1<<station);
        ok(r.step(0,page(0,"I").frame)==Round.Action.WAIT);
        f=new CraftFlow(r.idleStation(),new CraftPass.Plan(new String[]{a},100),0);
        // The frame that offered the idle card opens it.
        expect(page(0,"I"),OPEN);ok(f.usesDecisionFrame());f.ack(1,NOT_SENT);
        CraftView overview=page(50,"I");
        expect(overview,OPEN);ok(f.useDecision(overview));f.ack(51,SENT);
        CraftView top=list(100,false,"丙");
        expect(top,TO_TOP);ok(f.useDecision(top));f.ack(101,SENT);
        expect(list(250,true,"丁"),WAIT);
        CraftView down=list(960,true,"丁");
        expect(down,NEXT_PAGE);ok(f.useDecision(down));f.ack(961,SENT);
        expect(list(1000,false,a),WAIT);
        CraftView row=list(1500,false,"乙",a);
        expect(row,SELECT);ok(f.useDecision(row) && f.y==260);f.ack(1501,SENT);
        CraftView open=recipe(1600,Button.FILL);
        expect(open,FILL);ok(f.useDecision(open));f.ack(1601,SENT);
        CraftView buy=quote(1720,"50");
        expect(buy,SUBMIT);ok(f.usesDecisionFrame() && f.useDecision(buy) && f.x==w/2 && f.y==585);f.ack(1721,SENT);
        fill(100,a);
        expect(quote(700,""),WAIT);expect(quote(900,"65,0"),WAIT);expect(quote(1100,"1,01"),WAIT);
        expect(quote(1300,"101"),CLOSE);
        init(Long.MAX_VALUE,a);
        CraftView need=recipe(150,Button.FILL);
        expect(need,FILL);ok(f.useDecision(need));f.ack(151,SENT);
        CraftView any=quote(700,"465,058");
        expect(any,SUBMIT);ok(f.usesDecisionFrame() && f.useDecision(any) && f.x==w/2 && f.y==585);f.ack(701,SENT);
        expect(quote(1200,"465,058"),WAIT);
        CraftView made=recipe(2400,Button.START);
        expect(made,START);ok(f.useDecision(made) && f.x==w-165-side);f.ack(2401,SENT);
        ok(f.quantity==150);
        init(0,a);
        CraftView start=recipe(160,Button.START);
        expect(start,START);ok(f.usesDecisionFrame() && f.useDecision(start));f.ack(161,NOT_SENT);
    }
    void normal(){
        init(0,a);
        expect(recipe(200,Button.START),START);
        ok(!f.relocate(260,recipe(260,Button.STOP)));
        f.ack(262,NOT_SENT);
        send(recipe(400,Button.START),recipe(440,Button.START),START);
        ok(f.x==w-165-side && f.quantity==150 && !f.started());
        expect(recipe(900,Button.START),WAIT);
        expect(recipe(1440,Button.START),WAIT);
        send(recipe(1441,Button.START),recipe(1470,Button.START),START);
        ok(f.x==w-165-side && f.radius==6);
        send(recipe(5000,Button.STOP),recipe(5040,Button.STOP),BACK);
        ok(f.started() && f.x==29+side);
        expect(recipe(5840,Button.STOP),WAIT);
        expect(page(6700,"T"),DONE);
        ok(f.endAt==43206700 && f.started());
        ok(f.log.stream().filter(s->s.contains("已开始制造")).count()==1);
        r.resume(f.idle,6701,f.outcome,f.endAt);
        ok(r.ends[station]==43206700 && r.receipts[station]==0);
        ok(r.step(6800,page(6800,"T").frame)==Round.Action.DONE);
        ok(r.states[station].contains("已开始制造"));
        init(0,a);
        send(recipe(100,Button.START),recipe(120,Button.START),START);
        send(recipe(160,Button.REMAINING),recipe(210,Button.REMAINING),BACK);
        ok(!f.started());
        expect(page(500,"T"),DONE);
        ok(f.started() && f.endAt==43200500);
        init(0,a);
        send(recipe(120,Button.START),recipe(140,Button.START),START);
        send(recipe(200,Button.STOP),recipe(220,Button.STOP),BACK);
        expect(page(360,"C"),WAIT);expect(page(5359,"?"),WAIT);expect(page(5360,"?"),DONE);
        ok(f.started() && f.endAt==0 && f.outcome.contains("待复查"));
        init(0,a);
        send(recipe(100,Button.START),recipe(140,Button.START),START);
        send(recipe(30100,Button.START),recipe(30120,Button.START),BACK);
        expect(page(30400,"I"),DONE);
        ok(!f.started() && f.outcome.equals("未开工"));
        init(0,a);
        send(recipe(110,Button.STOP),recipe(180,Button.STOP),BACK);
        expect(page(300,"T"),DONE);
        ok(!f.started());
    }
    void choose(){
        init(100,a,b);
        expect(list(120,false,"丙",a),SELECT);
        CraftView moved=list(160,false,a,"丙");
        ok(f.relocate(180,moved) && f.y==160);
        f.ack(210,SENT);
        expect(list(380,false,"丙",a),WAIT);
        expect(recipe(550,Button.LOCKED),WAIT);
        ok(f.target().equals(b) && f.inspectRows());
        send(list(600,false,b,a),list(690,false,b,a),SELECT);
        send(recipe(800,Button.START),recipe(820,Button.START),START);
        init(300,a,b);
        send(list(110,false,"乙"),list(140,false,"乙"),TO_TOP);
        expect(list(480,false,"乙"),WAIT);
        send(list(1040,true,"丙"),list(1080,true,"丙"),NEXT_PAGE);
        expect(list(1400,true,"丙"),WAIT);
        expect(list(1700,false),WAIT);
        expect(list(2580,true,"丙"),WAIT);
        send(list(2581,true,"丙"),list(2610,true,"丙"),NEXT_PAGE);
        expect(list(4200,true,"丙"),WAIT);
        ok(f.target().equals(b));
        send(list(4300,false,b),list(4350,false,b),SELECT);
        init(300,a);
        expect(list(180,true,"丙"),NEXT_PAGE);
        ok(!f.relocate(200,list(200,true,a)));
        f.ack(201,NOT_SENT);
        send(list(260,true,a),list(280,true,a),SELECT);
        expect(list(780,true,a),WAIT);
        send(list(781,true,a),list(820,true,a),SELECT);
        ok(f.x==side+160 && f.radius==4);
    }
    void purchase(){
        fill(180000,a,b);
        send(quote(300,"486，610"),quote(360,"486，610"),CLOSE);
        expect(recipe(950,Button.FILL),WAIT);
        ok(f.target().equals(b));
        ok(java.util.Collections.frequency(f.log,Summary.NAMES[station]+" · "+a+" · 报价 486,610，预算 180,000，已跳过")==1);
        fill(Long.MAX_VALUE,a);
        submit(300,"486610");
        ok(f.log.stream().anyMatch(s->s.contains("报价 486,610，预算不限，等待确认")));
        ok(f.log.stream().noneMatch(s->s.contains("922337")));
        ok(RefillCheck.amount("0")==0 && RefillCheck.amount("1，200")==1200);
        for(String bad:new String[]{"","0元","-1","29.9","36,8","2,000,00","99999999999999999999"})
            ok(RefillCheck.amount(bad)==-1);
        fill(100000,a,b);
        submit(300,"60,000");
        expect(recipe(1000,Button.FILL),WAIT);
        expect(recipe(1799,Button.FILL),WAIT);
        send(recipe(1800,Button.FILL),recipe(1820,Button.FILL),FILL);
        submit(3300,"50,000");
        send(recipe(4100,Button.START),recipe(4150,Button.START),START);
        fill(100000,a,b);
        submit(300,"90000");
        ok(f.log.stream().anyMatch(s->s.contains("报价 90,000，预算 100,000，等待确认")));
        send(quote(1000,"~110000"),quote(1040,"~"),SUBMIT);
        expect(quote(2600,"~"),WAIT);
        send(quote(2641,"~"),quote(2700,"~wrong"),SUBMIT);
        submit(5360,"确定");
        send(recipe(6200,Button.START),recipe(6240,Button.START),START);
        fill(100000,a,b);
        submit(300,"90000");
        send(quote(1000,"~363,867"),quote(1040,"~363,867"),SUBMIT);
        expect(recipe(2900,Button.FILL),WAIT);
        send(recipe(5100,Button.FILL),recipe(5200,Button.FILL),FILL);
        // A changed price was accepted. Finish this recipe, also through repeated changes.
        submit(6000,"110000");
        submit(7000,"~120000");submit(8700,"~125000");
        send(recipe(9500,Button.START),recipe(9600,Button.START),START);ok(f.target().equals(a));
        fill(100000,a,b);
        submit(300,"90000");
        send(quote(6000,"110000"),quote(6200,"110000"),CLOSE);
        expect(recipe(6400,Button.FILL),WAIT);ok(f.target().equals(b));
        fill(100000,a);
        expect(quote(250,"100000"),SUBMIT);
        ok(!f.relocate(790,quote(790,"100001")));f.ack(791,NOT_SENT);
        send(quote(820,"100001"),quote(850,"100001"),CLOSE);
        expect(recipe(1500,Button.FILL),WAIT);
        send(recipe(1700,Button.FILL),recipe(1790,Button.FILL),BACK);
        expect(page(2000,"I"),DONE);ok(f.outcome.contains("预算"));
        for(String allowed:new String[]{"0","确认","确定"}){
            fill(0,a,b);
            submit(300,allowed);
            ok(f.log.stream().anyMatch(s->s.contains("本次补料免费")));
            expect(quote(2100,"~123"),WAIT);
            expect(quote(3000,"~123"),WAIT);
        }
        for(String blocked:new String[]{"!已售罄","!已售空","!暂无售卖","!对局内拾取","1"}){
            fill(0,a,b);
            send(quote(300,blocked),quote(340,blocked),CLOSE);
            expect(recipe(980,Button.FILL),WAIT);ok(f.target().equals(b));
            ok(f.log.stream().anyMatch(s->s.contains("报价 1，预算 0，已跳过"))==blocked.equals("1"));
        }
        fill(0,a,b);
        expect(quote(300,"~5000"),WAIT);
        expect(quote(2100,"~5000"),WAIT);
        expect(quote(2600,""),WAIT);
        expect(quote(6000,"0"),SUBMIT);
        ok(!f.relocate(6020,quote(6020,"!已售罄")));f.ack(6022,NOT_SENT);
        fill(100000,a,b);
        expect(quote(300,"500"),SUBMIT);
        ok(f.relocate(870,quote(870,"500")));f.ack(880,UNKNOWN);
        expect(quote(2479,"500"),WAIT);
        send(quote(2480,"500"),quote(2560,"500"),SUBMIT);
        send(quote(60300,"500"),quote(60350,"500"),CLOSE);
        expect(recipe(60700,Button.FILL),WAIT);
        ok(f.target().equals(b));
        fill(100000,a);
        submit(300,"500");
        send(quote(60300,"500"),quote(60350,"500"),CLOSE);
        send(recipe(60700,Button.START),recipe(60800,Button.START),START);
    }
    void link(){
        fill(100000,a);
        submit(300,"500");
        expect(page(1000,"Wait"),WAIT);
        send(page(2200,"Confirm"),page(2300,"Confirm"),RECONNECT);
        expect(page(4000,"Wait"),WAIT);
        expect(quote(78500,"500"),WAIT);
        expect(quote(79000,"500"),WAIT);
        expect(quote(81499,"500"),WAIT);
        expect(quote(81500,"500"),WAIT);
        send(quote(82451,"500"),quote(82500,"500"),SUBMIT);
        expect(recipe(82800,Button.FILL),WAIT);
        send(recipe(84700,Button.FILL),recipe(84800,Button.FILL),FILL);
        submit(85000,"300");
        init(500,a);
        send(recipe(200,Button.START),recipe(300,Button.START),START);
        expect(page(1400,"Wait"),WAIT);
        expect(recipe(66000,Button.START),WAIT);
        send(recipe(66500,Button.START),recipe(66600,Button.START),START);
        expect(recipe(67600,Button.START),WAIT);
        send(recipe(67601,Button.START),recipe(67620,Button.START),START);
        init(500,a);
        send(recipe(200,Button.START),recipe(300,Button.START),START);
        expect(page(2000,"Wait"),WAIT);
        expect(recipe(46000,Button.STOP),WAIT);
        send(recipe(46500,Button.STOP),recipe(46600,Button.STOP),BACK);
        ok(f.started());
        init(500,a);
        expect(page(2000,"Wait"),WAIT);
        send(page(11000,"Confirm"),page(11200,"Confirm"),RECONNECT);
        expect(page(91999,"Wait"),WAIT);
        expect(page(92000,"Confirm"),INTERRUPTED);ok(f.outcome.equals("连接超时"));
        init(500,a);
        expect(page(600,"Unknown"),WAIT);
        ok(f.step(30600,page(600,"I"))==INTERRUPTED && f.outcome.contains("读取不到") && f.retryable);
        init(500,a);
        expect(page(150,"Reward"),RESCAN);
        init(500,a);
        expect(page(190,"R"),RESCAN);
        init(500,a);
        expect(recipe(150,Button.START),START);
        CraftView diff=recipe(190,Button.START);diff.target=b;
        ok(!f.relocate(191,diff));f.ack(192,NOT_SENT);
        expect(page(230,"Unknown"),WAIT);
        send(recipe(300,Button.START),recipe(350,Button.START),START);
    }
    static final class EditorFake implements PaymentCheck.Editor{
        int writes;boolean active=true;int response=3;
        public boolean configured(){return active;}
        public int fill(){writes++;return response;}
    }
    void pendingPayment(EditorFake editor){
        r=new Round(Round.Mode.ONCE,1<<station,null,1<<station);
        ok(r.step(0,page(0,"I").frame)==Round.Action.WAIT);
        f=new CraftFlow(r.idleStation(),new CraftPass.Plan(new String[]{a},500),0,editor);
        send(page(40,"I"),page(60,"I"),OPEN);
        send(recipe(120,Button.FILL),recipe(150,Button.FILL),FILL);
        submit(270,"100");ok(f.verificationLength()==0);
    }
    CraftView dialog(long t,boolean masked){
        CraftView v=new CraftView(new EntryMap.View(page(t,"Verify").frame,"Verify",w/2+161,575));
        v.target=f.target();v.masked=masked;return v;
    }
    void verification(){
        EditorFake editor=new EditorFake();editor.active=false;
        pendingPayment(editor);
        expect(dialog(1300,false),INTERRUPTED);
        ok(f.retryable && editor.writes==0 && f.outcome.contains("设置游戏二级密码"));
        for(boolean success:new boolean[]{true,false}){
            editor=new EditorFake();
            pendingPayment(editor);
            // One clear dialog is enough. Confirm still waits for the complete mask.
            send(dialog(1180,false),dialog(1240,false),FOCUS_VERIFY);
            ok(f.x==w/2-183 && f.y==335 && editor.writes==1);
            expect(dialog(1400,false),WAIT);expect(dialog(1600,false),WAIT);
            expect(dialog(1800,true),CONFIRM_VERIFY);f.ack(1891,NOT_SENT);
            send(dialog(2160,true),dialog(2220,true),CONFIRM_VERIFY);
            ok(f.x==w/2+161 && f.y==575);
            expect(dialog(2390,true),WAIT);
            CraftView result=page(2640,"VerifyResult");result.verificationPassed=success;result.verificationFailed=!success;
            expect(result,success?WAIT:INTERRUPTED);
            if(success)send(recipe(3000,Button.START),recipe(3150,Button.START),START);
            else ok(f.outcome.contains("验证失败"));
            ok(editor.writes==1);
        }
        editor=new EditorFake();editor.response=0;
        pendingPayment(editor);
        send(dialog(1180,false),dialog(1240,false),FOCUS_VERIFY);
        // A missed tap is repeated on the next dialog, three times at most.
        expect(dialog(1510,false),WAIT);
        send(dialog(12000,false),dialog(12100,false),FOCUS_VERIFY);
        send(dialog(24000,false),dialog(24100,false),FOCUS_VERIFY);
        expect(dialog(36000,false),INTERRUPTED);ok(f.retryable && editor.writes==3);
        editor=new EditorFake();editor.response=0;
        pendingPayment(editor);
        send(dialog(1180,false),dialog(1240,false),FOCUS_VERIFY);
        editor.response=3;
        send(dialog(12000,false),dialog(12100,false),FOCUS_VERIFY);
        expect(dialog(13000,true),CONFIRM_VERIFY);ok(editor.writes==2);
        editor=new EditorFake();pendingPayment(editor);
        send(dialog(1050,false),dialog(1240,false),FOCUS_VERIFY);
        send(dialog(2200,true),dialog(2300,true),CONFIRM_VERIFY);
        expect(dialog(61049,true),WAIT);expect(dialog(61050,true),INTERRUPTED);ok(f.retryable && editor.writes==1);
    }
    EditorFake afterConfirmation(Pending.Send reply){
        EditorFake editor=new EditorFake();pendingPayment(editor);
        send(dialog(1050,false),dialog(1240,false),FOCUS_VERIFY);
        CraftView full=dialog(2200,true);
        expect(full,CONFIRM_VERIFY);ok(f.useDecision(full));f.ack(2301,reply);
        return editor;
    }
    void missedPaymentToast(){
        EditorFake editor=afterConfirmation(SENT);
        expect(page(2600,"Unknown"),WAIT);
        CraftView wrong=recipe(2750,Button.FILL);wrong.units=-1;wrong.title=b;
        expect(wrong,WAIT);
        CraftView other=recipe(2990,Button.FILL);other.station=(station+1)%4;
        expect(other,WAIT);
        expect(recipe(3000,Button.FILL),WAIT);
        expect(recipe(3799,Button.FILL),WAIT);
        send(recipe(3800,Button.FILL),recipe(3840,Button.FILL),FILL);
        send(quote(6500,"600"),quote(6610,"600"),CLOSE);
        ok(editor.writes==1 && !f.started());
        editor=afterConfirmation(SENT);
        send(quote(2900,"200"),quote(2950,"200"),SUBMIT);
        ok(editor.writes==1 && !f.started());
        editor=afterConfirmation(SENT);
        CraftView out=quote(3000,"120"),out2=quote(3600,"120");
        out.restriction=out2.restriction="已售罄";
        send(out,out2,CLOSE);ok(editor.writes==1);
        editor=afterConfirmation(SENT);
        expect(recipe(59000,Button.FILL),WAIT);
        send(recipe(59800,Button.FILL),recipe(59900,Button.FILL),FILL);
        expect(recipe(119000,Button.FILL),WAIT);
        send(recipe(119400,Button.FILL),recipe(119600,Button.FILL),BACK);
        expect(page(120000,"I"),DONE);
        ok(f.outcome.contains("补料超时") && editor.writes==1);
        for(Pending.Send state:new Pending.Send[]{NOT_SENT,UNKNOWN}){
            editor=afterConfirmation(state);
            expect(recipe(3000,Button.FILL),WAIT);expect(recipe(5500,Button.FILL),WAIT);
            expect(quote(6100,"120"),WAIT);expect(quote(7200,"120"),WAIT);
            ok(editor.writes==1 && !f.started());
        }
        editor=afterConfirmation(SENT);
        expect(recipe(2600,Button.FILL),WAIT);
        CraftView failed=page(2850,"VerifyResult");failed.verificationFailed=true;
        expect(failed,INTERRUPTED);ok(!f.retryable && editor.writes==1 && f.outcome.contains("验证失败"));
    }
    void discontinuities(){
        fill(Long.MAX_VALUE,a,b);
        expect(quote(750,"19800000"),SUBMIT);
        // The actual game price must still match at dispatch, even with no cap.
        ok(!f.relocate(810,quote(810,"19800001")));f.ack(811,NOT_SENT);
        submit(840,"19800001");
        ok(f.target().equals(a));
        send(quote(3000,"~"),quote(3040,"~"),SUBMIT);
        ok(f.radius==0);
        init(100,a);
        send(recipe(120,Button.START),recipe(190,Button.START),START);
        expect(recipe(1190,Button.START),WAIT);expect(page(1200,"Unknown"),WAIT);
        send(recipe(1201,Button.START),recipe(1270,Button.START),START);
        fill(100,a);
        expect(quote(300,""),WAIT);expect(page(710,"Unknown"),WAIT);
        send(quote(800,"50"),quote(900,"50"),SUBMIT);
        expect(quote(3100,"~999"),SUBMIT);
        ok(!f.relocate(3900,quote(3900,"999")));f.ack(3901,NOT_SENT);
        send(quote(4000,"999"),quote(4060,"999"),CLOSE);
        init(100,a);
        send(list(120,false,"丙"),list(190,false,"丙"),TO_TOP);
        send(list(1720,false,"丙"),list(1830,false,"丙"),NEXT_PAGE);
        send(list(3460,false,"丙"),list(3530,false,"丙"),NEXT_PAGE);
        send(list(5200,false,a),list(5330,false,a),SELECT);
    }
    void progressAndRetry(){
        // Read failure and scroll stall share one re-entry, including a late first visit.
        init(100,a,b);
        expect(list(200,false),WAIT);
        expect(list(30199,false),WAIT);
        send(list(30200,false),list(30250,false),BACK);
        expect(list(31050,false),WAIT);
        send(list(31051,false),list(31060,false),BACK);
        send(page(31100,"I"),page(31150,"I"),OPEN);
        expect(page(31950,"I"),WAIT);
        send(page(31951,"I"),page(32000,"I"),OPEN);
        send(list(32050,true,"丙"),list(32100,true,"丙"),NEXT_PAGE);
        send(list(62050,true,"丙"),list(62100,true,"丙"),BACK);
        expect(page(62200,"I"),DONE);
        ok(f.outcome.contains("滚动") && f.log.stream().filter(s->s.contains("重新进入")).count()==1);
        init(100,a,b);
        expect(recipe(200,Button.UNKNOWN),WAIT);
        expect(recipe(30200,Button.UNKNOWN),WAIT);
        ok(f.target().equals(b));
        send(recipe(30400,Button.START),recipe(30460,Button.START),START);

        fill(100,a,b);
        submit(59000,"90");
        submit(117000,"~99");
        expect(recipe(118000,Button.FILL),WAIT);
        send(recipe(118800,Button.FILL),recipe(118850,Button.FILL),FILL);
        submit(119000,"60");
        submit(177000,"55"); // Same sheet. A different reading alone is not progress.
        send(quote(179051,"55"),quote(179100,"55"),CLOSE);
        expect(quote(179600,"55"),WAIT);
        send(quote(179601,"55"),quote(179620,"55"),CLOSE);
        expect(recipe(179650,Button.FILL),WAIT);
        ok(f.target().equals(b));
        fill(100,a,b);
        submit(500,"90");
        expect(recipe(1000,Button.FILL),WAIT);
        send(recipe(1800,Button.FILL),recipe(1850,Button.FILL),FILL);
        submit(30000,"90");
        expect(list(90499,false),WAIT);
        send(list(90500,false),list(90550,false),BACK);
        expect(page(91000,"I"),DONE);
        ok(f.outcome.contains("待核对"));
    }
    void scroll(long t,CraftFlow.Move move,boolean top,String... names){
        send(list(t,top,names),list(t+40,top,names),move);
    }
    // The row went by while the list was still moving, or one page was misread.
    void missedRow(){
        init(0,a,b);
        scroll(200,NEXT_PAGE,true,"丙","丁");
        scroll(2000,NEXT_PAGE,false,"戊","己");
        scroll(4000,NEXT_PAGE,false,"庚","辛");
        scroll(6000,NEXT_PAGE,false,"庚","辛");
        scroll(8000,TO_TOP,false,"庚","辛");
        scroll(10000,NEXT_PAGE,true,"丙","丁");
        send(list(12000,false,"戊",a),list(12040,false,"戊",a),SELECT);
        ok(f.target().equals(a));
        // Not in the game at all: one more pass, then the next choice.
        init(0,a,b);
        long t=200;
        for(int pass=0;pass<2;pass++){
            scroll(t,NEXT_PAGE,true,"丙","丁");
            scroll(t+=2000,NEXT_PAGE,false,"庚","辛");
            scroll(t+=2000,NEXT_PAGE,false,"庚","辛");
            if(pass==0)scroll(t+=2000,TO_TOP,false,"庚","辛");
            t+=2000;
        }
        expect(list(t,false,"庚","辛"),WAIT);
        ok(f.target().equals(b));
        // The list moved under the tap. The row is above, not below.
        init(0,a,b);
        scroll(200,NEXT_PAGE,true,"丙","丁");
        send(list(2000,false,"戊",a),list(2040,false,"戊",a),SELECT);
        scroll(2700,TO_TOP,false,"庚","辛");
        scroll(4500,NEXT_PAGE,true,"丙","丁");
        send(list(6500,false,"戊",a),list(6540,false,"戊",a),SELECT);
        expect(recipe(7200,Button.FILL),FILL);
    }
    void exclusions(){
        java.util.List<String> saved=new java.util.ArrayList<>();
        java.util.List<Integer> booked=new java.util.ArrayList<>();
        for(boolean explicit:new boolean[]{true,false}){
            saved.clear();booked.clear();
            r=new Round(Round.Mode.AUTO,1<<station,null,1<<station);
            ok(r.step(0,page(0,"I").frame)==Round.Action.WAIT);
            CraftPass pass=new CraftPass(r,new CraftPass.Host(){
                public CraftPass.Plan planFor(int slot){
                    ok(slot==station);
                    return new CraftPass.Plan(new String[]{a,a,b,a},new long[]{1,2,3,4});
                }
                public void exclude(int slot,String recipe){
                    ok(slot==station && f.target().equals(a));saved.add(recipe);
                }
                public void started(int slot,int index,String recipe,int count){
                    ok(slot==station && b.equals(recipe));booked.add(index);
                }
            });
            ok(pass.take(0));f=pass.current();
            send(page(50,"I"),page(80,"I"),OPEN);
            CraftView other=recipe(100,Button.BLOCKED);other.target=b;
            ok(pass.step(100,other)==WAIT && saved.isEmpty());
            CraftView unselected=list(110,false);unselected.button=Button.BLOCKED;
            ok(pass.step(110,unselected)==WAIT && saved.isEmpty());
            if(explicit){
                ok(pass.step(150,recipe(150,Button.BLOCKED))==WAIT);
                ok(saved.size()==1 && saved.get(0).equals(a) && !r.hasMissingRecipes());
            }else{
                send(list(120,true,"丙"),list(170,true,"丙"),NEXT_PAGE);
                send(list(1800,true,"丙"),list(1850,true,"丙"),NEXT_PAGE);
                ok(pass.step(3500,list(3500,true,"丙"))==WAIT);
                ok(r.hasMissingRecipes() && saved.isEmpty());
                ok(r.log.stream().anyMatch(s->s.contains(a) && s.contains(Summary.NOT_FOUND)));
            }
            ok(f.candidate()==2 && f.target().equals(b) && booked.isEmpty());
            send(recipe(4100,Button.START),recipe(4150,Button.START),START);
            ok(pass.step(4200,recipe(4200,Button.STOP))==BACK);
            ok(pass.relocate(4250,recipe(4250,Button.STOP)));pass.ack(4251,SENT);
            ok(pass.step(4400,page(4400,"T"))==DONE);
            ok(!pass.active() && booked.size()==1 && booked.get(0)==2 && r.ends[station]>4400);
            if(!explicit){
                String text=r.reportStates()[station];
                ok(text.contains("未找到配方「"+a+"」") && text.contains("已开始制造「"+b+"」"));
                ok(!r.states[station].contains(a));
            }
        }
        saved.clear();init(50,a,b,a);f.restricted=saved::add;
        expect(recipe(150,Button.BLOCKED),WAIT);expect(recipe(170,Button.BLOCKED),WAIT);
        ok(saved.equals(java.util.Arrays.asList(a,b)) && f.candidate()==1);
        send(recipe(220,Button.BLOCKED),recipe(240,Button.BLOCKED),BACK);
        expect(page(540,"I"),DONE);
        ok(f.outcome.equals(Summary.RESTRICTED) && saved.size()==2 && !f.started());
        saved.clear();init(50,a,b);f.restricted=saved::add;
        expect(recipe(150,Button.LOCKED),WAIT);
        ok(saved.isEmpty() && f.target().equals(b));
        fill(50,a,b);f.restricted=saved::add;
        send(quote(800,"51"),quote(950,"51"),CLOSE);
        expect(recipe(1200,Button.FILL),WAIT);
        ok(saved.isEmpty() && f.target().equals(b));
    }
    void warehouse(){
        for(String page:new String[]{"Full","WaitFull"}){
            fill(100,a,b);submit(500,"50");
            expect(page(1100,page),INTERRUPTED);
            ok(f.outcome.equals(Summary.REFILL_FULL) && f.stationOnly && !f.started() && f.target().equals(a));
            expect(recipe(2250,Button.START),INTERRUPTED);
            fill(100,a,b);submit(500,"50");submit(2400,"~155");
            expect(page(3100,page),INTERRUPTED);
            ok(f.outcome.equals(Summary.REFILL_FULL) && !f.started());
        }
        fill(100,a);
        expect(page(240,"Full"),WAIT);
        expect(quote(350,"50"),SUBMIT);
        ok(!f.relocate(960,page(960,"Full")));f.ack(968,NOT_SENT);
        expect(page(975,"Full"),WAIT);
        submit(1100,"50");
        expect(page(1700,"Wait"),WAIT);
        expect(page(2000,"WaitFull"),INTERRUPTED);
        ok(!f.started());
    }
    public static void main(String[] args){
        ShortWaits.set();
        for(int width:new int[]{1280,1565,1920})for(int station=0;station<4;station++){
            CraftFlowTest test=new CraftFlowTest(width,station);
            test.progressAndRetry();test.singleFrame();test.normal();test.choose();test.purchase();test.link();
            test.verification();test.missedPaymentToast();test.discontinuities();test.warehouse();test.missedRow();test.exclusions();
        }
        System.out.println("PASS "+checks+" station flow assertions across three widths and four stations");
    }
}
