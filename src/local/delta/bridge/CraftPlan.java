package local.delta.bridge;

/** What the user wants from one idle station. Recipes in order, each with its own spending limit. */
public final class CraftPlan {
    public final String[] recipes;
    public final long[] limits;
    /** State to record for the station when there is nothing to make. */
    public final String idle;

    public CraftPlan(String[] recipes,long[] limits,String idle){
        this.recipes=recipes;this.limits=limits;this.idle=idle;
    }
}
