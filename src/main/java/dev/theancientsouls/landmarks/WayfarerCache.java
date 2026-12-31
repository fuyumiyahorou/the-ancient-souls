package dev.theancientsouls.landmarks;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.WorldGenLevel;
import dev.theancientsouls.adventure.cache.CachePlacement;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.storage.loot.LootTable;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** A marked supply barrel belonging to a naturally generated wayfarer ruin. */
public final class WayfarerCache {
    private static final String MARK = MOD_ID + ":wayfarer_cache";
    private static final ResourceKey<LootTable> TEMPERATE = loot("wayfarer_ruin_temperate");
    private static final ResourceKey<LootTable> HOT = loot("wayfarer_ruin_hot");
    private static final ResourceKey<LootTable> COLD = loot("wayfarer_ruin_cold");

    private WayfarerCache() {}

    private static ResourceKey<LootTable> loot(String name) {
        return ResourceKey.create(Registries.LOOT_TABLE,
                ResourceLocation.fromNamespaceAndPath(MOD_ID, "chests/" + name));
    }

    public static void place(WorldGenLevel level, BlockPos pos, WayfarerRuin.Climate climate) {
        if (level == null || pos == null || climate == null) return;
        var barrel = CachePlacement.create(level, pos, Direction.UP);
        if (barrel == null) return;
        ResourceKey<LootTable> table = switch (climate) {
            case TEMPERATE -> TEMPERATE;
            case HOT -> HOT;
            case COLD -> COLD;
        };
        barrel.setLootTable(table, CachePlacement.seed(level.getSeed() ^ pos.asLong()));
        barrel.getPersistentData().putBoolean(MARK, true);
        barrel.setChanged();
    }

    public static boolean isCache(BlockEntity be) {
        return be instanceof BarrelBlockEntity barrel && barrel.getBlockState().is(Blocks.BARREL)
                && barrel.getPersistentData().getBoolean(MARK);
    }
}
