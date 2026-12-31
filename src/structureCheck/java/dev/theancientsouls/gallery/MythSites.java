package dev.theancientsouls.gallery;

import dev.theancientsouls.myth.drakes.RoostViews;
import dev.theancientsouls.myth.east.EastViews;
import dev.theancientsouls.myth.west.sites.WestViews;

public final class MythSites {
    private MythSites() {}

    public static void collect() {
        WestViews.collect();
        EastViews.collect();
        RoostViews.collect();
    }
}
