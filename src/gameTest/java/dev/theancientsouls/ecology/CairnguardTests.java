package dev.theancientsouls.ecology;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class CairnguardTests {
    private static boolean canSpawn(ServerLevel world, BlockPos pos) {
        // Vanilla tests sky light against a random threshold. Repeat the same seeded draws in both conditions.
        var random = RandomSource.create(431);
        for (int i = 0; i < 64; i++)
            if (SpawnPlacements.checkSpawnRules(Cairnguard.TYPE.get(), world, MobSpawnType.NATURAL, pos, random)) return true;
        return false;
    }

    @GameTest(template = "site", batch = "snowy_cairnguard")
    public static void cairnguardSnowfield(GameTestHelper test) {
        var world = test.getLevel();
        var type = Cairnguard.TYPE.get();
        var biomes = world.registryAccess().registryOrThrow(Registries.BIOME);
        for (var key : List.of(Biomes.SNOWY_PLAINS, Biomes.ICE_SPIKES, Biomes.PLAINS)) {
            var spawns = biomes.getOrThrow(key).getMobSettings().getMobs(MobCategory.MONSTER).unwrap();
            var guards = spawns.stream().filter(e -> e.type == type).toList();
            test.assertTrue(key.equals(Biomes.PLAINS) ? guards.isEmpty() :
                guards.size() == 1 && guards.getFirst().maxCount == 1 && guards.getFirst().getWeight().asInt() == 2,
                "unexpected cairnguard spawn list in " + key);
        }
        var pos = test.absolutePos(new BlockPos(12, 5, 12));
        world.setBlockAndUpdate(pos.below(), Blocks.SNOW_BLOCK.defaultBlockState());
        var biome = world.getBiome(pos).unwrapKey().orElseThrow();
        long time = world.getDayTime();
        try {
            test.setBiome(Biomes.SNOWY_PLAINS);
            world.setDayTime(6000);
            world.updateSkyBrightness();
            test.assertTrue(!canSpawn(world, pos), "surface spawn in daylight");
            world.setDayTime(18000);
            world.updateSkyBrightness();
            test.assertTrue(SpawnPlacements.isSpawnPositionOk(type, world, pos) && canSpawn(world, pos),
                "no night spawn on open snowy ground");
            var guard = type.create(world, null, pos, MobSpawnType.NATURAL, false, false);
            test.assertTrue(world.addFreshEntity(guard) && guard.getPersistentData().getBoolean(Elites.ELITE)
                && !guard.getPersistentData().contains(TheAncientSouls.MOD_ID + ":elite_checked")
                && !guard.isPersistenceRequired() && guard.getMaxSpawnClusterSize() == 1, "invalid natural elite");
            test.assertTrue(!canSpawn(world, pos) && !Cairnguard.alone(world, pos.east(18), 24)
                && Cairnguard.alone(world, pos.east(28), 24), "incorrect density restriction");
            guard.discard();
        } finally {
            test.setBiome(biome);
            world.setDayTime(time);
            world.updateSkyBrightness();
        }
        test.succeed();
    }

    private static BlockPos hall(GameTestHelper test) {
        var pos = test.absolutePos(new BlockPos(8, 5, 8));
        var world = test.getLevel();
        for (int z = 0; z <= 5; z++) {
            world.setBlock(pos.south(z).below(), Blocks.STONE_BRICKS.defaultBlockState(), 2);
            world.setBlock(pos.south(z).above(3), Blocks.STONE_BRICKS.defaultBlockState(), 2);
        }
        return pos;
    }

    @GameTest(template = "site", batch = "tomb_cairnguard")
    public static void cairnguardEquipmentAndLoot(GameTestHelper test) {
        var world = test.getLevel();
        var pos = hall(test);
        var box = new AABB(pos).inflate(2);
        world.setBlock(pos.above(), Blocks.STONE.defaultBlockState(), 2);
        test.assertTrue(!Cairnguard.guardTomb(world, pos) && world.getEntitiesOfClass(Cairnguard.class, box).isEmpty(),
            "obstructed tomb spawned a guard");
        world.setBlock(pos.above(), Blocks.AIR.defaultBlockState(), 2);
        test.assertTrue(Cairnguard.guardTomb(world, pos) && !Cairnguard.guardTomb(world, pos.south(3)), "duplicate post");
        var guard = world.getEntitiesOfClass(Cairnguard.class, box).getFirst();
        var sword = Equipment.parts(guard.getMainHandItem());
        var shield = Equipment.parts(guard.getOffhandItem());
        test.assertTrue(guard.getType().is(EntityTypeTags.SKELETONS) && guard.getType().is(EntityTypeTags.UNDEAD)
                && !guard.canPickUpLoot() && sword.size() == 4 && EquipmentTemplate.forParts(sword) == EquipmentTemplate.SWORD
                && shield.size() == 3 && EquipmentTemplate.forParts(shield) == EquipmentTemplate.SHIELD
                && guard.getOffhandItem().canPerformAction(ItemAbilities.SHIELD_BLOCK), "missing skeleton tags or real equipment");
        var tag = new CompoundTag();
        guard.addAdditionalSaveData(tag);
        var loaded = Cairnguard.TYPE.get().create(world);
        loaded.readAdditionalSaveData(tag);
        test.assertTrue(loaded.isPersistenceRequired() && loaded.getRestrictCenter().equals(pos)
                && !loaded.isWithinRestriction(pos.south(10)) && loaded.getPersistentData().getBoolean(Elites.ELITE)
                && ItemStack.matches(guard.getMainHandItem(), loaded.getMainHandItem())
                && ItemStack.matches(guard.getOffhandItem(), loaded.getOffhandItem()), "guard post or equipment lost on reload");
        // Mob hand drops are normally rolled only on a player kill.
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        player.setPos(pos.north().getBottomCenter());
        guard.hurt(world.damageSources().playerAttack(player), 1000);
        int bones = 0, nuggets = 0;
        for (var item : world.getEntitiesOfClass(ItemEntity.class, box)) {
            var stack = item.getItem();
            if (stack.is(Items.BONE)) bones += stack.getCount();
            else if (stack.is(Items.IRON_NUGGET)) nuggets += stack.getCount();
            else test.fail("unexpected gear or loot " + stack);
        }
        test.assertTrue(bones >= 1 && bones <= 2 && nuggets <= 3, "incorrect bone or iron drops");
        test.succeed();
    }

    @GameTest(template = "site", batch = "tomb_cairnguard")
    public static void cairnguardFlanking(GameTestHelper test) {
        var world = test.getLevel();
        var pos = hall(test);
        test.assertTrue(Cairnguard.guardTomb(world, pos), "failed to post guard");
        var guard = world.getEntitiesOfClass(Cairnguard.class, new AABB(pos)).getFirst();
        guard.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0);
        var target = EntityType.COW.create(world);
        target.setNoAi(true);
        target.setPos(pos.south(4).getBottomCenter());
        test.assertTrue(world.addFreshEntity(target), "missing practice target");
        guard.setTarget(target);
        test.runAfterDelay(10, () -> {
            test.assertTrue(guard.isBlocking(), "guard AI did not raise the shield");
            var hit = world.damageSources().mobAttack(target);
            float before = guard.getHealth();
            guard.hurt(hit, 6);
            test.assertTrue(guard.getHealth() == before && Equipment.parts(guard.getOffhandItem()).get(1).getDamageValue() > 0,
                "front hit bypassed shield or failed to wear its grip");
            target.setPos(pos.east(3).south().getBottomCenter());
            test.assertTrue(!guard.isDamageSourceBlocked(hit), "shield covered a flank inside the vanilla half-plane");
            target.setPos(pos.north().getBottomCenter());
            test.assertTrue(guard.hurt(hit, 6) && guard.getHealth() < before, "rear hit blocked");
            target.setPos(pos.south().getBottomCenter());
            test.assertTrue(guard.doHurtTarget(target) && !guard.isUsingItem() && !guard.isDamageSourceBlocked(hit),
                "sword strike while hiding behind the shield");
            test.succeed();
        });
    }
}
