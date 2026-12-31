package dev.theancientsouls;

import dev.theancientsouls.ecology.Ecology;
import dev.theancientsouls.ecology.Ecology.Encounter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class EcologyTests {
    private static void use(GameTestHelper test, BlockPos target, Item item) {
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item));
        var pos = test.absolutePos(target);
        test.useBlock(target, player, new BlockHitResult(pos.getCenter(), Direction.UP, pos, false));
    }

    private static void expect(GameTestHelper test, BlockPos relative, Encounter kind) {
        var level = test.getLevel();
        var pos = test.absolutePos(relative);
        var state = level.getBlockState(pos);
        var actual = Ecology.encounter(level, pos, state);
        test.assertTrue(actual == kind, state + " at " + relative + " expected " + kind + ", got " + actual);
    }

    @GameTest(template = "empty")
    public static void ecologyOreSaveAndReuse(GameTestHelper test) {
        var level = test.getLevel();
        var at = new BlockPos(2, 1, 2);
        var pos = test.absolutePos(at);
        test.setBlock(at.below(), Blocks.STONE);
        use(test, at.below(), Items.DIAMOND_ORE);
        test.assertBlockPresent(Blocks.DIAMOND_ORE, at);
        expect(test, at, Encounter.NONE);
        var chunk = level.getChunkAt(pos);
        var saved = chunk.writeAttachmentsToNBT(level.registryAccess());
        test.assertTrue(saved != null, "missing placed ore attachment");
        level.destroyBlock(pos, true);
        test.assertTrue(!Ecology.isPlaced(level, pos), "automatic harvest left a mark");
        test.setBlock(at, Blocks.DIAMOND_ORE);
        expect(test, at, Encounter.ORE);
        chunk.readAttachmentsFromNBT(level.registryAccess(), saved);
        expect(test, at, Encounter.NONE);
        level.destroyBlock(pos, false);
        test.runAfterDelay(2, () -> {
            test.assertTrue(!Ecology.isPlaced(level, pos), "no-drop removal left a mark");
            test.setBlock(at, Blocks.OAK_LOG);
            expect(test, at, Encounter.TREE);
            test.succeed();
        });
    }

    @GameTest(template = "site")
    public static void ecologyGrownTrees(GameTestHelper test) {
        var at = new BlockPos(10, 1, 10);
        test.setBlock(at.below(), Blocks.DIRT);
        use(test, at.below(), Items.BIRCH_SAPLING);
        test.assertBlockPresent(Blocks.BIRCH_SAPLING, at);
        for (int i = 0; i < 64 && test.getBlockState(at).is(Blocks.BIRCH_SAPLING); i++)
            use(test, at, Items.BONE_MEAL);
        test.assertBlockPresent(Blocks.BIRCH_LOG, at);
        expect(test, at, Encounter.TREE);
        expect(test, at.above(), Encounter.TREE);
        use(test, at, Items.IRON_AXE);
        test.assertBlockPresent(Blocks.STRIPPED_BIRCH_LOG, at);
        expect(test, at, Encounter.TREE);
        var beam = at.east(2);
        test.setBlock(beam.below(), Blocks.STONE);
        use(test, beam.below(), Items.BIRCH_LOG);
        use(test, beam, Items.IRON_AXE);
        test.assertBlockPresent(Blocks.STRIPPED_BIRCH_LOG, beam);
        expect(test, beam, Encounter.NONE);
        // Exercise the sapling's normal growth path with no item-use snapshots.
        var sapling = at.east(8);
        test.setBlock(sapling.below(), Blocks.DIRT);
        use(test, sapling.below(), Items.BIRCH_SAPLING);
        var level = test.getLevel();
        for (int i = 0; i < 2; i++) {
            var state = test.getBlockState(sapling);
            ((SaplingBlock) state.getBlock()).advanceTree(level, test.absolutePos(sapling), state, level.random);
        }
        test.assertBlockPresent(Blocks.BIRCH_LOG, sapling);
        expect(test, sapling, Encounter.TREE);
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void ecologyCropMaturity(GameTestHelper test) {
        var at = new BlockPos(1, 1, 2);
        test.setBlock(at.below(), Blocks.FARMLAND);
        use(test, at.below(), Items.WHEAT_SEEDS);
        test.assertBlockPresent(Blocks.WHEAT, at);
        expect(test, at, Encounter.NONE);
        for (int i = 0; i < 4; i++) use(test, at, Items.BONE_MEAL);
        expect(test, at, Encounter.CROP);
        test.setBlock(at.east(), Blocks.MELON);
        expect(test, at.east(), Encounter.CROP);
        test.setBlock(at.east(2).below(), Blocks.STONE);
        use(test, at.east(2).below(), Items.MELON);
        test.assertBlockPresent(Blocks.MELON, at.east(2));
        expect(test, at.east(2), Encounter.NONE);
        test.succeed();
    }

    @GameTest(template = "site")
    public static void ecologyStickyPiston(GameTestHelper test) {
        // Place the log in column 15 so both the push and the pull cross a chunk boundary.
        var start = new BlockPos(3, 2, 4);
        var log = start.east(15 - (test.absolutePos(start).getX() & 15));
        var piston = log.west();
        test.setBlock(piston, Blocks.STICKY_PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.EAST));
        test.setBlock(log.below(), Blocks.STONE);
        use(test, log.below(), Items.OAK_LOG);
        test.assertBlockPresent(Blocks.OAK_LOG, log);
        expect(test, log, Encounter.NONE);
        test.setBlock(log.east(), Blocks.IRON_ORE);
        test.setBlock(piston.west(), Blocks.REDSTONE_BLOCK);
        test.runAfterDelay(6, () -> {
            test.assertBlockPresent(Blocks.OAK_LOG, log.east());
            expect(test, log.east(), Encounter.NONE);
            expect(test, log.east(2), Encounter.ORE);
            test.assertTrue(!Ecology.isPlaced(test.getLevel(), test.absolutePos(log)), "push left a ghost");
            test.setBlock(piston.west(), Blocks.AIR);
        });
        test.runAfterDelay(12, () -> {
            test.assertBlockPresent(Blocks.OAK_LOG, log);
            expect(test, log, Encounter.NONE);
            expect(test, log.east(2), Encounter.ORE);
            test.assertTrue(!Ecology.isPlaced(test.getLevel(), test.absolutePos(log.east())), "pull left a ghost");
            test.succeed();
        });
    }
}
