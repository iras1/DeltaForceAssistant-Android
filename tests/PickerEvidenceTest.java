package local.delta.collector;
public final class PickerEvidenceTest {
    static void check(boolean condition){if(!condition)throw new AssertionError();}
    public static void main(String[] args){
        int[] gone={-1,-1,1280,720,2}, old={900,420,1280,720,3}, two={400,420,1280,720,2};
        check(PickerEvidence.valid(gone,1280,720,3));
        check(!PickerEvidence.valid(gone,1280,720,2));
        check(!PickerEvidence.valid(two,1280,720,3));
        check(!PickerEvidence.stable(old,gone));
        check(PickerEvidence.stable(gone,gone));
        check(!PickerEvidence.clickable(gone,3,3));
        check(!PickerEvidence.clickable(two,3,2));
        check(!PickerEvidence.clickable(two,0,0));
        check(PickerEvidence.clickable(two,2,2));
        check(!PickerEvidence.valid(two,720,1280,2));
        check(!PickerEvidence.stable(null,two));
        check(PickerEvidence.stable(two,new int[]{416,407,1280,720,2}));
        check(!PickerEvidence.stable(two,new int[]{417,420,1280,720,2}));
        check(PickerEvidence.stable(new int[]{400,420,1080,2400,2,7},new int[]{424,420,1080,2400,2,7}));
        check(!PickerEvidence.stable(new int[]{400,420,1080,2400,2,7},new int[]{401,420,1080,2400,2,8}));
        check(PickerEvidence.heading("选择要使用的应用"));
        check(PickerEvidence.heading("选择分身"));
        check(PickerEvidence.heading("打开方式"));
        check(!PickerEvidence.heading("允许跳转？"));
        check(!PickerEvidence.heading("选择本机应用"));
        check(!PickerEvidence.heading(null));
        System.out.println("21 checks passed");
    }
}
