package dev.theancientsouls.adventure.frontier;

import net.minecraft.world.level.block.state.BlockState;

/** Coordinates are relative to the ground block at the site centre. The caller supplies
 * the foundation and air above it, and clips these same instructions for each chunk. */
public final class FrontierLayout {
    private FrontierLayout() {}

    public interface Sink {
        void block(int x,int y,int z,BlockState state);
        void guard(int x,int y,int z,int index);
        void loot(int x,int y,int z,int index);
    }

    public static void build(FrontierSite site,Sink sink) {
        FrontierPlan plan=switch(site.kind()) {
            case 0 -> new BrokenSpanPlan();
            case 1 -> new BelfryPlan();
            case 2 -> new WeavingPlan();
            case 3 -> new TideCourtPlan();
            case 4 -> new SignalPlan();
            case 5 -> new StoneLabyrinthPlan();
            default -> throw new IllegalArgumentException("Unknown frontier kind "+site.kind());
        };
        plan.build(site.seed(),sink);
    }
}
