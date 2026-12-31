package dev.theancientsouls.cartography;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceLocation;

/** One client session. Publish complete lists only, expire stale data without waiting for a reply. */
final class MarkerInbox {
    private static final int REFRESH = 100, TIMEOUT = 100, EXPIRE = 200;
    private ResourceLocation dimension;
    private MarkerIndex shown = MarkerIndex.EMPTY;
    private ArrayList<MapMarkers.Mark> building;
    private int sequence, index;
    private long lastPage, published;

    void begin(ResourceLocation dimension,int sequence,long now) {
        if (!dimension.equals(this.dimension)) shown = MarkerIndex.EMPTY;
        this.dimension = dimension;
        this.sequence = sequence;
        index = 0;
        building = new ArrayList<>();
        lastPage = now;
    }

    void tick(long now) {
        if (now-lastPage >= TIMEOUT) building = null;
        if (now-published >= EXPIRE) shown = MarkerIndex.EMPTY;
    }

    boolean due(long now,boolean opening) {
        tick(now);
        return building == null && (opening || dimension == null || now-published >= REFRESH);
    }

    boolean accept(MapMarkers.Page page,long now) {
        tick(now);
        if (building == null || sequence != page.sequence() || index != page.index()
                || !page.dimension().equals(dimension) || index >= MapMarkers.MAX_PAGES) return false;
        building.addAll(page.marks());
        lastPage = now;
        index++;
        if (page.last()) {
            shown = new MarkerIndex(building);
            published = now;
            building = null;
        }
        return true;
    }

    MarkerIndex snapshot() { return shown; }
    List<MapMarkers.Mark> visible() { return shown.all(); }
}
