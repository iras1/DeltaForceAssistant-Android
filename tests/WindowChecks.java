package local.delta.collector;

final class WindowChecks {
    public static void main(String[] args){
        int[] first={30,40,100,100,2,1};
        if(PickerEvidence.stable(first,new int[]{30,40,200,100,2,1})
                || PickerEvidence.stable(first,new int[]{30,40,100,200,2,1})
                || !PickerEvidence.stable(first,new int[]{31,42,100,100,2,1})
                || PickerEvidence.stable(first,new int[]{30,40,100,100,2,2})
                || PickerEvidence.stable(first,new int[]{30,40,100,100,3,1})
                || PickerEvidence.valid(first,200,100,1)
                || PickerEvidence.clickable(first,2,0)
                || PickerEvidence.clickable(first,3,2)
                || !PickerEvidence.clickable(first,2,2))throw new AssertionError();
        System.out.println("9 chooser, order and search checks passed");
    }
}
