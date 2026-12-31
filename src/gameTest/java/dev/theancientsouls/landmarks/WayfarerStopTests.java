package dev.theancientsouls.landmarks;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.materials.Materials;
import java.util.Map;
import java.util.HashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.landmarks.WayfarerStop.Kind;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WayfarerStopTests {
    private static final String BATCH="wayfarer_stops";

    private static BlockPos base(GameTestHelper t) {
        var center=t.absolutePos(new BlockPos(16,7,16));
        return center.offset(8-(center.getX()&15),0,8-(center.getZ()&15));
    }

    private static void shelf(GameTestHelper t,BlockPos base) {
        for (var pos:BlockPos.betweenClosed(base.offset(-1,-2,-1),base.offset(1,3,1))) {
            var block=pos.getY()<base.getY()?Blocks.DIRT:pos.getY()==base.getY()?Blocks.GRASS_BLOCK:Blocks.AIR;
            t.getLevel().setBlock(pos,block.defaultBlockState(),2);
        }
    }

    @GameTest(template="den_site",batch=BATCH)
    public static void stopThemesAndContents(GameTestHelper t) {
        var level=t.getLevel();
        int i=-1;
        for (Kind kind:Kind.values()) {
            var pos=base(t).offset(4*i++,0,0);
            shelf(t,pos);
            var untouched=pos.south(2);
            level.setBlock(untouched,Blocks.GOLD_BLOCK.defaultBlockState(),2);
            t.assertTrue(WayfarerStop.build(level,pos,kind),"placement "+kind);
            t.assertTrue(level.getBlockState(untouched).is(Blocks.GOLD_BLOCK),"outside 3x3");
            var supply=pos.north().above();
            if (kind!=Kind.CAMP) {
                var material=kind==Kind.BARK ? Materials.DRY_BRANCHES : Materials.LOOSE_STONES;
                t.assertTrue(level.getBlockState(supply).is(material.get()) && level.getBlockEntity(supply)==null
                        && !WayfarerStop.build(level,pos,kind),"missing harvest or duplicate site "+kind);
                // Emulate a previously generated unopened barrel. Its old loot must still resolve.
                level.setBlock(supply,Blocks.BARREL.defaultBlockState(),2);
                ((BarrelBlockEntity)level.getBlockEntity(supply)).setLootTable(kind.table,123L);
            }
            var barrel=(BarrelBlockEntity)level.getBlockEntity(supply);
            t.assertTrue(barrel!=null && !WayfarerRuin.isCache(barrel)
                    && kind.table.equals(barrel.getLootTable()) && barrel.getLootTableSeed()!=0,"cache identity "+kind);
            if (kind==Kind.CAMP) t.assertTrue(barrel.hasCustomName()
                    && kind.name.equals(barrel.getPersistentData().getString("the_ancient_souls:wayfarer_stop")),
                    "camp identity");
            Map<String,Integer> stock=new HashMap<>();
            for (int slot=0;slot<barrel.getContainerSize();slot++) {
                var stack=barrel.removeItemNoUpdate(slot);
                if (!stack.isEmpty()) stock.merge(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(),stack.getCount(),Integer::sum);
            }
            switch(kind) {
                case BARK -> {
                    t.assertTrue(level.getBlockState(pos.east().above()).is(Blocks.STRIPPED_OAK_LOG),"peeled trunk");
                    contents(t,stock,"minecraft:stick","the_ancient_souls:bark_strip");
                }
                case DIG -> {
                    t.assertTrue(level.isEmptyBlock(pos) && level.getBlockState(pos.east().above()).is(Blocks.GRAVEL),"test pit");
                    contents(t,stock,"the_ancient_souls:stone_blank","minecraft:flint");
                }
                case CAMP -> {
                    var fire=level.getBlockState(pos.west().above());
                    t.assertTrue(fire.is(Blocks.CAMPFIRE) && !fire.getValue(CampfireBlock.LIT)
                            && level.getBlockState(pos.east().above()).is(Blocks.ORANGE_CARPET),"cold fire and bedroll");
                    contents(t,stock,"minecraft:baked_potato","minecraft:charcoal");
                }
            }
            t.assertTrue(barrel.getLootTable()==null && barrel.isEmpty() && barrel.getItem(0).isEmpty()
                    && !WayfarerStop.build(level,pos,kind),"stop cannot refill or replace "+kind);
        }
        t.succeed();
    }

    private static void contents(GameTestHelper t,Map<String,Integer> stock,String main,String extra) {
        int n=stock.getOrDefault(main,0);
        t.assertTrue(stock.size()==2 && n>=1 && n<=2 && stock.getOrDefault(extra,0)==1,"supplies "+stock);
    }

    @GameTest(template="den_site",batch=BATCH)
    public static void stopDryFootprintBeforeWrite(GameTestHelper t) {
        var level=t.getLevel();
        var origin=base(t);
        shelf(t,origin);
        var edge=origin.south().east().above();
        var cache=origin.north().above();
        for (var obstacle:new net.minecraft.world.level.block.Block[]{Blocks.WATER,Blocks.LAVA,Blocks.DIAMOND_ORE,
                Blocks.OAK_LOG,Blocks.OAK_PLANKS,Blocks.BARREL}) {
            level.setBlock(edge,obstacle.defaultBlockState(),2);
            t.assertTrue(!WayfarerStop.build(level,origin,Kind.DIG)
                    && level.isEmptyBlock(cache) && level.getBlockState(edge).is(obstacle)
                    && level.getBlockState(origin).is(Blocks.GRASS_BLOCK),"changed blocked footprint "+obstacle);
        }
        var barrel=(BarrelBlockEntity)level.getBlockEntity(edge);
        barrel.setItem(0,new ItemStack(Items.DIAMOND));
        t.assertTrue(!WayfarerStop.build(level,origin,Kind.CAMP) && barrel.getItem(0).is(Items.DIAMOND),"occupied barrel");
        level.setBlock(edge,Blocks.AIR.defaultBlockState(),2);
        level.setBlock(origin.below(),Blocks.WATER.defaultBlockState(),2);
        t.assertTrue(!WayfarerStop.build(level,origin,Kind.DIG) && level.isEmptyBlock(cache),"water under pit");
        t.assertTrue(!WayfarerStop.build(level,origin.west(8),Kind.BARK),"chunk edge");
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void stopBiomeAndGeology(GameTestHelper t) {
        var registry=t.getLevel().registryAccess().registryOrThrow(Registries.BIOME);
        var grass=Blocks.GRASS_BLOCK.defaultBlockState();
        t.assertTrue(WayfarerStop.theme(registry.getHolderOrThrow(Biomes.PLAINS),grass)==Kind.CAMP
                && WayfarerStop.theme(registry.getHolderOrThrow(Biomes.FOREST),grass)==Kind.BARK
                && WayfarerStop.theme(registry.getHolderOrThrow(Biomes.DESERT),Blocks.SAND.defaultBlockState())==Kind.DIG
                && WayfarerStop.theme(registry.getHolderOrThrow(Biomes.PLAINS),Blocks.STONE.defaultBlockState())==Kind.DIG,
                "local themes");
        for (var biome:java.util.List.of(Biomes.OCEAN,Biomes.RIVER,Biomes.MUSHROOM_FIELDS,Biomes.DEEP_DARK))
            t.assertTrue(WayfarerStop.theme(registry.getHolderOrThrow(biome),grass)==null,"excluded "+biome);
        t.succeed();
    }
}
