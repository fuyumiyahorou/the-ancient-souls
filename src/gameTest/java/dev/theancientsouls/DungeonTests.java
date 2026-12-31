package dev.theancientsouls;

import dev.theancientsouls.equipment.GearPolicy;
import dev.theancientsouls.landmarks.Landmarks;
import dev.theancientsouls.materials.Materials;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class DungeonTests {
    private static BlockPos ground(GameTestHelper test) {
        ServerLevel world = test.getLevel();
        var center = test.absolutePos(new BlockPos(12, 12, 12));
        var o = center.offset(8 - (center.getX() & 15), 0, 8 - (center.getZ() & 15));
        for (var p : BlockPos.betweenClosed(o.offset(-7, -8, -7), o.offset(7, 6, 7))) {
            world.setBlock(p, (p.getY() < o.getY() ? Blocks.STONE : Blocks.AIR).defaultBlockState(), 2);
        }
        return o;
    }

    private static boolean place(ServerLevel world, BlockPos o, String key) {
        var reg = world.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE);
        var id = ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID, key + "_dungeon");
        var feature = reg.get(id);
        return feature != null && feature.place(world, world.getChunkSource().getGenerator(), world.random, o);
    }

    @GameTest(template = "site")
    public static void dungeonFootprint(GameTestHelper test) {
        var world = test.getLevel();
        var o = ground(test);
        var sentinel = o.offset(-7, -1, -7);
        var obstacle = o.offset(7, -5, 7);
        for (var block : new net.minecraft.world.level.block.Block[]{
                Blocks.CHEST, Blocks.WATER, Blocks.BEDROCK, Blocks.DIAMOND_ORE, Blocks.STONE_BRICKS}) {
            world.setBlock(obstacle, block.defaultBlockState(), 2);
            test.assertTrue(!place(world, o, "snow_tomb") && world.getBlockState(obstacle).is(block)
                    && world.getBlockState(sentinel).is(Blocks.STONE), "partial placement over " + block);
        }
        world.setBlock(obstacle, Blocks.GRANITE.defaultBlockState(), 2);
        world.setBlock(o.below(8), Blocks.DIAMOND_ORE.defaultBlockState(), 2);
        world.setBlock(o.south(7).below(2), Blocks.AIR.defaultBlockState(), 2);
        test.assertTrue(!place(world, o, "snow_tomb"), "floating entrance");
        world.setBlock(o.south(7).below(2), Blocks.DIRT.defaultBlockState(), 2);
        test.assertTrue(place(world, o, "snow_tomb") && world.getBlockState(o.below(8)).is(Blocks.DIAMOND_ORE),
                "solid natural foundation should be preserved");
        test.succeed();
    }

    @GameTest(template = "site")
    public static void tombRoutesAndLoot(GameTestHelper test) {
        var world = test.getLevel();
        var o = ground(test);
        test.assertTrue(place(world, o, "snow_tomb"), "snow dungeon missing");
        for (int i = 1; i <= 6; i++) {
            BlockPos stair = o.offset(0, -i, 7 - i);
            var step = world.getBlockState(stair);
            test.assertTrue(step.is(Blocks.DEEPSLATE_BRICK_STAIRS) && step.getValue(StairBlock.FACING) == Direction.SOUTH
                    && world.isEmptyBlock(stair.above()) && world.isEmptyBlock(stair.above(2))
                    && world.isEmptyBlock(stair.above(3)), "blocked return stair " + i);
        }
        var hatch = o.offset(-6, 0, -1);
        test.assertTrue(world.getBlockState(hatch).is(Blocks.SPRUCE_TRAPDOOR), "missing western escape");
        for (int i = 1; i <= 6; i++) {
            var rung = world.getBlockState(hatch.below(i));
            test.assertTrue(rung.is(Blocks.LADDER) && rung.getValue(net.minecraft.world.level.block.LadderBlock.FACING)
                    == Direction.SOUTH && rung.canSurvive(world, hatch.below(i)), "broken ladder at " + i);
        }
        for (var feet : java.util.List.of(hatch.south().below(6), hatch.south().above()))
            test.assertTrue(world.isEmptyBlock(feet) && world.isEmptyBlock(feet.above()), "blocked ladder exit");
        var main = o.offset(0, -6, -5);
        var summon = main.south(2);
        test.assertTrue(summon.equals(Landmarks.challengeOrigin(world, main)) && world.isEmptyBlock(main.above())
                && world.isEmptyBlock(summon.above()) && world.isEmptyBlock(summon.above(2))
                && world.isEmptyBlock(summon.above(3)), "blocked shrine");
        var trap = (DispenserBlockEntity)world.getBlockEntity(o.offset(6, -6, 3));
        test.assertTrue(trap.getItem(0).is(Items.ARROW) && world.getBlockState(o.offset(5, -6, 3))
                .is(Blocks.STONE_PRESSURE_PLATE), "unarmed passage");
        for (int x = -5; x <= 5; x++) {
            var passage = o.offset(x, -6, 5);
            test.assertTrue(world.isEmptyBlock(passage) && world.isEmptyBlock(passage.above()), "no bypass");
        }
        var supply = o.offset(-5, -6, 1);
        var vault = o.offset(5, -6, 6);
        test.assertTrue(Landmarks.challengeOrigin(world, supply) == null && Landmarks.challengeOrigin(world, vault) == null,
                "side loot activated boss");
        var provisions = (BarrelBlockEntity)world.getBlockEntity(supply);
        var prizes = (BarrelBlockEntity)world.getBlockEntity(vault);
        test.assertTrue(provisions.countItem(Items.AMETHYST_SHARD) == 1
                && prizes.countItem(Materials.FROST_IRON_INGOT.get()) > 0, "loot not available");
        for (int slot = 0; slot < prizes.getContainerSize(); slot++)
            test.assertTrue(!GearPolicy.disabled(prizes.getItem(slot)), "disabled equipment in vault");
        prizes.clearContent();
        var data = prizes.saveWithFullMetadata(world.registryAccess());
        var reloaded = (BarrelBlockEntity)BlockEntity.loadStatic(vault, prizes.getBlockState(), data, world.registryAccess());
        test.assertTrue(reloaded != null && reloaded.getLootTable() == null && reloaded.isEmpty()
                && !place(world, o, "snow_tomb"), "loot reset after reload or repeated placement");
        test.succeed();
    }
}
