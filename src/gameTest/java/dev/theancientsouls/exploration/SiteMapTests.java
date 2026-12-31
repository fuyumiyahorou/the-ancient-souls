package dev.theancientsouls.exploration;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.item.component.MapDecorations;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.saveddata.maps.MapDecorationTypes;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SiteMapTests {
    @GameTest(template = "site", batch = "site_maps")
    public static void cacheBarrelsAndSale(GameTestHelper test) {
        var level = test.getLevel();
        var ruin = test.absolutePos(new BlockPos(3, 2, 3));
        // Other batches leave real tombs in the same overworld. Limit these
        // two sales to the narrow annulus containing our two tagged barrels.
        var tomb = ruin.east();
        var origin = ruin.west(48);
        try {
            level.setBlockAndUpdate(ruin, Blocks.BARREL.defaultBlockState());
            level.setBlockAndUpdate(tomb, Blocks.BARREL.defaultBlockState());
            level.getBlockEntity(ruin).getPersistentData().putBoolean(TheAncientSouls.MOD_ID + ":wayfarer_cache", true);
            level.getBlockEntity(tomb).getPersistentData().putString(TheAncientSouls.MOD_ID + ":shrine", "snow_tomb");
            var sale = SiteMaps.offer(level, origin, 49);
            test.assertTrue(sale != null && tomb.equals(SiteMaps.target(sale.getResult()))
                    && !SiteMaps.obsolete(level, sale.getResult()), "the farther tomb should win");
            var emeralds = new ItemStack(Items.EMERALD, 10);
            var compass = new ItemStack(Items.COMPASS);
            test.assertTrue(!sale.satisfiedBy(emeralds, ItemStack.EMPTY) && sale.take(emeralds, compass)
                    && emeralds.isEmpty() && compass.isEmpty() && sale.getMaxUses() == 8, "bad map price");
            var bought = sale.assemble();
            var firstId = bought.get(DataComponents.MAP_ID);
            var damaged = bought.copy();
            damaged.remove(DataComponents.MAP_DECORATIONS);
            test.assertTrue(SiteMaps.obsolete(level, damaged), "unmarked site on sale");
            var distant = bought.copy();
            distant.set(DataComponents.MAP_ID, MapItem.create(level, tomb.getX() + 1024, tomb.getZ(),
                    (byte)2, true, true).get(DataComponents.MAP_ID));
            test.assertTrue(SiteMaps.obsolete(level, distant), "off-chart marker on sale");
            var original = MapItem.getSavedData(bought, level).save(new CompoundTag(), level.registryAccess());
            test.assertTrue(firstId != null && tomb.equals(SiteMaps.target(bought)), "wrong purchased tomb map");
            level.removeBlock(tomb, false);
            level.setBlockAndUpdate(tomb, Blocks.BARREL.defaultBlockState());
            test.assertTrue(SiteMaps.obsolete(level, sale.getResult()), "replacement barrel inherited tomb identity");
            var next = SiteMaps.offer(level, origin, 49);
            test.assertTrue(next != null, "missing fallback sale");
            var target = SiteMaps.target(next.getResult());
            test.assertTrue(ruin.equals(target), "expected fallback ruin " + ruin + ", got " + target);
            test.assertTrue(!firstId.equals(next.getResult().get(DataComponents.MAP_ID)), "map ID reused");
            test.assertTrue(firstId.equals(bought.get(DataComponents.MAP_ID)) && tomb.equals(SiteMaps.target(bought)),
                    "purchased chart item changed");
            test.assertTrue(original.equals(MapItem.getSavedData(bought, level).save(new CompoundTag(), level.registryAccess())),
                    "purchased map data changed");
            level.removeBlock(ruin, false);
            test.assertTrue(SiteMaps.obsolete(level, next.getResult()) && !SiteMaps.obsolete(level, new ItemStack(Items.MAP)),
                    "dead listing left active or unrelated offer affected");
        } finally {
            level.removeBlock(ruin, false);
            level.removeBlock(tomb, false);
            SiteDirectory.get(level).refresh(level.getChunkAt(ruin));
            SiteDirectory.get(level).refresh(level.getChunkAt(tomb));
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "site_maps")
    public static void chartAtNegativeSeam(GameTestHelper test) {
        for (var at : new BlockPos[]{new BlockPos(-576, 94, -64), new BlockPos(11964556, -58, 5406845),
                new BlockPos(-29_999_681, 80, 29_999_679)}) checkChart(test, at);
        test.succeed();
    }

    private static void checkChart(GameTestHelper test, BlockPos at) {
        var level = test.getLevel();
        var registry = level.registryAccess();
        var chart = SiteMaps.draw(level, new SiteDirectory.Site(at, SiteDirectory.TOMB));
        var copy = ItemStack.parse(registry, chart.save(registry)).orElseThrow();
        var marker = copy.get(DataComponents.MAP_DECORATIONS).decorations().get(SiteMaps.MARKER);
        test.assertTrue(copy.is(Items.FILLED_MAP) && at.equals(SiteMaps.target(copy))
                && Component.translatable("filled_map.the_ancient_souls.snow_tomb").equals(copy.get(DataComponents.ITEM_NAME))
                && marker != null && marker.type().equals(MapDecorationTypes.RED_X)
                && marker.x() == at.getX() && marker.z() == at.getZ(), "bad target after stack reload");
        var map = MapItem.getSavedData(copy, level);
        var saved = MapItemSavedData.load(map.save(new CompoundTag(), registry), registry);
        test.assertTrue(saved.scale == 2 && saved.dimension == Level.OVERWORLD
                && Math.abs(saved.centerX - at.getX()) <= 128 && Math.abs(saved.centerZ - at.getZ()) <= 128,
                "target near world-map seam");
        var viewer = test.makeMockPlayer(GameType.SURVIVAL);
        var state = PlayerState.permanent(viewer).copy();
        viewer.getInventory().setItem(0, copy);
        saved.tickCarriedBy(viewer, copy);
        boolean found = false;
        for (var icon : saved.getDecorations()) if (icon.type().equals(MapDecorationTypes.RED_X)) found = true;
        test.assertTrue(found && state.equals(PlayerState.permanent(viewer)), "marker lost or waystone activated by map");
        copy.set(DataComponents.MAP_DECORATIONS, MapDecorations.EMPTY);
        test.assertTrue(SiteMaps.target(copy) == null && SiteMaps.target(ItemStack.EMPTY) == null,
                "marker-less map got a destination");
    }

    @GameTest(template = "empty", batch = "site_maps")
    public static void directoryBoundsAndReload(GameTestHelper test) {
        var level = test.getLevel();
        var registry = level.registryAccess();
        var origin = new BlockPos(-400008, 72, 199992);
        var at = origin.west(1024).above(28);
        var nearer = origin.east(48);
        var tag = new CompoundTag();
        tag.putLongArray(SiteDirectory.TOMB, new long[]{origin.east(47).asLong(), origin.north(1025).asLong(), at.asLong()});
        tag.putLongArray(SiteDirectory.RUIN, new long[]{nearer.asLong(), origin.east(49).asLong()});
        var source = SiteDirectory.load(tag, registry);
        var index = SiteDirectory.load(source.save(new CompoundTag(), registry), registry);
        var nearest = index.find(level, origin, SiteDirectory.RANGE);
        test.assertTrue(nearest != null && nearest.tomb() && nearest.pos().equals(at)
                && index.valid(level, nearer, SiteDirectory.RUIN) && !index.valid(level, nearer, SiteDirectory.TOMB),
                "directory lost during save or range enforced incorrectly");
        tag.remove(SiteDirectory.TOMB);
        test.assertTrue(nearer.equals(SiteDirectory.load(tag, registry).find(level, origin, SiteDirectory.RANGE).pos()),
                "did not prioritize nearest cache of same kind");
        var edge = origin.offset(30_000_000 - origin.getX(), 0, 0);
        tag.putLongArray(SiteDirectory.RUIN, new long[]{edge.asLong()});
        test.assertTrue(SiteDirectory.load(tag, registry).find(level, edge.west(64), SiteDirectory.RANGE) == null,
                "target beyond world bounds");
        test.assertTrue(SiteMaps.offer(level.getServer().getLevel(Level.NETHER), origin) == null
                && SiteMaps.offer(level, origin) == null, "unexpected map in another dimension or uncharted region");
        for (var pos : new BlockPos[]{origin, at, nearer})
            test.assertTrue(level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null,
                    "survey loaded a distant chunk");
        test.succeed();
    }
}
