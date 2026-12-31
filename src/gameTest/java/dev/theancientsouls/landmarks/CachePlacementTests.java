package dev.theancientsouls.landmarks;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.adventure.cache.CachePlacement;
import dev.theancientsouls.expedition.DelveBattlePressure;
import dev.theancientsouls.expedition.WorldPressure;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CachePlacementTests {
    private static final String[] TABLES = {"wayfarer_ruin_cold","snow_tomb","dungeon_supplies",
            FrontierRuin.CITY,FrontierRuin.CROSSING};

    private static BarrelBlockEntity place(ServerLevel level, BlockPos at, int kind) {
        var rng = RandomSource.create(at.asLong());
        switch (kind) {
            case 0 -> WayfarerCache.place(level, at, WayfarerRuin.Climate.COLD);
            case 1 -> Landmarks.relic(level, at, rng, Landmarks.Site.TOMB, false);
            case 2 -> Dungeon.store(level, at, rng, TABLES[kind]);
            default -> new FrontierRuin(TABLES[kind]).store(level, at, rng);
        }
        return (BarrelBlockEntity)level.getBlockEntity(at);
    }

    private static BarrelBlockEntity reload(ServerLevel level, BarrelBlockEntity original) {
        var at = original.getBlockPos();
        var data = original.saveWithFullMetadata(level.registryAccess());
        var restored = (BarrelBlockEntity)BlockEntity.loadStatic(at,level.getBlockState(at),data,level.registryAccess());
        level.removeBlockEntity(at);
        level.setBlockEntity(restored);
        return restored;
    }

    @GameTest(template="site",batch="saved_supply")
    public static void milestoneBetweenPlacementAndFirstOpen(GameTestHelper t) {
        var level = t.getLevel();
        var first = t.makeMockPlayer(GameType.SURVIVAL);
        var second = t.makeMockPlayer(GameType.SURVIVAL);
        var start = t.absolutePos(new BlockPos(8,5,8));
        try (var isolated = new DelveBattlePressure(level)) {
            long[] seeds = new long[TABLES.length];
            t.assertTrue(WorldPressure.stage(level)==0 && CachePlacement.seed(0)!=0,"initial stage or unset seed");
            for (int i=0;i<TABLES.length;i++) {
                var cache = place(level,start.east(i),i);
                seeds[i] = cache.getLootTableSeed();
                t.assertTrue(seeds[i]!=0 && cache.getLootTable().location().getPath().equals("chests/"+TABLES[i]),
                        "unexpected initial loot "+i);
            }
            for (int i=0;i<8;i++) WorldPressure.record(level,"boss","cache_"+i,5);
            for (String category : new String[]{"special","elite"})
                for (int i=0;i<4;i++) WorldPressure.record(level,category,"cache_"+i,3);
            t.assertTrue(WorldPressure.stage(level)==3,"stage IV not reached");
            for (int i=0;i<TABLES.length;i++) {
                var at = start.east(i);
                var cache = reload(level, (BarrelBlockEntity)level.getBlockEntity(at));
                var fresh = place(level,at.south(3),i);
                String base = "chests/"+TABLES[i];
                t.assertTrue(fresh.getLootTable().location().getPath().equals(i<2 ? base : base+"_advanced"),
                        "new cache used wrong stage "+i);
                t.assertTrue(place(level,at,i)==cache && cache.getLootTableSeed()==seeds[i]
                        && cache.getLootTable().location().getPath().equals(base),"retroactive upgrade "+i);
                t.assertTrue(Landmarks.upgrade(cache)==(i>=2) && !Landmarks.upgrade(cache)
                        && cache.getLootTableSeed()==seeds[i]
                        && cache.getLootTable().location().getPath().equals(i<2 ? base : base+"_advanced"),
                        "revisit changed seed, upgraded a shrine or rolled twice "+i);
                first.setPos(at.getCenter());
                second.setPos(at.getCenter());
                var a = cache.createMenu(1,first.getInventory(),first);
                t.assertTrue(a!=null && cache.getLootTable()==null && !cache.isEmpty(),"first open "+i);
                var b = cache.createMenu(2,second.getInventory(),second);
                t.assertTrue(b!=null,"second open "+i);
                for (int slot=0;slot<cache.getContainerSize();slot++) {
                    a.getSlot(slot).remove(999);
                    t.assertTrue(!b.getSlot(slot).hasItem(),"independent player roll "+i);
                }
                a.removed(first);
                b.removed(second);
                level.setBlock(at,level.getBlockState(at).setValue(BarrelBlock.FACING,Direction.EAST),2);
                var spent = reload(level,cache);
                var replay = place(level,at,i);
                t.assertTrue(replay==spent && !Landmarks.upgrade(spent) && replay.getLootTable()==null && replay.isEmpty()
                        && replay.getBlockState().getValue(BarrelBlock.FACING)==Direction.EAST,
                        "opened cache reset "+i);
                t.assertTrue(!fresh.isEmpty(),"empty upgraded table "+i);
                fresh.clearContent();
            }
        }
        t.succeed();
    }
}
