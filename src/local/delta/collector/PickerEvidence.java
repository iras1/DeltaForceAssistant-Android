package local.delta.collector;

final class PickerEvidence {
    static boolean heading(CharSequence text){
        if(text==null||text.length()>48)return false;
        String s=text.toString().replaceAll("[\\p{Z}\\s]","");
        if(s.contains("选择本机应用"))return false;
        return s.equals("打开方式")||s.contains("选择")&&
            (s.contains("应用")||s.contains("打开")||s.contains("分身"));
    }
    static boolean valid(int[] hit,int w,int h,int ordinal){
        if(hit==null||(hit.length!=5 && hit.length!=6)||hit[2]!=w||hit[3]!=h||hit[4]<2||hit[4]>99)return false;
        if(ordinal>hit[4])return hit[0]==-1 && hit[1]==-1;
        return hit[0]>0 && hit[0]<w && hit[1]>0 && hit[1]<h;
    }
    static boolean stable(int[] last,int[] hit){
        return last!=null && last.length==hit.length && last[2]==hit[2] && last[3]==hit[3] && (hit.length==5 || last[5]==hit[5]) && last[4]==hit[4] && Math.abs(last[0]-hit[0])<=6 && Math.abs(last[1]-hit[1])<=6;
    }
    static boolean clickable(int[] hit,int expected,int ordinal){
        return ordinal>=1 && ordinal<=expected && hit[4]==expected && hit[0]>0 && hit[1]>0;
    }
}
