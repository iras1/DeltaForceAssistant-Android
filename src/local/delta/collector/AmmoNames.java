package local.delta.collector;

/** The feed has two distinct level-4 and level-5 BLK rounds. Never infer by grade. */
final class AmmoNames {
    static String game(String name,String id){
        switch(name){
            case "蓝.300BLK":return id.isEmpty() || id.equals("37280300001")?".300 BLK V-Max":name;
            case "紫.300BLK":return id.isEmpty() || id.equals("37280400001")?".300 BLK FMJ":name;
            case "金.300BLK":return id.isEmpty() || id.equals("37280500001")?".300 BLK TAC-TX":name;
            default:return name;
        }
    }
    static String saved(String value){
        if(!value.contains("300BLK"))return value;
        String[] lines=value.split("\n",-1);
        for(int i=0;i<lines.length;i++){
            String cr=lines[i].endsWith("\r")?"\r":"";
            lines[i]=game(lines[i].substring(0,lines[i].length()-cr.length()),"")+cr;
        }
        return String.join("\n",lines);
    }
}
