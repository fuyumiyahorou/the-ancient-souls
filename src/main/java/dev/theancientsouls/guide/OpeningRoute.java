package dev.theancientsouls.guide;

import java.util.List;
import static dev.theancientsouls.guide.Milestone.*;

/** Optional reading order. All of these goals are observations in the original guide word. */
public enum OpeningRoute {
    TOOLS("tools",STONE,FIBER,TABLE,AXE,WOOD,PICK),
    CAMP("camp",FIRE,CLAY,FLASK,WATER,CLEAN,BED),
    LIFE("life",BANDAGE,SOUL,SKILL,PERK),
    TRAILS("trails",PACK,WAYSTONE,TRAVEL);

    public final String key;
    public final List<Milestone> steps;
    private final long mask;

    OpeningRoute(String key,Milestone... steps) {
        this.key=key;
        this.steps=List.of(steps);
        long value=0;
        for (var step:steps) {
            if (!step.done(step.bit(),0,0) || (value&step.bit())!=0)
                throw new IllegalArgumentException("Opening route goal "+step);
            value|=step.bit();
        }
        mask=value;
    }

    public long progress(long bits) { return bits&mask; }
    public int count(long bits) { return Long.bitCount(progress(bits)); }

    /** No prerequisite locks. A player can discover the last goal before the first. */
    public Milestone next(long bits) {
        for (var step:steps) if (!step.done(bits,0,0)) return step;
        return null;
    }
}
