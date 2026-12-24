package local.delta.collector;

import java.io.IOException;
import java.util.*;

/** The complete data snapshot for an APK. No file paths, actions, expressions or URLs. */
final class GameData {
    static final GameData BUILTIN;
    static {
        try{BUILTIN=new GameData(Collections.singletonMap("additionalTerms",Collections.emptyList()));}
        catch(IOException impossible){throw new ExceptionInInitializerError(impossible);}
    }
    final List<String> terms;
    final SeasonData season;
    final List<Notice> notices;
    final Map<String,Area> navigation;
    final int repeat,modeRepeat,poll;
    final String order;

    static GameData parse(byte[] data)throws IOException{
        return new GameData(ResourceJson.object(data,WarehouseTerms.MAX_BYTES));
    }
    private GameData(Map<String,Object> m)throws IOException{
        for(String k:m.keySet())if(!Arrays.asList("additionalTerms","recipes","aliases","notices","navigation",
                "entryRepeatMs","modeRepeatMs","entryPollMs","stationOrder").contains(k))throw new IOException("Unknown game field");
        terms=WarehouseTerms.read(m);
        season=SeasonData.parse(m);
        Object sequence=m.getOrDefault("stationOrder","0123");
        if(!(sequence instanceof String) || !((String)sequence).matches("[0-3]{4}"))
            throw new IOException("Invalid station order");
        order=(String)sequence;
        for(char i='0';i<='3';i++)if(order.indexOf(i)<0)throw new IOException("Repeated station");
        repeat=duration(m,"entryRepeatMs",800,500,2500);
        modeRepeat=duration(m,"modeRepeatMs",2000,900,4000);
        poll=duration(m,"entryPollMs",160,80,500);
        List<Notice> list=new ArrayList<>();
        for(String row:rows(m,"notices",6))list.add(new Notice(row));
        notices=Collections.unmodifiableList(list);
        Map<String,Area> map=new HashMap<>();
        for(String row:rows(m,"navigation",4)){
            String[] fields=row.split("\\|",-1);
            if(fields.length!=3 || !Arrays.asList("NavPlay","NavWar","NavService","NavEntered").contains(fields[0])
                    || map.put(fields[0],new Area(fields[1],number(fields[2],55,99)))!=null)
                throw new IOException("Invalid navigation node");
            Area box=map.get(fields[0]);
            int width=66,height=28;
            switch(fields[0]){
                case "NavPlay":width=168;height=46;break;
                case "NavWar":width=326;height=84;break;
                case "NavEntered":width=96;height=36;break;
                default:break;
            }
            if(box.w<width || box.h<height)throw new IOException("Navigation area smaller than template");
        }
        navigation=Collections.unmodifiableMap(map);
    }
    private static List<String> rows(Map<String,Object> m,String key,int limit)throws IOException{
        Object value=m.getOrDefault(key,Collections.emptyList());
        if(!(value instanceof List) || ((List<?>)value).size()>limit)throw new IOException(key);
        List<String> out=new ArrayList<>();
        for(Object s:(List<?>)value){
            if(!(s instanceof String) || ((String)s).length()>240 || out.contains(s))throw new IOException(key);
            out.add((String)s);
        }
        return out;
    }
    private static int number(String s,int min,int max)throws IOException{
        if(!s.matches("-?(0|[1-9][0-9]{0,3})"))throw new IOException("Expected bounded integer");
        int n=Integer.parseInt(s);
        if(n<min || n>max)throw new IOException("Value out of range");
        return n;
    }
    private static int duration(Map<String,Object> m,String key,int fallback,int min,int max)throws IOException{
        if(!m.containsKey(key))return fallback;
        if(!(m.get(key) instanceof Long))throw new IOException(key);
        return number(m.get(key).toString(),min,max);
    }
    static final class Area {
        final int dx,y,w,h,score;
        Area(String spec,int threshold)throws IOException{
            String[] p=spec.split(",",-1);
            if(p.length!=4)throw new IOException("Expected dx,y,width,height");
            dx=number(p[0],-640,620);
            y=number(p[1],0,704);
            w=number(p[2],20,640-dx);
            h=number(p[3],16,720-y);
            score=threshold;
        }
        int x(int width){return width/2+dx;}
    }

    // Two disjoint OCR crops. Optional 16x8 luminance template sampled inside the title.
    static final class Notice {
        final String title,label,mask;
        final Area text,button;
        Notice(String row)throws IOException{
            String[] p=row.split("\\|",-1);
            if(p.length!=4 && p.length!=6)throw new IOException("Invalid notice");
            title=p[0];label=p[2];
            if(!title.matches("[一-鿿]{4,18}") || !Arrays.asList("知道了","我知道了","确定","关闭").contains(label))
                throw new IOException("Invalid notice labels");
            mask=p.length==6?p[4]:"";
            text=new Area(p[1],p.length==6?number(p[5],80,100):0);
            button=new Area(p[3],0);
            if(text.h>110 || text.w>800 || text.y<40 || text.y+text.h>button.y
                    || button.y<320 || button.y+button.h>690 || button.w>260 || button.h>96
                    || Math.abs(button.dx+button.w/2)>180)throw new IOException("Invalid notice geometry");
            if(p.length==6 && (!mask.matches("[0-9a-f]{32}") || mask.matches("0+|f+")))
                throw new IOException("Invalid 16x8 template");
        }
        boolean matches(int[] pixels,int width){
            if(mask.isEmpty())return true;
            int[] gray=new int[128];int sum=0,correct=0;
            for(int i=0;i<128;i++){
                int y=text.y+(2*(i/16)+1)*text.h/16;
                int x=text.x(width)+(2*(i%16)+1)*text.w/32;
                int c=pixels[y*width+x];
                gray[i]=((c>>16)&255)*3+((c>>8)&255)*6+(c&255);
                sum+=gray[i];
            }
            for(int i=0;i<128;i++){
                int bit=Character.digit(mask.charAt(i/4),16)>>(3-i%4)&1;
                if(bit==(gray[i]*128>sum?1:0))correct++;
            }
            return correct*100>=128*text.score;
        }
    }
}
