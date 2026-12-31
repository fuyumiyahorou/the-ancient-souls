package dev.theancientsouls.events;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

public enum EventKind {
    HUNT("hunt", Level.OVERWORLD, 1),
    TIDE("tide", Level.NETHER, 2),
    DRIFT("drift", Level.END, 3);

    private final String id;
    private final ResourceKey<Level> dimension;
    private final int stage;

    EventKind(String id, ResourceKey<Level> dimension, int stage) {
        this.id = id;
        this.dimension = dimension;
        this.stage = stage;
    }

    public String id() { return id; }
    public ResourceKey<Level> dimension() { return dimension; }
    public int stage() { return stage; }

    static EventKind byId(String id) {
        for (var kind : values()) if (kind.id.equals(id)) return kind;
        throw new IllegalArgumentException("Unknown event " + id);
    }
}
