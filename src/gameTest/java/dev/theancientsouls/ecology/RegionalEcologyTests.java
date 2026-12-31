package dev.theancientsouls.ecology;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import dev.theancientsouls.equipment.Equipment;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public class RegionalEcologyTests {
    private static boolean canSpawn(ServerLevel world, BlockPos pos) {
        var random = RandomSource.create(431);
        for (int i = 0; i < 64; ++i)
            if (SpawnPlacements.checkSpawnRules(Cairnguard.TYPE.get(), world, MobSpawnType.NATURAL, pos, random))
                return true;
        return false;
    }

    @GameTest(template = "site", batch = "regional_snow")
    public static void winterGuardInFrostwood(GameTestHelper test) {
        var world = test.getLevel();
        var pos = test.absolutePos(new BlockPos(12, 5, 12));
        var oldBiome = world.getBiome(pos).unwrapKey().orElseThrow();
        long time = world.getDayTime();
        try {
            var frostwood = ResourceKey.create(Registries.BIOME, ResourceLocation.fromNamespaceAndPath(MOD_ID, "frostwood"));
            test.setBiome(frostwood);
            world.setBlockAndUpdate(pos.below(), Blocks.GRASS_BLOCK.defaultBlockState());
            var biome = world.getBiome(pos).value();
            var entries = biome.getMobSettings().getMobs(MobCategory.MONSTER).unwrap();
            test.assertTrue(entries.stream().filter(s -> s.type == Cairnguard.TYPE.get()).count() == 1
                    && !biome.coldEnoughToSnow(pos), "missing guard spawn entry or test outside the seasonal snow belt");
            world.setDayTime(42L * 24000 + 18000);
            world.updateSkyBrightness();
            test.assertTrue(!canSpawn(world, pos), "summer guard appeared in lowland frostwood");
            world.setDayTime(98L * 24000 + 18000);
            world.updateSkyBrightness();
            test.assertTrue(canSpawn(world, pos), "winter guard missing on a clear cold night");
        } finally {
            test.setBiome(oldBiome);
            world.setDayTime(time);
            world.updateSkyBrightness();
        }
        test.succeed();
    }

    @GameTest(template = "site", batch = "regional_conversion")
    public static void netherEliteZombification(GameTestHelper test) {
        try (var pressure = new dev.theancientsouls.expedition.DelveBattlePressure(test.getLevel())) {
            netherEliteZombificationAtBasePressure(test);
        }
    }

    private static void netherEliteZombificationAtBasePressure(GameTestHelper test) {
        var world = test.getLevel();
        var pos = test.absolutePos(new BlockPos(8, 5, 8));
        for (EntityType<? extends Mob> type : List.<EntityType<? extends Mob>>of(
                EntityType.PIGLIN, EntityType.PIGLIN_BRUTE, EntityType.HOGLIN)) {
            boolean hog = type == EntityType.HOGLIN;
            var expected = hog ? EntityType.ZOGLIN : EntityType.ZOMBIFIED_PIGLIN;
            Mob before = type.create(world);
            before.setPos(pos.getBottomCenter());
            Elites.apply(before, Elites.Kind.CHAMPION);
            before.setHealth(7);
            int stars = before.getPersistentData().getInt(MOD_ID + ":stars");
            var sword = Equipment.create("sword", "steel");
            if (!hog) before.setItemSlot(EquipmentSlot.MAINHAND, sword.copy());
            var tag = before.saveWithoutId(new CompoundTag());
            tag.putInt("TimeInOverworld", 300);
            var converting = type.create(world);
            converting.load(tag);
            test.assertTrue(world.addFreshEntity(converting), "could not resume conversion");
            converting.tick();
            var changed = world.getEntitiesOfClass(Mob.class, new AABB(pos).inflate(2), e -> e.getType() == expected);
            test.assertTrue(converting.isRemoved() && changed.size() == 1, "missing zombification of " + type);
            var zombie = changed.getFirst();
            var copy = expected.create(world);
            copy.load(zombie.saveWithoutId(new CompoundTag()));
            Elites.roll(copy, MobSpawnType.NATURAL, EliteRules.DEFAULTS);
            var data = copy.getPersistentData();
            test.assertTrue(data.getBoolean(Elites.ELITE) && data.getInt(MOD_ID + ":stars") == stars
                    && data.getString(MOD_ID + ":elite_kind").equals("CHAMPION")
                    && copy.getHealth() == 7 && copy.hasEffect(MobEffects.DAMAGE_RESISTANCE)
                    && copy.hasEffect(MobEffects.CONFUSION)
                    && (hog || ItemStack.matches(sword, copy.getMainHandItem())), "lost identity or gear for " + type);
            zombie.discard();
        }
        test.succeed();
    }
}
