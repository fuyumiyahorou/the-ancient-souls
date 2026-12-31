package dev.theancientsouls.ecology;

import dev.theancientsouls.TheAncientSouls;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class ChimeskateTests {
    private static Chimeskate skate(GameTestHelper test, BlockPos at) {
        var mob = Chimeskate.TYPE.get().create(test.getLevel());
        mob.setPos(at.getBottomCenter());
        mob.setPersistenceRequired();
        return mob;
    }

    @GameTest(template = "site", batch = "chimeskate_end")
    public static void biomeDensityAndDrops(GameTestHelper test) {
        var level = test.getLevel();
        var type = Chimeskate.TYPE.get();
        var biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
        for (var key : List.of(Biomes.END_HIGHLANDS, Biomes.END_MIDLANDS, Biomes.END_BARRENS,
                Biomes.THE_END, Biomes.PLAINS)) {
            boolean listed = biomes.getOrThrow(key).getMobSettings().getMobs(MobCategory.MONSTER).unwrap()
                .stream().anyMatch(e -> e.type == type);
            test.assertTrue(listed == !(key.equals(Biomes.THE_END) || key.equals(Biomes.PLAINS)),
                "spawn list " + key);
        }
        BlockPos pos = test.absolutePos(new BlockPos(9, 5, 9));
        level.setBlock(pos.below(), Blocks.END_STONE.defaultBlockState(), 2);
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
        level.setBlock(pos.above(), Blocks.AIR.defaultBlockState(), 2);
        test.assertTrue(!Chimeskate.naturalSite(level, pos), "overworld admitted an End glider");
        var mob = skate(test, pos);
        test.assertTrue(mob.isNoGravity() && level.addFreshEntity(mob)
            && !Chimeskate.alone(level, pos.east(18)) && Chimeskate.alone(level, pos.east(24)),
            "flight or density");
        mob.hurt(level.damageSources().genericKill(), 1000);
        int membrane = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2)).stream()
            .map(ItemEntity::getItem).filter(stack -> stack.is(Items.PHANTOM_MEMBRANE))
            .mapToInt(stack -> stack.getCount()).sum();
        test.assertTrue(membrane >= 1 && membrane <= 2, "missing light membrane");
        test.succeed();
    }

    @GameTest(template = "site", batch = "chimeskate_end")
    public static void crystalOriginsSurvivePistons(GameTestHelper test) {
        var level = test.getLevel();
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        var start = new BlockPos(3, 2, 4);
        var block = start.east(15 - (test.absolutePos(start).getX() & 15));
        var pos = test.absolutePos(block);
        var piston = block.west();
        test.setBlock(piston, Blocks.STICKY_PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.EAST));
        test.setBlock(block.below(), Blocks.STONE);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.AMETHYST_BLOCK));
        test.useBlock(block.below(), player, new BlockHitResult(pos.below().getCenter(), Direction.UP, pos.below(), false));
        test.assertBlockPresent(Blocks.AMETHYST_BLOCK, block);
        test.assertTrue(Ecology.isPlaced(level, pos), "hand-placed crystal was not tracked");
        test.setBlock(block.east(), Blocks.AMETHYST_BLOCK);
        test.setBlock(piston.west(), Blocks.REDSTONE_BLOCK);
        test.runAfterDelay(6, () -> {
            test.assertBlockPresent(Blocks.AMETHYST_BLOCK, block.east());
            test.assertBlockPresent(Blocks.AMETHYST_BLOCK, block.east(2));
            test.assertTrue(!Ecology.isPlaced(level, pos)
                    && Ecology.encounter(level, pos.east(), level.getBlockState(pos.east())) == Ecology.Encounter.NONE
                    && Ecology.encounter(level, pos.east(2), level.getBlockState(pos.east(2))) == Ecology.Encounter.CRYSTAL,
                "push across the chunk boundary mixed up two crystal origins");
            test.setBlock(piston.west(), Blocks.AIR);
        });
        test.runAfterDelay(12, () -> {
            test.assertBlockPresent(Blocks.AMETHYST_BLOCK, block);
            test.assertTrue(Ecology.isPlaced(level, pos) && !Ecology.isPlaced(level, pos.east()), "pull lost crystal origin");
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.AMETHYST_CLUSTER));
            test.useBlock(block, player, new BlockHitResult(pos.getCenter(), Direction.UP, pos, false));
            test.assertBlockPresent(Blocks.AMETHYST_CLUSTER, block.above());
            test.assertTrue(Ecology.isPlaced(level, pos.above()), "placed cluster counted as grown");
            level.destroyBlock(pos.above(), true);
            test.assertTrue(!Ecology.isPlaced(level, pos.above()), "removed cluster left stale origin");
            for (var bud : List.of(Blocks.SMALL_AMETHYST_BUD, Blocks.MEDIUM_AMETHYST_BUD,
                    Blocks.LARGE_AMETHYST_BUD, Blocks.AMETHYST_CLUSTER, Blocks.BUDDING_AMETHYST)) {
                test.assertTrue(Ecology.encounter(level, pos.above(), bud.defaultBlockState()) == Ecology.Encounter.CRYSTAL,
                    "unmarked crystal did not qualify: " + bud);
            }
            test.succeed();
        });
    }

    @GameTest(template = "site", batch = "chimeskate_end")
    public static void provocationSwipeAndReload(GameTestHelper test) {
        var level = test.getLevel();
        BlockPos pos = test.absolutePos(new BlockPos(9, 5, 9));
        var mob = skate(test, pos);
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        player.setPos(pos.east(4).getBottomCenter());
        for (int step = 0; step <= 4; step++) for (int y = 0; y <= 2; y++)
            level.setBlock(pos.east(step).above(y), Blocks.AIR.defaultBlockState(), 2);
        test.assertTrue(level.addFreshEntity(mob), "resident missing");
        Ecology.disturb(level, pos.west(), player, Ecology.Encounter.CRYSTAL);
        test.assertTrue(mob.getTarget() == null, "overworld crystal provoked a glider");
        Chimeskate.disturbNearby(level, pos.west(), player);
        Chimeskate.disturbNearby(level, pos.west(), player);
        test.assertTrue(level.getEntitiesOfClass(Chimeskate.class, new AABB(pos).inflate(10)).size() == 1,
            "harvest created more gliders");
        test.assertTrue(mob.getTarget() == player && mob.beginSwipe(player)
            && mob.swipeCooldown() == 100 && !mob.beginSwipe(player), "crystal disturbance or swipe limit");
        var saved = mob.saveWithoutId(new CompoundTag());
        var copy = skate(test, pos);
        copy.load(saved);
        test.assertTrue(copy.isNoGravity() && copy.swipeCooldown() == 100
            && !copy.beginSwipe(player), "reload reset the swipe");
        test.succeed();
    }
}
