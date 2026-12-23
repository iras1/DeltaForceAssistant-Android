package local.delta.collector;

/** One candidate. Only a dispatched scroll and a fresh, readable list can count toward the end. */
final class RecipeSearch {
    enum Move { WAIT, SELECT, TO_TOP, NEXT_PAGE, EXHAUSTED }
    private Move scroll;
    private String before="";
    private long movedAt;
    private boolean descending,uncertain;
    private int unchanged;
    void pauseFor(long delay){if(scroll!=null)movedAt+=delay;}

    Move step(CraftView v,long captured){
        String rows=v.rowsKey();
        if(rows.isEmpty())return Move.WAIT;
        if(scroll!=null){
            boolean same=rows.equals(before);
            if(captured-movedAt<(same?1500:scroll==Move.TO_TOP?750:450))return Move.WAIT;
            if(same && !uncertain)unchanged++;
            if(!same)unchanged=0;
            boolean top=scroll==Move.TO_TOP;
            scroll=null;
            if(top && (same && !uncertain || v.top)){
                descending=true;
                unchanged=0;
            }
        }
        if(v.matchingRow()!=null)return Move.SELECT;
        if(unchanged>=2)return Move.EXHAUSTED;
        if(v.top)descending=true;
        return descending?Move.NEXT_PAGE:Move.TO_TOP;
    }
    void sent(Move move,CraftView verified,long now,Pending.Send result){
        if(move!=Move.TO_TOP && move!=Move.NEXT_PAGE)throw new IllegalArgumentException("not a scroll");
        if(result==Pending.Send.NOT_SENT)return;
        scroll=move;
        uncertain=result==Pending.Send.UNKNOWN;
        before=verified.rowsKey();movedAt=now;
    }
}
