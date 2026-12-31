package dev.theancientsouls.gallery;

import dev.theancientsouls.end.city.PalaceViews;
import dev.theancientsouls.end.islands.IslandRuinViews;
import dev.theancientsouls.end.nest.NestViews;

public final class EndSites {
    private EndSites() {}
    public static void collect() {
        PalaceViews.collect();
        NestViews.collect();
        IslandRuinViews.collect();
    }
}
