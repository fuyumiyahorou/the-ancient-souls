package dev.theancientsouls.ecology;

import dev.theancientsouls.TheAncientSouls;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class CragplumeTests {
    private static Cragplume bird(GameTestHelper test, BlockPos pos) {
        var bird = Cragplume.TYPE.get().create(test.getLevel());
        bird.setPos(pos.getBottomCenter());
        bird.setPersistenceRequired();
        return bird;
    }

    @GameTest(template = "site", batch = "cragplume_cliff")
    public static void ledgeSpawnAndDrops(GameTestHelper test) {
        var world = test.getLevel();
        var type = Cragplume.TYPE.get();
        var registry = world.registryAccess().registryOrThrow(Registries.BIOME);
        for (var biome : List.of(Biomes.SNOWY_SLOPES, Biomes.JAGGED_PEAKS, Biomes.FROZEN_PEAKS,
                Biomes.STONY_PEAKS, Biomes.PLAINS)) {
            boolean listed = registry.getOrThrow(biome).getMobSettings().getMobs(MobCategory.MONSTER).unwrap()
                .stream().anyMatch(e -> e.type == type);
            test.assertTrue(listed == !biome.equals(Biomes.PLAINS), "spawn list " + biome);
        }
        var base = test.absolutePos(new BlockPos(9, 5, 9));
        var pos = new BlockPos(base.getX(), 120, base.getZ());
        test.assertTrue(world.hasChunkAt(pos) && world.hasChunkAt(pos.east(3)), "test ledge chunk absent");
        world.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 2);
        world.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
        world.setBlock(pos.above(), Blocks.AIR.defaultBlockState(), 2);
        for (int y = -4; y <= 1; y++) world.setBlock(pos.east(3).offset(0, y, 0), Blocks.AIR.defaultBlockState(), 2);
        test.assertTrue(Cragplume.cliff(world, pos), "open stone ledge rejected");
        world.setBlock(pos.below(), Blocks.SNOW_BLOCK.defaultBlockState(), 2);
        test.assertTrue(!Cragplume.cliff(world, pos), "snow shelf accepted");
        world.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 2);
        var one = bird(test, pos);
        test.assertTrue(world.addFreshEntity(one) && !Cragplume.alone(world, pos.east(20))
            && Cragplume.alone(world, pos.east(32)), "nest density");
        one.hurt(world.damageSources().genericKill(), 1000);
        var drops = world.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(3));
        int feathers = drops.stream().filter(e -> e.getItem().is(Items.FEATHER)).mapToInt(e -> e.getItem().getCount()).sum();
        int bones = drops.stream().filter(e -> e.getItem().is(Items.BONE)).mapToInt(e -> e.getItem().getCount()).sum();
        test.assertTrue(feathers >= 1 && feathers <= 3 && bones >= 1 && bones <= 2, "feather or bone loot");
        test.succeed();
    }

    @GameTest(template = "site", batch = "cragplume_cliff")
    public static void diveCoverRetreatAndSave(GameTestHelper test) {
        var world = test.getLevel();
        // Test in open air above the GameTest structure's invisible barrier ceiling.
        var pos = test.absolutePos(new BlockPos(9, 5, 9)).atY(120);
        var bird = bird(test, pos);
        bird.customServerAiStep();
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        player.setPos(pos.east(4).getBottomCenter());
        test.assertTrue(bird.canAttack(player), "open path not huntable");
        bird.setTarget(player);
        bird.customServerAiStep();
        test.assertTrue(bird.getDeltaMovement().x > 0, "did not begin dive");
        world.setBlock(player.blockPosition().above(2), Blocks.STONE.defaultBlockState(), 2);
        bird.customServerAiStep();
        test.assertTrue(!Cragplume.exposed(player) && bird.getTarget() == null && !bird.doHurtTarget(player),
            "cover failed to end the dive");
        world.setBlock(player.blockPosition().above(2), Blocks.AIR.defaultBlockState(), 2);
        test.assertTrue(bird.canAttack(player), "shelter persisted after roof removal");
        world.setBlock(player.blockPosition().above(3), Blocks.OAK_LEAVES.defaultBlockState(), 2);
        test.assertTrue(!bird.canAttack(player), "tree canopy did not interrupt dive");
        world.setBlock(player.blockPosition().above(3), Blocks.AIR.defaultBlockState(), 2);
        player.setPos(pos.east(17).getBottomCenter());
        test.assertTrue(!bird.canAttack(player), "pursued beyond the cliff territory");
        var saved = bird.saveWithoutId(new CompoundTag());
        var restored = bird(test, pos);
        restored.load(saved);
        test.assertTrue(!restored.canAttack(player) && restored.isNoGravity(), "nest or flight state lost on reload");
        test.succeed();
    }
}
