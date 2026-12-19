package local.delta.collector;
public final class PickerWindowChecks {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        String[] ids={"48","0","49","51","52","53"};
        String[] focus={"com.vivo.doubleinstance:48c9915 u0 VBottomSheetDialog type=2",
            "com.vivo.doubleinstance:331a1d8 u0 VBottomSheetDialog type=2",
            "com.vivo.doubleinstance:60ab029 u0 VBottomSheetDialog type=2",
            "abc u0 android/.ResolverActivity","abc u0 custom.rom/.Anything","abc u0 VBottomSheetDialog"};
        for(int i=0;i<ids.length;i++){
            String id=ids[i];
            String block="Display: mDisplayId="+id+" (organized)\n mCurrentFocus=Window{"+focus[i]+"}\n";
            String dump="Display: mDisplayId="+id+"1 (organized)\n isKeyguardShowing=true\n"+block;
            PickerWindow w=PickerWindow.read(dump,id);
            check(w!=null&&w.accepts(new int[]{40,50,1280,720,2,7},0));
            check(PickerWindow.read(dump+" isKeyguardShowing=true",id)==null);
            check(PickerWindow.read(dump+" mAwake=false",id)==null);
        }
        check(PickerWindow.read("","0").w==0);
        check(PickerWindow.read("","9").w==1280);
        check(PickerWindow.read("Display: mDisplayId=9\n cur=720x1280 ","9")==null);
        check(!PickerWindow.read("","9").accepts(new int[]{1,2,1260,2800,2,1},0));
        System.out.println("PickerWindowChecks PASS: 3 original formats, standard, unknown, same title, missing fields, cross-display geometry");
    }
}
