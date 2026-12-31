package dev.theancientsouls.ecology;

import dev.theancientsouls.ecology.Ecology.Encounter;
import dev.theancientsouls.equipment.Equipment;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class ResourceOriginTests {
    private static final String BATCH = "resource_origin";

    private static void use(GameTestHelper test, BlockPos target, ItemStack item) {
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        player.setItemInHand(InteractionHand.MAIN_HAND, item);
        var pos = test.absolutePos(target);
        test.useBlock(target, player, new BlockHitResult(pos.getCenter(), Direction.UP, pos, false));
    }

    private static void place(GameTestHelper test, BlockPos target, Block block) {
        test.setBlock(target.below(), Blocks.STONE);
        use(test, target.below(), new ItemStack(block));
        test.assertBlockPresent(block, target);
        origin(test, target, true, Encounter.NONE);
    }

    private static void origin(GameTestHelper test, BlockPos at, boolean placed, Encounter expected) {
        var level = test.getLevel();
        var pos = test.absolutePos(at);
        var state = level.getBlockState(pos);
        test.assertTrue(Ecology.isPlaced(level, pos) == placed && Ecology.encounter(level, pos, state) == expected,
                "wrong origin at " + pos + " " + state + " expected placed=" + placed + " encounter=" + expected);
    }

    @GameTest(template = "den_site", batch = BATCH)
    public static void branchedPistonAndStrippedLogs(GameTestHelper test) {
        var first = new BlockPos(5, 5, 10);
        var center = first.east(15 - (test.absolutePos(first).getX() & 15));
        var beam = center.north();
        var tree = center.south();
        test.setBlock(center.west(), Blocks.STICKY_PISTON.defaultBlockState()
                .setValue(PistonBaseBlock.FACING, Direction.EAST));
        place(test, beam, Blocks.BIRCH_LOG);
        test.setBlock(beam.below(), Blocks.AIR);
        test.setBlock(tree, Blocks.BIRCH_LOG);
        for (var log : List.of(beam, tree)) {
            use(test, log, new ItemStack(Items.IRON_AXE));
            test.assertBlockPresent(Blocks.STRIPPED_BIRCH_LOG, log);
        }
        test.setBlock(center, Blocks.SLIME_BLOCK);
        test.setBlock(center.west(2), Blocks.REDSTONE_BLOCK);
        test.runAfterDelay(6, () -> {
            for (var log : List.of(beam, tree)) {
                test.assertBlockPresent(Blocks.STRIPPED_BIRCH_LOG, log.east());
                origin(test, log, false, Encounter.NONE);
            }
            origin(test, beam.east(), true, Encounter.NONE);
            origin(test, tree.east(), false, Encounter.TREE);
            test.setBlock(center.west(2), Blocks.AIR);
        });
        test.runAfterDelay(12, () -> {
            for (var log : List.of(beam, tree)) {
                test.assertBlockPresent(Blocks.STRIPPED_BIRCH_LOG, log);
                origin(test, log.east(), false, Encounter.NONE);
            }
            origin(test, beam, true, Encounter.NONE);
            origin(test, tree, false, Encounter.TREE);
            test.succeed();
        });
    }

    @GameTest(template = "site", batch = BATCH)
    public static void replacementAndExplosionInOneTick(GameTestHelper test) {
        var level = test.getLevel();
        var log = new BlockPos(6, 5, 7);
        var ore = log.east(2);
        var fruit = log.south(2);
        var replay = fruit.east(2);
        var rock = ore.east(2);
        place(test, log, Blocks.OAK_LOG);
        place(test, ore, Blocks.COAL_ORE);
        place(test, rock, Blocks.IRON_ORE);
        place(test, fruit, Blocks.MELON);
        place(test, replay, Blocks.MELON);
        level.setBlockAndUpdate(test.absolutePos(log), Blocks.BIRCH_LOG.defaultBlockState());
        level.setBlockAndUpdate(test.absolutePos(ore), Blocks.GOLD_ORE.defaultBlockState());
        level.setBlockAndUpdate(test.absolutePos(rock), Blocks.STONE.defaultBlockState());
        origin(test, log, false, Encounter.TREE);
        origin(test, ore, false, Encounter.ORE);
        var pos = test.absolutePos(fruit);
        new Explosion(level, null, pos.getX(), pos.getY(), pos.getZ(), 1, false,
                Explosion.BlockInteraction.DESTROY, List.of(pos, test.absolutePos(replay))).finalizeExplosion(false);
        test.assertBlockPresent(Blocks.AIR, fruit);
        test.assertBlockPresent(Blocks.AIR, replay);
        // The same melon state can come back from growth or from a player's hand.
        level.setBlockAndUpdate(pos, Blocks.MELON.defaultBlockState());
        place(test, replay, Blocks.MELON);
        test.runAfterDelay(2, () -> {
            origin(test, fruit, false, Encounter.CROP);
            origin(test, replay, true, Encounter.NONE);
            origin(test, rock, false, Encounter.NONE);
            test.succeed();
        });
    }

    @GameTest(template = "site", batch = BATCH)
    public static void reloadPrunesOnlyObsoleteOrigins(GameTestHelper test) {
        var level = test.getLevel();
        var log = new BlockPos(9, 5, 9);
        var pos = test.absolutePos(log);
        int sign = (pos.getX() & 15) < 8 ? 1 : -1;
        var empty = log.offset(sign, 0, 0);
        var plot = log.offset(2 * sign, 0, 0);
        place(test, log, Blocks.BIRCH_LOG);
        place(test, empty, Blocks.DIAMOND_ORE);
        place(test, plot, Blocks.PUMPKIN);
        var chunk = level.getChunkAt(pos);
        var saved = chunk.writeAttachmentsToNBT(level.registryAccess());
        test.assertTrue(saved != null && saved.getIntArray(MOD_ID + ":placed_resources").length >= 3,
                "legacy packed position array missing");
        // Block changes without drops or neighbor notifications before chunk promotion.
        level.setBlock(test.absolutePos(empty), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        var crop = test.absolutePos(plot);
        level.setBlock(crop.below(), Blocks.FARMLAND.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(crop, ((CropBlock) Blocks.WHEAT).getStateForAge(6), Block.UPDATE_CLIENTS);
        chunk.readAttachmentsFromNBT(level.registryAccess(), saved);
        Ecology.reload(new ChunkEvent.Load(chunk, false));
        origin(test, log, true, Encounter.NONE);
        origin(test, empty, false, Encounter.NONE);
        origin(test, plot, false, Encounter.NONE);
        use(test, log, new ItemStack(Items.IRON_AXE));
        test.assertBlockPresent(Blocks.STRIPPED_BIRCH_LOG, log);
        origin(test, log, true, Encounter.NONE);
        BoneMealItem.applyBonemeal(new ItemStack(Items.BONE_MEAL), level, crop, null);
        origin(test, plot, false, Encounter.CROP);
        test.succeed();
    }

    @GameTest(template = "site", batch = BATCH)
    public static void silkTouchAndLateDrops(GameTestHelper test) {
        var level = test.getLevel();
        var at = new BlockPos(9, 5, 9);
        var pos = test.absolutePos(at);
        test.setBlock(at.below(), Blocks.STONE);
        test.setBlock(at, Blocks.IRON_ORE);
        origin(test, at, false, Encounter.ORE);
        var pick = Equipment.create("pickaxe", "stone");
        pick.enchant(level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SILK_TOUCH), 1);
        var ore = level.getBlockState(pos);
        var drops = Block.getDrops(ore, level, pos, null, null, pick);
        test.assertTrue(drops.size() == 1 && drops.getFirst().is(Items.IRON_ORE), "intact ore expected");
        level.destroyBlock(pos, false);
        use(test, at.below(), drops.getFirst());
        origin(test, at, true, Encounter.NONE);
        for (var state : List.of(ore, Blocks.DIAMOND_ORE.defaultBlockState())) {
            var late = new BlockDropsEvent(level, pos, state, null, new ArrayList<>(), null, pick);
            late.setCanceled(state == ore);
            Ecology.harvested(late);
            origin(test, at, true, Encounter.NONE);
        }
        level.destroyBlock(pos, true);
        origin(test, at, false, Encounter.NONE);
        var far = new BlockPos(1_800_000, 64, -1_600_000);
        test.assertTrue(Ecology.encounter(level, far, ore) == Encounter.NONE
                && level.getChunkSource().getChunkNow(far.getX() >> 4, far.getZ() >> 4) == null,
                "unloaded ore treated as natural or loaded by the encounter check");
        test.succeed();
    }
}
