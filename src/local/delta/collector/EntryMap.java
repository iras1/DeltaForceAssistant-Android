package local.delta.collector;

/** Shared between Android and Windows. The backend runs each query on the SAME Maa bitmap. */
final class EntryMap {
    static final class Hit {
        final String name,text;
        final int x,y;
        Hit(String name,int x,int y){this(name,x,y,"");}
        Hit(String name,int x,int y,String text){this.name=name;this.x=x;this.y=y;this.text=text;}
        boolean is(String n){return name.equals(n);}
    }
    interface Graph { Hit run(String entry, String override) throws Exception; }
    static final class View {
        final Round.Frame frame;
        final String page,heading;
        final int x,y;
        View(Round.Frame data,String page,int x,int y){
            this(data,page,x,y,"");
        }
        View(Round.Frame data,String page,int x,int y,String heading){
            this.frame=data; this.page=page; this.x=x; this.y=y;this.heading=heading;
        }
        boolean is(String name){return name.equals(page);}
        boolean hasTarget(){return x>=0 && y>=0 && x<frame.width && y<720;}
    }
    private static String roi(String key,int x,int y,int w,int h){
        return roi(key,x,y,w,h,"");
    }
    private static String roi(String key,int x,int y,int w,int h,String options){
        return "\""+key+"\":{\"roi\":["+x+","+y+","+w+","+h+"]"+options+"}";
    }
    private static View noTap(Round.Frame f,String page){return new View(f,page,-1,-1);}
    static boolean recovery(String page){return "Upgrade".equals(page) || "FishPrompt".equals(page);}
    // The notice can cover any launch page. Use the green lettering to locate the
    // two OCR crops on this frame, never as a reason to press a generic OK.
    static View observation(Round.Frame f,int[] pixels,Graph g)throws Exception{
        int w=f.width,mid=w/2,count=0,sx=0,sy=0;
        for(int y=450;y<=540;y+=2){
            int n=0,sum=0;
            for(int x=mid-76;x<=mid+76;x+=2){
                int c=pixels[y*w+x],green=(c>>8)&255;
                if(green>78 && green-((c>>16)&255)>30 && green-(c&255)>10){
                    n++;sum+=x;
                }
            }
            if(n>0 && n<45){count+=n;sx+=sum;sy+=n*y;} // Ignore long border lines.
        }
        if(count<12)return null;
        int x=sx/count,y=sy/count;
        String button=OverviewSync.text(g,x-40,y-18,80,36,w).replace(" ","");
        if(!"确定".equals(button))return null;
        String body=OverviewSync.text(g,x-360,y-230,270,29,w).replace(" ","");
        if(!body.contains("进入观察期") && !(body.contains("安全风险") && body.contains("观察期")))return null;
        return new View(f,"Observation",x,y);
    }
    static String adjust(String changes,int width,GameData data)throws Exception{
        org.json.JSONObject overrides=new org.json.JSONObject(changes);
        for(String name:data.navigation.keySet()){
            org.json.JSONObject node=overrides.optJSONObject(name);
            if(node==null || node.has("threshold"))continue;
            GameData.Area area=data.navigation.get(name);
            node.put("roi",new org.json.JSONArray().put(area.x(width)).put(area.y).put(area.w).put(area.h));
            node.put("threshold",area.score/100.0);
        }
        return overrides.toString();
    }

    static View resourceNotice(Round.Frame f,int[] pixels,Graph g,GameData data)throws Exception{
        if(!"Unknown".equals(f.page) && !"Error".equals(f.page))return null;
        for(GameData.Notice rule:data.notices){
            if(!rule.matches(pixels,f.width))continue;
            GameData.Area b=rule.button,t=rule.text;
            String button=OverviewSync.text(g,b.x(f.width),b.y,b.w,b.h,f.width).replace(" ","");
            if(!rule.label.equals(button))continue;
            String title=OverviewSync.text(g,t.x(f.width),t.y,t.w,t.h,f.width).replace(" ","");
            if(rule.title.equals(title))return new View(f,"ResourceNotice",b.x(f.width)+b.w/2,b.y+b.h/2);
        }
        return null;
    }

    // A full-screen best match is only a crop proposal, never permission to tap.
    // Overrides belong to this query only. Keep the normal template path intact.
    private static Hit proposal(Graph g,String key,int width)throws Exception{
        return g.run("NavModeTitle","{\"NavModeTitle\":{\"next\":[\""+key+"\",\"Unknown\"]},"+
                roi(key,0,0,width,720,",\"threshold\":0.0")+"}");
    }
    private static boolean reads(Graph g,Hit hit,int width,int w,int h,String word)throws Exception{
        int x=Math.max(0,Math.min(width-w,hit.x-12));
        int y=Math.max(0,Math.min(720-h,hit.y-10));
        String text=g.run("CraftRead","{"+roi("CraftText",x,y,w,h)+"}").text.replace(" ","");
        return text.contains(word);
    }
    private static View modeFallback(Round.Frame f,Graph g,Hit button)throws Exception{
        View miss=noTap(f,button==null?"Unknown":"OtherMode");
        Hit play=button==null?proposal(g,"NavPlay",f.width):button;
        if(!play.is("NavPlay") || !reads(g,play,f.width,206,68,"前往游玩"))return miss;
        Hit title=proposal(g,"NavWar",f.width);
        if(!title.is("NavWar") || !reads(g,title,f.width,352,106,"烽火地带"))return miss;
        return new View(f,"Play",play.x+84,play.y+23);
    }
    static Hit close(int w,Graph g)throws Exception{
        int x=w/2+160;
        return g.run("NavOverlay","{"+roi("NavClose",x,5,w-x-5,209)+","+
                roi("NavCloseLarge",x,5,w-x-5,209)+"}");
    }
    static View read(Round.Frame f,Graph g)throws Exception{
        return read(f,g,false);
    }
    static View read(Round.Frame f,Graph g,boolean sorting)throws Exception{
        int w=f.width,mid=w/2,extra=(w-1280)/2;
        if("Wait".equals(f.page) || "WaitFull".equals(f.page))return noTap(f,"Wait");
        if("Confirm".equals(f.page))return new View(f,"Confirm",mid+160,495);
        if("Exception".equals(f.page))return new View(f,"Exception",mid+10,495);
        if("Full".equals(f.page) || "Error".equals(f.page))return noTap(f,f.page);
        Hit cross=close(w,g);
        boolean hasClose=!cross.is("Unknown");
        if(!hasClose){
            Hit title=g.run("NavResources","{"+roi("NavFishingTitle",310+extra,203,428,136)+"}");
            if(title.is("NavFishingTitle")){
                // Locate 取消 only in the left button. No fixed fallback and no general Cancel action.
                Hit cancel=g.run("NavDecline","{"+roi("NavFishingCancel",title.x-4,title.y+171,190,124)+"}");
                return cancel.is("NavFishingCancel")?new View(f,"FishPrompt",cancel.x+25,cancel.y+14):noTap(f,"FishPrompt");
            }
        }
        if(!hasClose && "Overview".equals(f.page))return noTap(f,"Overview");
        if(!hasClose && "Reward".equals(f.page))return new View(f,"Reward",mid,676);
        String positions="{"+roi("NavEntered",495+extra,426,290,144)+","+
                roi("NavWelcome",240+extra,105,420,175)+","+roi("NavNews",80+extra,85,460,168)+","+
                roi("NavSheet",0,30,530+extra,100)+","+roi("NavWechat",477+extra,544,108,42)+","+
                roi("NavQQ",734+extra,544,100,42)+","+roi("NavPlay",0,562,w,142)+","+
                roi("NavService",382,592,520+extra,118)+","+roi("NavUpgrade",0,47,262+extra,143)+","+
                roi("NavBack",0,0,380+extra,95)+"}";
        Hit item=g.run("NavFront",positions);
        if(item.is("NavLogin"))return noTap(f,"Login");
        if(item.is("NavEntered") || hasClose){
            Hit title=g.run("NavDialogTitle","{"+roi("NavWarSmall",90+extra,20,410,166)+"}");
            if(title.is("NavWarSmall"))
                return item.is("NavEntered")?new View(f,"Enter",item.x+48,item.y+18):noTap(f,"Unknown");
            if(item.is("NavEntered"))return noTap(f,"Unknown");
        }
        if(hasClose){
            int u=cross.is("NavClose")?15:18, v=cross.is("NavClose")?14:17;
            String page=item.is("NavSheet")?"Sheet":item.is("NavWelcome")?"Duty":item.is("NavNews")?"News":"Notice";
            return new View(f,page,cross.x+u,cross.y+v);
        }
        if(item.is("NavPlay")){
            Hit title=g.run("NavModeTitle","{"+roi("NavWar",0,60,800+extra,210)+"}");
            if(title.is("NavWar"))return new View(f,"Play",item.x+84,item.y+23);
            // On the other modes the collapsed warfare card is left of the highlighted button.
            // Click only a localized 烽火地带 label. A missing heading never authorizes Play.
            for(int x=0;x+156<=item.x && x<680+extra;x+=36){
                Hit card=g.run("NavOtherCard","{"+roi("NavWarCard",x,638,156,42)+"}");
                if(card.is("NavWarCard"))return new View(f,"Select",x+78,659);
            }
            return modeFallback(f,g,item);
        }
        if(item.is("Unknown") && "Unknown".equals(f.page))return modeFallback(f,g,null);
        if(item.is("NavService"))return new View(f,"Lobby",item.x+33,item.y+14);
        if(item.is("NavUpgrade")){
            // The same title remains visible on the overview. Look for the selected
            // underline below it (收藏 or 钓鱼) relative to the localized label.
            Hit secondary=g.run("NavSecondary","{"+roi("NavOtherTabLine",item.x+2,item.y+98,72,103)+"}");
            return secondary.is("NavOtherTabLine")?new View(f,"Upgrade",item.x+38,item.y-6):noTap(f,"Unknown");
        }
        if(item.is("NavBack")){
            String box=roi("NavStationTitle",item.x+44,Math.max(0,item.y-3),134,43,
                    ",\"expected\":[\"技术中心\",\"工作台\",\"制药台\",\"防具台\",\"仓库\""+(sorting?",\"整理\"":"")+"]");
            Hit label=g.run("NavStation","{"+box+"}");
            if(sorting && label.is("NavStationTitle") && "整理".equals(label.text.trim()))
                return new View(f,"SortPanel",item.x+18,item.y+17);
            if(label.is("NavStationTitle") && "仓库".equals(label.text.trim()))
                return new View(f,"Warehouse",item.x+18,item.y+17,label.text);
            if(label.is("NavStationTitle"))return new View(f,"Station",item.x+18,item.y+17,label.text);
        }
        return noTap(f,"Unknown");
    }
}
