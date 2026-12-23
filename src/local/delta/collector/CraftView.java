package local.delta.collector;

import java.util.ArrayList;
import java.util.List;

/** Data belonging to exactly one captured frame. Rows are read only if the title missed. */
final class CraftView {
    static final class Row {
        final String name;
        final int x,y;
        final boolean matches;
        Row(String name,int x,int y,boolean matches){
            this.name=name;this.x=x;this.y=y;this.matches=matches;
        }
    }
    final Round.Frame frame;
    final String page;
    final int backX,backY;
    int station=-1,actionX=-1,actionY=-1,units=-1;
    String target="",title="",label="",time="";
    String quote="",restriction="";
    int quoteX=-1,quoteY=-1;
    boolean masked,verificationFailed,verificationPassed;
    StartCheck.Button button=StartCheck.Button.UNKNOWN;
    final List<Row> rows=new ArrayList<>();
    boolean top;
    CraftView(EntryMap.View view){
        frame=view.frame;page=view.page;backX=view.x;backY=view.y;
        if(view.is("Station")){
            for(int i=0;i<Summary.NAMES.length;i++)if(view.heading.contains(Summary.NAMES[i])){
                if(station!=-1){station=-1;break;}
                station=i;
            }
        }
    }
    boolean selected(){return units>=0;}
    Row matchingRow(){
        Row hit=null;
        for(Row row:rows)if(row.matches){
            if(hit!=null)return null;
            hit=row;
        }
        return hit;
    }
    String rowsKey(){
        StringBuilder key=new StringBuilder();
        for(Row row:rows)if(!row.name.isEmpty())key.append(row.name.replace(" ","")).append('\n');
        return key.toString();
    }
}
