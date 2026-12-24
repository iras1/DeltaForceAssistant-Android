package local.delta.collector;

import android.graphics.Bitmap;
import static local.delta.collector.StartCheck.Button;

/** Shared Android/desktop extraction. Both readers share the same geometry. */
final class CraftReader {
    interface Directory { Iterable<String> names(int station)throws Exception; }
    Directory directory;
    SeasonData season=GameData.BUILTIN.season;

    private String correctLabel(String raw,int station,ExactRecipe recipe){
        if(raw==null || season.aliases.get(station).isEmpty() || directory==null)return raw;
        int end=raw.length();
        java.util.regex.Matcher count=java.util.regex.Pattern.compile("[*＊×✕][1-9][0-9]{0,4}$").matcher(raw);
        if(count.find())end=count.start();
        String label=raw.substring(0,end).trim();
        String target=season.aliases.get(station).get(label);
        if(target==null || !recipe.row(target))return raw;
        try{
            for(String item:directory.names(station))
                if(new ExactRecipe(item).row(label))return raw;
        }catch(Exception ignored){return raw;}
        return target+raw.substring(end);
    }
    HudFrame legacy;
    EntryMap.Graph fallback;
    void correct(CraftView view,ExactRecipe recipe,int station){
        if(directory==null)return;
        int candidate=-1;
        for(int i=0;i<view.rows.size();i++){
            CraftView.Row row=view.rows.get(i);
            if(row.matches)return;
            if(!recipe.possible(row.name))continue;
            if(candidate>=0)return;
            candidate=i;
        }
        if(candidate<0)return;
        CraftView.Row row=view.rows.get(candidate);
        try{
            if(recipe.unique(row.name,directory.names(station)))
                view.rows.set(candidate,new CraftView.Row(row.name,row.x,row.y,true));
        }catch(Exception unavailable){
            // An incomplete catalog cannot establish uniqueness. Keep exact matches only.
        }
    }
    private final RecipeView.Scratch scratch=new RecipeView.Scratch();
    private static String roi(String node,int x,int y,int w,int h){
        return "{\""+node+"\":{\"roi\":["+x+","+y+","+w+","+h+"]}}";
    }
    private static String read(Bitmap image,EntryMap.Graph g,int x,int y,int w,int h)throws Exception{
        if(x<0 || y<0 || w<=0 || h<=0 || x+w>image.getWidth() || y+h>720)return "";
        return g.run("CraftRead",roi("CraftText",x,y,w,h)).text.trim();
    }
    private static Button command(String raw,String timer){
        String s=raw.replace(" ","");
        if(s.equals("中止") || s.equals("终止"))return Button.STOP;
        if(timer.contains("剩余") || s.contains("生产中") || s.contains("制造中"))return Button.REMAINING;
        if(s.contains("等级不足") || s.contains("未解锁") || s.matches(".*等级.*解锁.*"))return Button.LOCKED;
        if(s.matches(".*(前往查看|无法制造|无法生产|不可制造|不可生产|未开放).*"))return Button.BLOCKED;
        if(s.equals("一键补齐") || s.equals("补齐"))return Button.FILL;
        if(s.equals("生产") || s.equals("制造"))return Button.START;
        return Button.UNKNOWN;
    }
    private static void readSheet(CraftView view,Bitmap image,EntryMap.Graph graph)throws Exception {
        int[] button=HudGeometry.quote(image);
        if(button==null)return;
        int cx=button[0],cy=button[1];
        view.quoteX=cx;view.quoteY=cy;
        for(int i=0;i<3;i++){
            int dy=cy-585+128*i;
            String status=read(image,graph,Math.min(cx+355,image.getWidth()-177),179+dy,177,34);
            String source=read(image,graph,cx-340,197+dy,215,31);
            String hint=(status+" "+source).replace(" ","");
            for(String blocked:new String[]{"已售空","已售罄","暂无售卖","局内拾取","局内获取"}){
                if(hint.contains(blocked)){
                    view.restriction="第"+(i+1)+"项材料 · "+blocked;
                    return;
                }
            }
        }
        readQuote(view,image,graph,cx,cy);
    }
    private static void readQuote(CraftView view,Bitmap image,EntryMap.Graph graph,int cx,int cy)throws Exception{
        // Keep the original centered price/confirmation region separate from per-row prices.
        int left=cx+120,right=cx-120,top=cy+15,bottom=cy-17;
        boolean changed="Requote".equals(view.page);
        int[] band=new int[230*31];
        image.getPixels(band,0,230,cx-115,cy-16,230,31);
        for(int y=0;y<31;y++)for(int x=0;x<230;x++){
            int p=band[y*230+x],r=(p>>16)&255,g=(p>>8)&255,b=p&255;
            if(changed?g>90 && g-r>32 && g-b>15:g>125 && g-r>60 && g-b>25){
                int u=cx-115+x,v=cy-16+y;
                left=Math.min(left,u);right=Math.max(right,u);
                top=Math.min(top,v);bottom=Math.max(bottom,v);
            }
        }
        if(right-left>=5 && bottom-top>=8){
            // JPEG edges can dim the outer strokes. Give the amount a small margin.
            int pad=changed?5:2;
            view.quote=read(image,graph,left-pad,top-pad,right-left+1+2*pad,bottom-top+1+2*pad);
        }
    }
    CraftView observe(Bitmap image,EntryMap.View entry,EntryMap.Graph g,int station,String target,
                      boolean inspectList)throws Exception{
        return observe(image,entry,g,station,target,inspectList,-1);
    }
    CraftView observe(Bitmap image,EntryMap.View entry,EntryMap.Graph g,int station,String target,
                      boolean inspectList,int verifyLength)throws Exception{
        if("Full".equals(entry.frame.page) || "WaitFull".equals(entry.frame.page))
            return new CraftView(entry);
        if(verifyLength>=0 && !entry.is("Wait") && !entry.is("Confirm") && !entry.is("Exception")){
            int left=image.getWidth()/2-210;
            // Keep the editor area out of OCR. Inspect only status lines, dialog labels and mask runs.
            String note=verifyLength==0?"":read(image,g,left,167,420,30)+" "+read(image,g,left,195,420,30);
            boolean failed=note.contains("验证失败") || note.contains("密码错误");
            boolean passed=note.contains("二级密码验证成功");
            PaymentDialog dialog=PaymentDialog.read(image,(key,x,y,w,h,d)->read(image,g,x,y,w,h));
            if(!failed && !passed && dialog==null && fallback!=null)
                dialog=PaymentDialog.read(image,(key,x,y,w,h,d)->read(image,fallback,x,y,w,h));
            if(failed || passed || dialog!=null){
                EntryMap.View page=new EntryMap.View(entry.frame,failed || passed?"VerifyResult":"Verify",
                    dialog==null?-1:dialog.x,dialog==null?-1:dialog.y);
                CraftView auth=new CraftView(page);
                auth.target=target;
                auth.verificationFailed=failed;auth.verificationPassed=passed;
                auth.masked=dialog!=null && dialog.masked(image,verifyLength);
                return auth;
            }
        }
        if(entry.is("Notice") || entry.is("Unknown") || entry.is("Sheet")){
            ImageSearch.Hit close=entry.hasTarget()?new ImageSearch.Hit(entry.x,entry.y,1000):ImageSearch.Hit.NONE;
            PriceChange.Offer changed=PriceChange.read(image,close,(key,x,y,w,h,d)->read(image,g,x,y,w,h));
            if(changed==null && fallback!=null)
                changed=PriceChange.read(image,close,(key,x,y,w,h,d)->read(image,fallback,x,y,w,h));
            if(changed!=null){
                CraftView dialog=new CraftView(new EntryMap.View(entry.frame,"Requote",entry.x,entry.y));
                dialog.target=target;
                dialog.quoteX=changed.x;dialog.quoteY=changed.y;
                readQuote(dialog,image,g,changed.x,changed.y);
                return dialog;
            }
        }
        CraftView view=new CraftView(entry);
        view.target=target;
        if(entry.is("Sheet")){
            readSheet(view,image,g);
            if(fallback!=null && view.restriction.isEmpty() && view.quoteX>=0 &&
                    !view.quote.equals("确认") && !view.quote.equals("确定") && RefillCheck.amount(view.quote)<0)
                readSheet(view,image,fallback);
            return view;
        }
        if(view.station!=station || !entry.is("Station"))return view;
        ExactRecipe recipe=new ExactRecipe(target);
        int inset=Math.max(0,entry.x-29), dy=entry.y-32;
        RecipeView layout=new RecipeView(image,inset,(key,x,y,w,h,d)->read(image,g,x,y,w,h),scratch);
        RecipeView.Box title=layout.title();
        if(title!=null){
            view.title=correctLabel(layout.detail(title,false),station,recipe);
            view.units=recipe.title(view.title);
            if(!view.selected()){
                String wide=correctLabel(layout.detail(title,true),station,recipe);
                int count=recipe.title(wide);
                if(count>=0 || view.title.isEmpty()){view.units=count;view.title=wide;}
            }
        }
        // A second reader may fill a missing title, never override a confirmed selection.
        if(title!=null && !view.selected() && fallback!=null){
            RecipeView alt=new RecipeView(image,inset,(key,x,y,w,h,d)->read(image,fallback,x,y,w,h),scratch);
            String label=correctLabel(alt.detail(title,false),station,recipe);
            int units=recipe.title(label);
            if(units<0){label=correctLabel(alt.detail(title,true),station,recipe);units=recipe.title(label);}
            if(units>=0){view.units=units;view.title=label;}
        }
        if(legacy!=null){
            HudFrame.Command cmd=legacy.command();
            view.label=legacy.action();
            view.time=legacy.timer();
            switch(cmd){
                case RUNNING:
                    view.button=command(view.label,view.time)==Button.STOP?Button.STOP:Button.REMAINING;
                    break;
                case LOCKED:view.button=Button.LOCKED;break;
                case RESTRICTED:view.button=Button.BLOCKED;break;
                case START:case REFILL:
                    if(legacy.right()>=0){
                        int cx=image.getWidth()-165-legacy.right(),cy=662+legacy.actionOffset();
                        // Keep the current green-button guard independent of text recognition.
                        if(g.run("CraftReady",roi("CraftGreen",cx-67,cy-25,134,47)).is("CraftGreen")){
                            view.button=cmd==HudFrame.Command.START?Button.START:Button.FILL;
                            view.actionX=cx;view.actionY=cy;
                        }
                    }
                    break;
                default:break;
            }
        }
        if(view.button==Button.UNKNOWN){
            readMaaAction(view,image,fallback==null?g:fallback,inset,dy);
        }
        if(!inspectList || view.selected() || view.button==Button.STOP ||
                view.button==Button.REMAINING)return view;
        view.top=read(image,g,10+inset,124+dy,115,39).contains("已解锁");
        readRows(view,recipe,station,layout);
        if(fallback!=null){
            for(CraftView.Row row:view.rows)if(row.matches)return view;
            // A non-empty OCR string may still have missed the requested recipe.
            CraftView alt=new CraftView(entry);
            readRows(alt,recipe,station,new RecipeView(image,inset,(key,x,y,w,h,d)->read(image,fallback,x,y,w,h),scratch));
            if(alt.matchingRow()!=null){
                view.rows.clear();
                view.rows.addAll(alt.rows);
            }
        }
        return view;
    }
    private void readRows(CraftView view,ExactRecipe recipe,int station,RecipeView layout)throws Exception{
        for(RecipeView.Box b:layout.rows()){
            String name=correctLabel(layout.row(b),station,recipe);
            if(!name.isEmpty() && !name.matches("已解锁|未解锁|[0-9]+"))
                view.rows.add(new CraftView.Row(name,b.x(),b.y(),recipe.row(name)));
        }
        correct(view,recipe,station);
    }
    private static void readMaaAction(CraftView view,Bitmap image,EntryMap.Graph g,int inset,int dy)throws Exception{
        int[] vertical={0};
        int edge=HudGeometry.action(image,vertical);
        int x=image.getWidth()-165-(edge<0?inset:edge);
        int y=662+(edge<0?dy:vertical[0]);
        view.label=read(image,g,x-67,y-25,134,47);
        view.time=read(image,g,x-112,y-91,242,45);
        // In two captures the OCR model returned 中址. Match the actual stop label,
        // never infer a start from a duration or a partially recognized timer.
        view.button=g.run("CraftRunning",roi("CraftStop",x-67,y-31,134,59)).is("CraftStop")
                ? Button.STOP : command(view.label,view.time);
        // On the K90PM the green button's side texture added a spurious third glyph.
        // Re-read the text itself. Keep exact labels, STOP precedence and the green check.
        if(view.button==Button.UNKNOWN && view.selected()){
            String inner=read(image,g,x-43,y-22,86,44);
            Button centered=command(inner,view.time);
            if(centered!=Button.UNKNOWN){
                view.button=centered;
                view.label=inner;
            }
        }
        if(view.button==Button.START || view.button==Button.FILL){
            if(g.run("CraftReady",roi("CraftGreen",x-67,y-25,134,47)).is("CraftGreen")){
                view.actionX=x;view.actionY=y;
            }else view.button=Button.UNKNOWN;
        }
    }
}
