package dev.theancientsouls.ecology;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import java.util.List;
import net.minecraft.core.BlockPos;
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
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class CinderbackTests {
    private static BlockPos platform(GameTestHelper test) {
        var level = test.getLevel();
        var center = test.absolutePos(new BlockPos(8, 5, 8));
        for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) {
            var at = center.offset(dx, 0, dz);
            level.setBlock(at.below(), Blocks.BASALT.defaultBlockState(), 2);
            level.setBlock(at, Blocks.AIR.defaultBlockState(), 2);
            level.setBlock(at.above(), Blocks.AIR.defaultBlockState(), 2);
        }
        return center;
    }

    private static Cinderback animal(GameTestHelper test, BlockPos pos) {
        var mob = Cinderback.TYPE.get().create(test.getLevel());
        mob.setPos(pos.getBottomCenter());
        mob.setPersistenceRequired();
        return mob;
    }

    @GameTest(template = "site", batch = "cinderback_basalt")
    public static void rangeAndLoot(GameTestHelper test) {
        var level = test.getLevel();
        var biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
        for (var key : List.of(Biomes.BASALT_DELTAS, Biomes.CRIMSON_FOREST, Biomes.NETHER_WASTES)) {
            boolean listed = biomes.getOrThrow(key).getMobSettings().getMobs(MobCategory.MONSTER).unwrap()
                .stream().anyMatch(entry -> entry.type == Cinderback.TYPE.get());
            test.assertTrue(listed == key.equals(Biomes.BASALT_DELTAS), "spawn list " + key);
        }
        var pos = platform(test);
        test.assertTrue(Cinderback.basaltFloor(level.getBlockState(pos.below()))
            && !Cinderback.basaltFloor(Blocks.NETHERRACK.defaultBlockState()), "floor filter");
        var first = animal(test, pos);
        var second = animal(test, pos.east(2));
        test.assertTrue(Cinderback.roomForGroup(level, pos), "empty territory");
        test.assertTrue(level.addFreshEntity(first) && Cinderback.roomForGroup(level, pos), "first resident");
        test.assertTrue(level.addFreshEntity(second) && !Cinderback.roomForGroup(level, pos), "group cap");
        second.discard();
        first.hurt(level.damageSources().genericKill(), 1000);
        int cream = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(3)).stream()
            .map(ItemEntity::getItem).filter(stack -> stack.is(Items.MAGMA_CREAM))
            .mapToInt(ItemStack::getCount).sum();
        test.assertTrue(cream >= 1 && cream <= 2, "missing magma cream");
        test.succeed();
    }

    @GameTest(template = "site", batch = "cinderback_basalt")
    public static void heatShellAndPick(GameTestHelper test) {
        var level = test.getLevel();
        var pos = platform(test);
        var heat = pos.east(2);
        level.setBlock(heat.below(), Blocks.MAGMA_BLOCK.defaultBlockState(), 2);
        var hot = animal(test, pos);
        test.assertTrue(level.addFreshEntity(hot), "missing hot shell");
        EcologyTestsHealth.check(test, hot, 22);
        hot.refreshHeat();
        test.assertTrue(hot.hot() && hot.shelled() && Cinderback.heatNear(level, pos), "nearby heat ignored");

        var player = test.makeMockPlayer(GameType.SURVIVAL);
        player.setPos(pos.north().getBottomCenter());
        var pick = Equipment.create("pickaxe","iron");
        PlayerState.setSkill(player,"mining",Equipment.requirement(pick,"mining"));
        player.setItemInHand(InteractionHand.MAIN_HAND,pick);
        test.assertTrue(Equipment.deficit(player,pick) == 0 && pick.canPerformAction(
                net.neoforged.neoforge.common.ItemAbilities.PICKAXE_DIG),"unqualified or invalid pick");
        float before = hot.getHealth();
        test.assertTrue(hot.hurt(level.damageSources().playerAttack(player), 4),"hot hit rejected");
        test.assertTrue(hot.getHealth() == before - 1.8F && hot.shelled(),
                "wrong hot shell damage, lost " + (before-hot.getHealth()) + " shell " + hot.shelled());
        hot.discard();

        level.setBlock(heat.below(), Blocks.BASALT.defaultBlockState(), 2);
        var cold = animal(test, pos);
        test.assertTrue(level.addFreshEntity(cold), "missing cool shell");
        EcologyTestsHealth.check(test, cold, 22);
        cold.refreshHeat();
        test.assertTrue(!cold.hot() && cold.shelled() && !Cinderback.heatNear(level, pos), "cooling failed");
        before = cold.getHealth();
        test.assertTrue(cold.hurt(level.damageSources().playerAttack(player), 4),"cold hit rejected");
        test.assertTrue(cold.getHealth() == before - 6 && !cold.shelled(),
                "wrong cool shell damage, lost " + (before-cold.getHealth()) + " shell " + cold.shelled());

        var save = cold.saveWithoutId(new CompoundTag());
        cold.discard();
        var copy = animal(test, pos);
        copy.load(save);
        test.assertTrue(!copy.shelled(), "reload restored broken shell");
        level.setBlock(heat.below(), Blocks.MAGMA_BLOCK.defaultBlockState(), 2);
        for (int i = 0; i < 60; i++) copy.refreshHeat();
        test.assertTrue(copy.hot() && copy.shelled(), "heat did not regenerate shell");
        test.succeed();
    }
}
