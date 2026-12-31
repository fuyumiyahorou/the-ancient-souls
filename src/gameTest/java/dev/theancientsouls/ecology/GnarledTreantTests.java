package dev.theancientsouls.ecology;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.materials.Materials;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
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
public class GnarledTreantTests {
    private static GnarledTreant treant(GameTestHelper test, BlockPos pos) {
        var mob = GnarledTreant.TYPE.get().create(test.getLevel());
        mob.setPos(pos.getBottomCenter());
        mob.setOnGround(true);
        return mob;
    }

    @GameTest(template = "site", batch = "forest_treant")
    public static void forestCanopyAndLoot(GameTestHelper test) {
        var world = test.getLevel();
        var biomes = world.registryAccess().registryOrThrow(Registries.BIOME);
        for (var key : java.util.List.of(Biomes.FOREST, Biomes.DESERT)) {
            var spawns = biomes.getOrThrow(key).getMobSettings().getMobs(MobCategory.MONSTER).unwrap();
            boolean found = spawns.stream().anyMatch(e -> e.type == GnarledTreant.TYPE.get());
            test.assertTrue(found == key.equals(Biomes.FOREST), "wrong spawn list for " + key);
        }
        var pos = test.absolutePos(new BlockPos(8, 5, 8));
        world.setBlock(pos.below(), Blocks.DIRT.defaultBlockState(), 2);
        for (int dy = 0; dy <= 10; dy++) world.setBlock(pos.above(dy), Blocks.AIR.defaultBlockState(), 2);
        test.assertTrue(!GnarledTreant.underCanopy(world, pos), "spawned on open ground");
        world.setBlock(pos.above(5), Blocks.OAK_LEAVES.defaultBlockState(), 2);
        test.assertTrue(GnarledTreant.underCanopy(world, pos), "missing tree cover");
        world.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 2);
        test.assertTrue(!GnarledTreant.underCanopy(world, pos), "spawned on rock");
        var mob = treant(test, pos);
        test.assertTrue(mob.getPersistentData().getBoolean(Elites.ELITE) && world.addFreshEntity(mob)
                && !GnarledTreant.alone(world, pos.east(10)), "unprotected or duplicate treant");
        mob.hurt(world.damageSources().genericKill(), 1000);
        var drops = world.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2));
        int fiber = 0, sticks = 0;
        for (var drop : drops) {
            var stack = drop.getItem();
            if (stack.is(Materials.PLANT_FIBER.get())) fiber += stack.getCount();
            if (stack.is(Items.STICK)) sticks += stack.getCount();
        }
        test.assertTrue(fiber >= 1 && fiber <= 3 && sticks >= 2 && sticks <= 4, "missing treant materials");
        test.succeed();
    }

    @GameTest(template = "site", batch = "forest_treant")
    public static void weaknessAndRoots(GameTestHelper test) {
        var world = test.getLevel();
        var pos = test.absolutePos(new BlockPos(8, 5, 8));
        world.setBlock(pos.below(), Blocks.DIRT.defaultBlockState(), 2);
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        player.setPos(pos.east().getBottomCenter());
        var sword = treant(test, pos);
        player.setItemInHand(InteractionHand.MAIN_HAND, Equipment.create("sword", "stone"));
        sword.hurt(world.damageSources().playerAttack(player), 4);
        var axe = treant(test, pos);
        player.setItemInHand(InteractionHand.MAIN_HAND, Equipment.create("axe", "stone"));
        axe.hurt(world.damageSources().playerAttack(player), 4);
        var fire = treant(test, pos);
        fire.hurt(world.damageSources().inFire(), 4);
        float base = sword.getMaxHealth() - sword.getHealth();
        test.assertTrue(base > 0 && Math.abs(axe.getMaxHealth() - axe.getHealth() - 1.75F * base) < .001F
                && fire.getMaxHealth() - fire.getHealth() == 7, "axe or fire vulnerability");
        test.assertTrue(!snagged(test, axe) && !snagged(test, fire), "roots active after axe or fire damage");
        var fresh = treant(test, pos);
        test.assertTrue(snagged(test, fresh) && !snagged(test, fresh), "root cooldown missing");
        var tag = new CompoundTag();
        fresh.addAdditionalSaveData(tag);
        var loaded = treant(test, pos);
        loaded.readAdditionalSaveData(tag);
        test.assertTrue(!snagged(test, loaded), "root cooldown lost on reload");
        var burning = treant(test, pos);
        burning.igniteForSeconds(3);
        test.assertTrue(!snagged(test, burning), "burning roots");
        world.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 2);
        test.assertTrue(!snagged(test, treant(test, pos)), "roots on bare rock");
        test.succeed();
    }

    private static boolean snagged(GameTestHelper test, GnarledTreant attacker) {
        var victim = EntityType.COW.create(test.getLevel());
        victim.setPos(attacker.position().add(1, 0, 0));
        test.assertTrue(attacker.doHurtTarget(victim), "failed melee attack");
        return victim.hasEffect(MobEffects.MOVEMENT_SLOWDOWN);
    }
}
