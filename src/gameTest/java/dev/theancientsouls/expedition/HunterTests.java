package dev.theancientsouls.expedition;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.ecology.Elites;
import dev.theancientsouls.expedition.Hunters.Kind;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class HunterTests {
    private static final String BATCH = "expedition_hunters";

    @GameTest(template = "site", batch = BATCH)
    public static void stageAndProvenance(GameTestHelper test) {
        var level = test.getLevel();
        var species = List.of(EntityType.SPIDER, EntityType.SKELETON, EntityType.MAGMA_CUBE, EntityType.ENDERMAN);
        for (int index=0; index<species.size(); index++) {
            var mob = species.get(index).create(level);
            var kind = Kind.species(mob.getType());
            for (int stage=0; stage<4; stage++) {
                int selected = 0;
                for (int roll=0; roll<100; roll++) {
                    mob.setUUID(new UUID(0,roll));
                    if (Hunters.eligible(mob, MobSpawnType.NATURAL, kind, stage)) selected++;
                }
                test.assertTrue(selected == (stage < index ? 0 : 6+3*stage), "wrong stage distribution " + kind + " " + stage);
            }
            mob.setUUID(new UUID(0,1));
            for (var source : MobSpawnType.values()) {
                if (source == MobSpawnType.NATURAL) continue;
                test.assertTrue(!Hunters.eligible(mob, source, kind, 3), "wrong spawn source " + source);
            }
            mob.getPersistentData().putBoolean(Elites.ELITE, true);
            test.assertTrue(!Hunters.eligible(mob, MobSpawnType.NATURAL, kind, 3), "elite overlap");
        }
        test.assertTrue(Kind.NIGHT.habitat(Level.OVERWORLD, true, true, 65)
                && !Kind.NIGHT.habitat(Level.OVERWORLD, false, true, 65)
                && !Kind.NIGHT.habitat(Level.OVERWORLD, true, false, 8)
                && Kind.ECHO.habitat(Level.OVERWORLD, false, false, -5)
                && !Kind.ECHO.habitat(Level.OVERWORLD, true, false, 33)
                && !Kind.ECHO.habitat(Level.OVERWORLD, false, true, 8)
                && Kind.EMBER.habitat(Level.NETHER, false, false, 50)
                && !Kind.EMBER.habitat(Level.END, false, false, 50)
                && Kind.RIFT.habitat(Level.END, false, false, 50)
                && !Kind.RIFT.habitat(Level.OVERWORLD, true, true, 50), "hunter habitat mismatch");
        test.succeed();
    }

    @GameTest(template = "site", batch = BATCH, skyAccess = true)
    public static void spawnReloadAndVillage(GameTestHelper test) {
        var level = test.getLevel();
        long time = level.getDayTime();
        var pos = test.absolutePos(new BlockPos(8, 5, 8));
        var villager = EntityType.VILLAGER.create(level);
        villager.setPos(pos.east(2).getBottomCenter());
        try {
            level.setDayTime(18000);
            level.updateSkyBrightness();
            for (boolean protectedArea : List.of(false, true)) {
                if (protectedArea) test.assertTrue(level.addFreshEntity(villager), "could not add villager");
                var spider = EntityType.SPIDER.create(level);
                spider.setUUID(new UUID(0,1));
                spider.setPos(pos.getBottomCenter());
                spider.getRandom().setSeed(97);
                EventHooks.finalizeMobSpawn(spider, level, level.getCurrentDifficultyAt(pos), MobSpawnType.NATURAL, null);
                if (protectedArea) {
                    test.assertTrue(Kind.of(spider) == null, "hunter appeared beside a villager");
                    continue;
                }
                test.assertTrue(Kind.of(spider) == Kind.NIGHT && !spider.getPersistentData().getBoolean(Elites.ELITE),
                        "natural night spawn or elite precedence failed");
                spider.setCustomName(Component.literal("Renamed"));
                var copy = EntityType.SPIDER.create(level);
                copy.load(spider.saveWithoutId(new CompoundTag()));
                copy.setTarget(villager);
                test.assertTrue(Kind.of(copy) == Kind.NIGHT && copy.getTarget() == null
                        && copy.getName().getString().equals("Renamed"), "lost identity or targeted villager");
            }
        } finally {
            villager.discard();
            level.setDayTime(time);
            level.updateSkyBrightness();
        }
        test.succeed();
    }

    private static FakePlayer target(GameTestHelper test, Mob mob) {
        var origin = test.absolutePos(new BlockPos(5, 4, 6));
        var level = test.getLevel();
        for (int dx=0; dx<7; dx++) level.setBlockAndUpdate(origin.east(dx).below(), Blocks.STONE.defaultBlockState());
        var player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "tas-prey"));
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(origin.east(4).getBottomCenter());
        mob.setPos(origin.getBottomCenter());
        mob.setOnGround(true);
        Hunters.mark(mob, Kind.species(mob.getType()));
        mob.setTarget(player);
        return player;
    }

    private static void act(Mob mob, long time) {
        HunterTactics.tick(mob, (net.minecraft.server.level.ServerLevel)mob.level(), Kind.of(mob), time);
    }

    @GameTest(template = "site", batch = BATCH)
    public static void nightPounceAndLantern(GameTestHelper test) {
        var level = test.getLevel();
        var spider = EntityType.SPIDER.create(level);
        var player = target(test, spider);
        act(spider, 0);
        act(spider, 15);
        test.assertTrue(spider.getDeltaMovement().x > .6 && spider.getDeltaMovement().y > .3, "missing directional leap");
        spider.setDeltaMovement(Vec3.ZERO);
        act(spider, 100);
        level.setBlockAndUpdate(player.blockPosition().below(), Blocks.GLOWSTONE.defaultBlockState());
        test.succeedWhen(() -> {
            test.assertTrue(level.getBrightness(LightLayer.BLOCK, player.blockPosition()) >= 8, "waiting for block light");
            act(spider, 115);
            test.assertTrue(spider.getDeltaMovement().equals(Vec3.ZERO), "pounced into light");
        });
    }

    @GameTest(template = "site", batch = BATCH)
    public static void caveMovementAndExpiredAttacks(GameTestHelper test) {
        var sentry = EntityType.SKELETON.create(test.getLevel());
        var player = target(test, sentry);
        act(sentry, 0);
        player.setPos(player.position().add(2,0,0));
        act(sentry, 25);
        test.assertTrue(!player.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "moving player caught");
        act(sentry, 150);
        var saved = sentry.saveWithoutId(new CompoundTag());
        var restored = EntityType.SKELETON.create(test.getLevel());
        restored.load(saved);
        restored.setTarget(player);
        act(restored, 500);
        test.assertTrue(!player.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "unload fired an overdue attack");
        act(restored, 625);
        act(restored, 650);
        test.assertTrue(player.hasEffect(MobEffects.DIG_SLOWDOWN) && player.hasEffect(MobEffects.MOVEMENT_SLOWDOWN),
                "stationary target escaped");
        test.succeed();
    }

    @GameTest(template = "site", batch = BATCH)
    public static void emberAndRiftCounters(GameTestHelper test) {
        var level = test.getLevel();
        var cube = EntityType.MAGMA_CUBE.create(level);
        var player = target(test, cube);
        player.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 100));
        act(cube, 0);
        act(cube, 20);
        test.assertTrue(!player.isOnFire(), "fire resistance ignored");
        player.removeEffect(MobEffects.FIRE_RESISTANCE);
        act(cube, 125);
        act(cube, 145);
        test.assertTrue(player.isOnFire(), "missing ember burn");
        var walker = EntityType.ENDERMAN.create(level);
        var other = target(test, walker);
        test.assertTrue(!EventHooks.canEntityGrief(level, walker), "hunter could take blocks");
        other.setShiftKeyDown(true);
        act(walker, 0);
        act(walker, 20);
        test.assertTrue(other.getDeltaMovement().equals(Vec3.ZERO), "sneaking did not brace");
        other.setShiftKeyDown(false);
        act(walker, 165);
        act(walker, 185);
        test.assertTrue(other.getDeltaMovement().x < -.3 && other.hurtMarked, "rift did not pull horizontally");
        test.succeed();
    }
}
