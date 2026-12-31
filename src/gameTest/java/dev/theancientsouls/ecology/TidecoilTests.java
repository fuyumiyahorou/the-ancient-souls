package dev.theancientsouls.ecology;

import dev.theancientsouls.materials.Materials;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class TidecoilTests {
    private static BlockPos pool(GameTestHelper test) {
        var level = test.getLevel();
        var at = test.absolutePos(new BlockPos(9, 6, 12));
        for (int x = -4; x <= 12; x++) for (int z = -4; z <= 4; z++) for (int y = -3; y <= 6; y++) {
            boolean wall = x == -4 || x == 12 || Math.abs(z) == 4 || y == -3;
            var block = y == 6 ? Blocks.AIR : wall ? Blocks.STONE : Blocks.WATER;
            level.setBlock(at.offset(x, y, z), block.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        return at;
    }

    private static Tidecoil swimmer(GameTestHelper test, BlockPos at) {
        var mob = Tidecoil.TYPE.get().create(test.getLevel());
        mob.setPos(at.getBottomCenter());
        mob.setPersistenceRequired();
        return mob;
    }

    private static Player diver(GameTestHelper test, BlockPos at) {
        var p = test.makeMockPlayer(GameType.SURVIVAL);
        p.setPos(at.east(6).getBottomCenter());
        return p;
    }

    private static void step(Tidecoil mob) {
        mob.customServerAiStep();
        mob.travel(Vec3.ZERO);
    }

    private static void startSurge(GameTestHelper test, Tidecoil mob, Player p) {
        var start = mob.position();
        mob.setTarget(p);
        step(mob);
        test.assertTrue(mob.surging() && mob.getX() > start.x && !mob.doHurtTarget(p),
                "in-range surge delayed or bit at a distance");
    }

    private static void assertAge(GameTestHelper test, Tidecoil mob, boolean young) {
        test.assertTrue(mob.isBaby() == young && Math.abs(mob.getBbWidth() - (young ? 1.2 : 2.35)) < .001
                && Math.abs(mob.getBbHeight() - (young ? .9 : 1.95)) < .001
                && Math.abs(mob.getEyeHeight() - (young ? .65 : 1.48)) < .001,
                "age did not match collision or eyes");
        var bounds = mob.getBoundingBoxForCulling();
        test.assertTrue(bounds.getXsize() >= (young ? 6.5 : 22) && bounds.getZsize() >= (young ? 6.5 : 22)
                && bounds.getYsize() >= (young ? 3 : 7.9),
                "tail culled with head out of view");
        double attack = mob.getAttributeValue(Attributes.ATTACK_DAMAGE);
        EcologyTestsHealth.check(test, mob, young ? 22 : 38);
        test.assertTrue(attack == (young ? 3.5 : 6)
                && mob.getAttributeValue(Attributes.ARMOR) == (young ? 1 : 3), "incorrect combat attributes");
    }

    @GameTest(template = "den_site", batch = "tidecoil_depth")
    public static void ageAndReload(GameTestHelper test) {
        var at = pool(test);
        var mob = swimmer(test, at);
        assertAge(test, mob, false);
        mob.setHealth(11);
        var saved = mob.saveWithoutId(new CompoundTag());
        saved.remove("MythGrowingTicks");
        for (int i = 0; i < 3; i++) {
            mob = swimmer(test, at);
            mob.load(saved);
            assertAge(test, mob, true);
            saved = mob.saveWithoutId(new CompoundTag());
            test.assertTrue(mob.getHealth() == 11 && saved.getInt("MythGrowingTicks") == (i == 0 ? 24000 : 16),
                    "age or health drift after legacy reload " + i);
            saved.putInt("MythGrowingTicks", 16);
        }
        mob.setBaby(false);
        assertAge(test, mob, false);
        var adult = swimmer(test, at);
        adult.load(mob.saveWithoutId(new CompoundTag()));
        assertAge(test, adult, false);
        test.assertTrue(adult.getHealth() == 19, "growth did not preserve injury fraction");
        test.succeed();
    }

    @GameTest(template = "den_site", batch = "tidecoil_depth")
    public static void naturalAgeRoll(GameTestHelper test) {
        var level = test.getLevel();
        var at = pool(test);
        for (var reason : List.of(MobSpawnType.NATURAL, MobSpawnType.CHUNK_GENERATION, MobSpawnType.COMMAND)) {
            // The first nextInt(4) is 2 and 0 respectively, with no random test failures.
            for (long seed : new long[] {0, 4096}) {
                var mob = swimmer(test, at);
                mob.getRandom().setSeed(seed);
                EventHooks.finalizeMobSpawn(mob, level, level.getCurrentDifficultyAt(at), reason, null);
                assertAge(test, mob, seed == 4096 && reason != MobSpawnType.COMMAND);
            }
        }
        test.succeed();
    }

    @GameTest(template = "den_site", batch = "tidecoil_swim", timeoutTicks = 125)
    public static void growthNeedsDepth(GameTestHelper test) {
        var at = pool(test);
        var young = swimmer(test, at.above(4));
        young.setBaby(true);
        young.setHealth(11);
        var saved = young.saveWithoutId(new CompoundTag());
        saved.putInt("MythGrowingTicks", 1);
        var mob = swimmer(test, at);
        mob.load(saved);
        mob.setNoAi(true);
        var shoulder = at.east().above();
        test.assertTrue(test.getLevel().addFreshEntity(mob), "young swimmer missing");
        test.startSequence().thenIdle(5).thenExecute(() -> {
            assertAge(test, mob, true);
            test.assertTrue(mob.getHealth() == mob.getMaxHealth() / 2 && mob.getY() == at.getY() + 4, "shallow growth displaced juvenile");
            // A waterlogged shelf passes the source-fluid check but obstructs the adult body.
            test.getLevel().setBlock(shoulder, Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.WATERLOGGED, true),
                    Block.UPDATE_CLIENTS);
            mob.setPos(at.getBottomCenter());
        }).thenIdle(25).thenExecute(() -> {
            assertAge(test, mob, true);
            test.assertTrue(mob.getHealth() == mob.getMaxHealth() / 2 && mob.position().equals(at.getBottomCenter()),
                    "grew into a waterlogged shelf");
            test.getLevel().setBlock(shoulder, Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS);
        }).thenWaitUntil(() -> test.assertTrue(!mob.isBaby(), "NoAI growth stalled in deeper water")).thenExecute(() -> {
            assertAge(test, mob, false);
            test.assertTrue(mob.isNoAi() && mob.getHealth() == mob.getMaxHealth() / 2 && mob.isInWater() && test.getLevel().noCollision(mob),
                    "deep water failed to allow safe growth");
            mob.discard();
        }).thenSucceed();
    }

    @GameTest(template = "den_site", batch = "tidecoil_depth")
    public static void deepOceanAndLoot(GameTestHelper test) {
        var level = test.getLevel();
        var at = pool(test);
        int surface = at.getY() + 6;
        var type = Tidecoil.TYPE.get();
        var registry = level.registryAccess().registryOrThrow(Registries.BIOME);
        for (var key : List.of(Biomes.DEEP_OCEAN, Biomes.OCEAN, Biomes.RIVER, Biomes.PLAINS)) {
            boolean listed = registry.getOrThrow(key).getMobSettings().getMobs(MobCategory.MONSTER).unwrap()
                    .stream().anyMatch(entry -> entry.type == type);
            test.assertTrue(listed == key.equals(Biomes.DEEP_OCEAN), "incorrect spawn list " + key);
        }
        test.assertTrue(Tidecoil.column(level, at, surface) && !Tidecoil.column(level, at.above(), surface)
                && !Tidecoil.column(level, at.below(), surface), "shallow or bottom column accepted");
        level.setBlock(at.above(3), Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 1), Block.UPDATE_CLIENTS);
        test.assertTrue(!Tidecoil.column(level, at, surface), "flowing shaft accepted");
        level.setBlock(at.above(3), Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS);
        var shoulder = at.east().north().above();
        level.setBlock(shoulder, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        test.assertTrue(!Tidecoil.column(level, at, surface), "adult spawned with a blocked shoulder");
        level.setBlock(shoulder, Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS);
        var remote = new BlockPos(1_800_000, level.getSeaLevel() - 6, -1_600_000);
        test.assertTrue(!Tidecoil.naturalSite(level, remote) && !Tidecoil.column(level, remote, level.getSeaLevel())
                && level.getChunkSource().getChunkNow(remote.getX() >> 4, remote.getZ() >> 4) == null,
                "natural site forced a remote chunk");
        var mob = swimmer(test, at);
        test.assertTrue(type.is(EntityTypeTags.CAN_BREATHE_UNDER_WATER) && mob.getMaxSpawnClusterSize() == 1
                && SpawnPlacements.isSpawnPositionOk(type, level, at) && mob.checkSpawnRules(level, MobSpawnType.NATURAL)
                && mob.checkSpawnObstruction(level) && !SpawnPlacements.checkSpawnRules(type, level, MobSpawnType.NATURAL, at, level.random),
                "spawn registration, breathing or artificial inland pool failed");
        test.assertTrue(level.addFreshEntity(mob) && !Tidecoil.alone(level, at.east(30)) && Tidecoil.alone(level, at.east(36)),
                "density boundary failed");
        mob.hurt(level.damageSources().genericKill(), 1000);
        int sinew = 0, shards = 0, crystals = 0;
        for (var drop : level.getEntitiesOfClass(ItemEntity.class, new AABB(at).inflate(2))) {
            var item = drop.getItem();
            if (item.is(Materials.SINEW.get())) sinew += item.getCount();
            if (item.is(Items.PRISMARINE_SHARD)) shards += item.getCount();
            if (item.is(Items.PRISMARINE_CRYSTALS)) crystals += item.getCount();
        }
        test.assertTrue(sinew >= 1 && sinew <= 2 && shards >= 2 && shards <= 4 && crystals <= 1,
                "missing or duplicated tidecoil material");
        test.succeed();
    }

    @GameTest(template = "den_site", batch = "tidecoil_combat")
    public static void fixedLaneAndSideStep(GameTestHelper test) {
        var at = pool(test);
        var mob = swimmer(test, at);
        var p = diver(test, at);
        float hp = p.getHealth();
        startSurge(test, mob, p);
        p.setPos(at.east(6).getBottomCenter().add(0, 0, 1.25));
        for (int i = 0; i < 11; i++) {
            step(mob);
            test.assertTrue(mob.surging() && Math.abs(mob.getZ() - at.getCenter().z) < .01,
                    "serpent steered into a sidestep");
        }
        step(mob);
        test.assertTrue(!mob.surging() && mob.getTarget() == null && p.getHealth() == hp
                && mob.getX() > at.getX() + 8 && mob.getX() < at.getX() + 10, "failed dodge or unlimited pursuit");
        var stop = mob.position();
        step(mob);
        test.assertTrue(mob.getX() < stop.x, "missed strike did not turn away");
        test.succeed();
    }

    @GameTest(template = "den_site", batch = "tidecoil_combat")
    public static void contactOnceAndReload(GameTestHelper test) {
        var at = pool(test);
        var mob = swimmer(test, at);
        var p = diver(test, at);
        float hp = p.getHealth();
        startSurge(test, mob, p);
        step(mob);
        test.assertTrue(mob.surging() && !mob.doHurtTarget(p), "remote bite");
        var save = mob.saveWithoutId(new CompoundTag());
        var copy = swimmer(test, at);
        copy.load(save);
        copy.setTarget(p);
        step(copy);
        test.assertTrue(!copy.surging() && copy.getTarget() == null
                && copy.getDeltaMovement().length() < .1, "reload resumed an saved dash");
        for (int i = 0; i < 12 && mob.surging(); i++) step(mob);
        float after = p.getHealth();
        test.assertTrue(after < hp && !mob.surging(), "direct hit did not settle");
        p.invulnerableTime = 0;
        test.assertTrue(!mob.doHurtTarget(p) && p.getHealth() == after, "second contact on one surge");
        mob.setTarget(p);
        step(mob);
        test.assertTrue(mob.getTarget() == null, "cooldown skipped");
        test.succeed();
    }

    @GameTest(template = "den_site", batch = "tidecoil_combat")
    public static void boatSurfaceBankAndCover(GameTestHelper test) {
        var level = test.getLevel();
        var at = pool(test);
        var mob = swimmer(test, at);
        var p = diver(test, at);
        var boat = EntityType.BOAT.create(level);
        boat.setPos(p.position());
        startSurge(test, mob, p);
        step(mob);
        test.assertTrue(p.startRiding(boat, true) && !mob.canAttack(p) && !mob.doHurtTarget(boat), "boat was targeted");
        step(mob);
        test.assertTrue(!mob.surging() && mob.getTarget() == null && boat.getDamage() == 0, "pursued passenger");
        p.stopRiding();
        p.setPos(at.east(6).above(4).getBottomCenter());
        test.assertTrue(!mob.canAttack(p), "breathing space did not break aggro");
        p.setPos(at.east(6).south(4).above(6).getBottomCenter());
        test.assertTrue(!mob.canAttack(p) && !mob.doHurtTarget(p), "dry bank attack");
        var ambush = swimmer(test, at);
        var next = diver(test, at);
        startSurge(test, ambush, next);
        level.setBlockAndUpdate(at.east(3), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(at.east(3).above(), Blocks.STONE.defaultBlockState());
        step(ambush);
        test.assertTrue(!ambush.surging() && ambush.getTarget() == null
                && level.getBlockState(at.east(3)).is(Blocks.STONE), "cover failed to interrupt the strike");
        test.succeed();
    }

    @GameTest(template = "den_site", batch = "tidecoil_combat")
    public static void wideShoulderAndShallows(GameTestHelper test) {
        var at = pool(test);
        var mob = swimmer(test, at);
        var p = diver(test, at);
        float health = p.getHealth();
        mob.setTarget(p);
        // The ray to the diver stays clear, but one side of the body cannot pass.
        var edge = at.east(2).south();
        test.getLevel().setBlock(edge, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        step(mob);
        test.assertTrue(!mob.surging() && mob.getTarget() == null && mob.position().equals(at.getBottomCenter())
                && p.getHealth() == health, "shoulder clipped through a reef");
        step(mob);
        test.assertTrue(mob.getX() < at.getCenter().x, "failed to back away from reef");
        test.getLevel().setBlock(edge, Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS);

        var rising = swimmer(test, at.above(3));
        rising.setDeltaMovement(0, .8, 0);
        rising.travel(Vec3.ZERO);
        test.assertTrue(rising.position().equals(at.above(3).getBottomCenter()), "left deep water");
        step(rising);
        test.assertTrue(rising.getY() < at.getY() + 3, "stuck at the surface");

        var shoal = swimmer(test, at);
        test.getLevel().setBlock(edge.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        shoal.setDeltaMovement(.74, 0, 0);
        shoal.travel(Vec3.ZERO);
        test.assertTrue(shoal.position().equals(at.getBottomCenter()), "swam onto a shallow shelf");
        step(shoal);
        test.assertTrue(shoal.getX() < at.getCenter().x, "stuck on a shallow shelf");

        var displaced = swimmer(test, at.above(4));
        test.assertTrue(!displaced.canAttack(p), "attack from exposed waterline");
        for (int i = 0; i < 8; i++) step(displaced);
        test.assertTrue(displaced.getY() < at.getY() + 3.55 && displaced.canAttack(p), "failed to dive back into deep water");
        test.succeed();
    }

    @GameTest(template = "den_site", batch = "tidecoil_swim")
    public static void underwaterMovement(GameTestHelper test) {
        var at = pool(test);
        var mob = swimmer(test, at);
        test.assertTrue(test.getLevel().addFreshEntity(mob), "swimmer missing");
        test.runAfterDelay(25, () -> {
            test.assertTrue(mob.isAlive() && mob.isInWater() && mob.getAirSupply() == mob.getMaxAirSupply()
                    && mob.position().distanceTo(at.getBottomCenter()) > .5 && !mob.surging(),
                    "stationary, beached or drowning");
            mob.discard();
            test.succeed();
        });
    }
}
