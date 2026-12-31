package dev.theancientsouls.ecology;

import dev.theancientsouls.TheAncientSouls;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class SiltjawTests {
    private static BlockPos pool(GameTestHelper test) {
        var world = test.getLevel();
        var center = test.absolutePos(new BlockPos(9, 5, 9));
        for (int x = -3; x <= 5; x++) for (int z = -2; z <= 2; z++) {
            var at = center.offset(x, 0, z);
            world.setBlock(at.below(2), Blocks.STONE.defaultBlockState(), 2);
            world.setBlock(at.below(), Blocks.SAND.defaultBlockState(), 2);
            boolean edge = x == -3 || x == 5 || Math.abs(z) == 2;
            world.setBlock(at, (edge ? Blocks.MUD : Blocks.WATER).defaultBlockState(), 2);
            for (int dy = 1; dy <= 3; dy++) world.setBlock(at.above(dy), Blocks.AIR.defaultBlockState(), 2);
        }
        return center;
    }

    private static Siltjaw animal(GameTestHelper test, BlockPos pos) {
        var jaw = Siltjaw.TYPE.get().create(test.getLevel());
        jaw.setPos(pos.getBottomCenter());
        jaw.setPersistenceRequired();
        return jaw;
    }

    @GameTest(template = "site", batch = "siltjaw_shallows")
    public static void shorelineAndDrops(GameTestHelper test) {
        var level = test.getLevel();
        var type = Siltjaw.TYPE.get();
        var biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
        for (var key : List.of(Biomes.RIVER, Biomes.SWAMP, Biomes.MANGROVE_SWAMP, Biomes.OCEAN, Biomes.PLAINS)) {
            boolean listed = biomes.getOrThrow(key).getMobSettings().getMobs(MobCategory.MONSTER).unwrap()
                    .stream().anyMatch(e -> e.type == type);
            test.assertTrue(listed == !(key.equals(Biomes.OCEAN) || key.equals(Biomes.PLAINS)), "spawn list " + key);
        }
        var pos = pool(test);
        test.assertTrue(Siltjaw.naturalSite(level, pos), "missing open sand shelf");
        level.setBlock(pos.below(), Blocks.WATER.defaultBlockState(), 2);
        test.assertTrue(!Siltjaw.naturalSite(level, pos), "deep water");
        level.setBlock(pos.below(), Blocks.STONE_BRICKS.defaultBlockState(), 2);
        test.assertTrue(!Siltjaw.naturalSite(level, pos), "stone canal");
        level.setBlock(pos.below(), Blocks.CLAY.defaultBlockState(), 2);
        level.setBlock(pos, Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 1), 2);
        test.assertTrue(!Siltjaw.naturalSite(level, pos), "flowing water");
        level.setBlock(pos, Blocks.WATER.defaultBlockState(), 2);
        var jaw = animal(test, pos);
        test.assertTrue(type.is(EntityTypeTags.CAN_BREATHE_UNDER_WATER)
                && jaw.getPersistentData().getBoolean(Elites.ELITE), "missing breath or elite tag");
        test.assertTrue(SpawnPlacements.isSpawnPositionOk(type, level, pos)
                && SpawnPlacements.checkSpawnRules(type, level, MobSpawnType.NATURAL, pos, level.random)
                && jaw.checkSpawnRules(level, MobSpawnType.NATURAL) && jaw.checkSpawnObstruction(level)
                && level.noCollision(jaw), "freshwater spawn refused");
        test.assertTrue(level.addFreshEntity(jaw) && !Siltjaw.alone(level, pos.east(22))
                && Siltjaw.alone(level, pos.east(27))
                && !SpawnPlacements.checkSpawnRules(type, level, MobSpawnType.NATURAL, pos.east(), level.random),
                "uncontrolled density");
        jaw.hurt(level.damageSources().genericKill(), 1000);
        int leather = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2)).stream()
                .map(ItemEntity::getItem).filter(s -> s.is(Items.LEATHER)).mapToInt(s -> s.getCount()).sum();
        test.assertTrue(leather >= 1 && leather <= 3, "missing leather");
        test.succeed();
    }

    @GameTest(template = "site", batch = "siltjaw_shallows")
    public static void bankEscapeAndCooldown(GameTestHelper test) {
        var level = test.getLevel();
        var pos = pool(test);
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        var jaw = animal(test, pos);
        var dry = pos.east(5).above();
        player.setPos(dry.getBottomCenter());
        test.assertTrue(!jaw.canAttack(player) && !jaw.surge(player), "hunted a dry player");
        player.setPos(pos.east(3).getBottomCenter());
        level.setBlock(pos.east(), Blocks.STONE.defaultBlockState(), 2);
        level.setBlock(pos.east().above(), Blocks.STONE.defaultBlockState(), 2);
        test.assertTrue(!animal(test, pos).surge(player), "charged through stone");
        level.setBlock(pos.east(), Blocks.WATER.defaultBlockState(), 2);
        level.setBlock(pos.east().above(), Blocks.AIR.defaultBlockState(), 2);
        test.assertTrue(jaw.surge(player) && jaw.getDeltaMovement().x > .5 && !jaw.surge(player), "charge or cooldown");
        var saved = jaw.saveWithoutId(new CompoundTag());
        var copy = animal(test, pos);
        copy.load(saved);
        test.assertTrue(!copy.surge(player) && copy.canAttack(player), "reload reset the charge");
        copy.setTarget(player);
        player.setPos(dry.getBottomCenter());
        copy.customServerAiStep();
        test.assertTrue(copy.getTarget() == null && copy.getNavigation().isDone()
                && !copy.doHurtTarget(player) && Math.abs(copy.getDeltaMovement().x) < .1,
                "continued to attack after the player left the river");
        player.setPos(pos.east(3).getBottomCenter());
        for (int i = 0; i < 79; i++) copy.customServerAiStep();
        test.assertTrue(copy.surge(player), "cooldown failed to expire after reload");
        player.setPos(pos.east().getBottomCenter());
        test.assertTrue(copy.doHurtTarget(player), "failed to bite a wading player");
        test.succeed();
    }

    @GameTest(template = "site", batch = "siltjaw_surface")
    public static void surfaceSwim(GameTestHelper test) {
        var level = test.getLevel();
        var pos = pool(test);
        var jaw = animal(test, pos);
        test.assertTrue(level.addFreshEntity(jaw), "missing swimmer");
        test.runAfterDelay(24, () -> {
            test.assertTrue(jaw.isAlive() && jaw.isInWater() && jaw.getY() > pos.getY() + .15
                    && jaw.getY() < pos.getY() + .85 && jaw.getAirSupply() == jaw.getMaxAirSupply(),
                    "failed to float at the surface " + jaw.getY());
            test.assertTrue(level.getBlockState(pos.below()).is(Blocks.SAND)
                    && level.getBlockState(pos.north(2)).is(Blocks.MUD), "damaged bank");
            jaw.discard();
            test.succeed();
        });
    }
}
