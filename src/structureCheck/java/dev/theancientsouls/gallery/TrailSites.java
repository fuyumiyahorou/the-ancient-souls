package dev.theancientsouls.gallery;

import dev.theancientsouls.adventure.cache.AnnexViews;
import dev.theancientsouls.landmarks.WayfarerViews;
import dev.theancientsouls.travel.VillageViews;

public final class TrailSites {
    private TrailSites() {}
    public static void collect() {
        WayfarerViews.collect();
        VillageViews.collect();
        AnnexViews.collect();
    }
}
