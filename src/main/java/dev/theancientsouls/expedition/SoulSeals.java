package dev.theancientsouls.expedition;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;

/** Pass the boss's registered origin, not the player's current dimension. */
public final class SoulSeals {
    private SoulSeals() {}

    public static Item forDimension(ResourceKey<Level> dimension) {
        if (dimension==Level.OVERWORLD) return ExpeditionItems.EARTH_SOUL_SEAL.get();
        if (dimension==Level.NETHER) return ExpeditionItems.INFERNAL_SOUL_SEAL.get();
        if (dimension==Level.END) return ExpeditionItems.VOID_SOUL_SEAL.get();
        throw new IllegalArgumentException("No soul seal for "+dimension);
    }
}
