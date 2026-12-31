package dev.theancientsouls.gallery;

import dev.theancientsouls.golden.court.CourtViews;
import dev.theancientsouls.golden.tribe.TribalViews;
import dev.theancientsouls.illager.city.CityViews;
import dev.theancientsouls.infernal.fortress.FortressViews;
import dev.theancientsouls.infernal.wild.LairViews;

public final class KingSites {
    private KingSites() {}
    public static void collect() {
        CourtViews.collect();
        TribalViews.collect();
        CityViews.collect();
        FortressViews.collect();
        LairViews.collect();
    }
}
