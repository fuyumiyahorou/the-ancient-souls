package dev.theancientsouls.ecology;

import dev.theancientsouls.TheAncientSouls;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class DrakeFlightTests {
    private static final String BATCH = "drake_flight";

    private static BlockPos arena(GameTestHelper test) {
        var home = test.absolutePos(new BlockPos(7, 6, 11));
        var level = test.getLevel();
        for (int x = -5; x <= 14; ++x) for (int z = -5; z <= 6; ++z) {
            var at = home.offset(x, 0, z);
            level.setBlock(at.below(), Blocks.STONE.defaultBlockState(), 2);
            for (int y = 0; y <= 12; ++y) level.setBlock(at.above(y), Blocks.AIR.defaultBlockState(), 2);
        }
        return home;
    }

    private static RedcragDrake drake(GameTestHelper test, BlockPos home, boolean deep) {
        var mob = RedcragDrake.TYPE.get().create(test.getLevel());
        mob.setPos(home.getBottomCenter());
        mob.bindNest(home, deep);
        mob.setOnGround(true);
        mob.getRandom().setSeed(77113L);
        return mob;
    }

    private static Cow prey(GameTestHelper test, BlockPos home) {
        var cow = EntityType.COW.create(test.getLevel());
        cow.setPos(home.east(11).getBottomCenter());
        cow.setNoAi(true);
        test.assertTrue(test.getLevel().addFreshEntity(cow) && Cragplume.exposed(cow), "missing open pasture");
        return cow;
    }

    @GameTest(template = "site", batch = BATCH, skyAccess = true)
    public static void caveRoofAndWingClearance(GameTestHelper test) {
        var home = arena(test);
        var level = test.getLevel();
        var cow = prey(test, home);
        var deep = drake(test, home, true);
        deep.setTarget(cow);
        deep.customServerAiStep();
        test.assertTrue(!deep.airborne() && deep.getTarget() == cow, "deep den used aerial pursuit");
        var mob = drake(test, home, false);
        var legacy = mob.saveWithoutId(new CompoundTag());
        legacy.remove("DrakeAirborne");
        legacy.remove("DrakeLanding");
        legacy.remove("FlightCooldown");
        mob.load(legacy);
        test.assertTrue(!mob.airborne() && !mob.isNoGravity() && home.equals(mob.nest()), "old nest changed");
        mob.setTarget(cow);
        for (var roof : new BlockPos[]{home.above(12), home.north(2).above(10), cow.blockPosition().above(4)}) {
            level.setBlock(roof, Blocks.STONE.defaultBlockState(), 2);
            mob.customServerAiStep();
            test.assertTrue(!mob.airborne() && level.getBlockState(roof).is(Blocks.STONE),
                    "ignored roof or insufficient takeoff clearance " + roof);
            level.setBlock(roof, Blocks.AIR.defaultBlockState(), 2);
        }
        mob.customServerAiStep();
        test.assertTrue(mob.airborne() && mob.getDeltaMovement().y > 0, "open legacy nest did not launch");
        cow.setPos(home.east(12).south(11).getBottomCenter());
        mob.customServerAiStep();
        test.assertTrue(mob.getTarget() == null && !mob.diving() && !mob.canAttack(cow), "left territory in pursuit");
        test.succeed();
    }

    private enum Trial { HUNT, DODGE, SHELTER, NAME, RELOAD, PERCH }

    // PressureCombat scales both values on level join, including rejoining a saved dive.
    // Verify the age-specific base independently, then compare the unscaled wound in HP.
    private static void health(GameTestHelper test,RedcragDrake mob,int base,int points) {
        double maximum=mob.getMaxHealth();
        double unscaled=mob.getHealth()*base/maximum;
        test.assertTrue(mob.getAttributeBaseValue(Attributes.MAX_HEALTH)==base && maximum>=base
                && Math.abs(unscaled-points)<.0001,"drake health "+mob.getHealth()+"/"+maximum
                +" base="+mob.getAttributeBaseValue(Attributes.MAX_HEALTH)+" expected="+points+"/"+base);
    }

    private static void flight(GameTestHelper test, Trial trial) {
        var level = test.getLevel();
        var home = arena(test);
        var cow = prey(test, home);
        var roof = cow.blockPosition().above(3);
        var obstruction = home.north(2).above(2);
        var original = drake(test, home, false);
        original.setHealth(41);
        // Exercise natural target acquisition on the complete hunt.
        if (trial != Trial.HUNT) original.setTarget(cow);
        test.assertTrue(level.addFreshEntity(original), "drake spawn");
        test.onEachTick(new Runnable() {
            RedcragDrake mob = original;
            boolean west, south, dived, returning;
            int hits;
            float health = cow.getHealth();

            @Override public void run() {
                var offset = mob.position().subtract(home.getBottomCenter());
                health(test,mob,80,41);
                test.assertTrue(mob.isAlive() && !mob.breathing()
                        && !mob.isBaby() && offset.y <= 8.01 && offset.lengthSqr() <= 16 * 16
                        && level.noBlockCollision(mob, mob.getBoundingBox()), trial + " unsafe flight " + offset);
                if (cow.getHealth() != health) {
                    ++hits;
                    test.assertTrue((trial == Trial.HUNT || trial == Trial.PERCH) && dived && hits == 1 && cow.getHealth() < health,
                            trial + " unexpected damage " + cow.getHealth());
                    health = cow.getHealth();
                    cow.invulnerableTime = 0;
                }
                if (returning) {
                    test.assertTrue(!mob.diving() && !mob.circling() && mob.getTarget() == null,
                            trial + " resumed attack on return");
                    if (!mob.airborne() && mob.onGround()) {
                        boolean hit = trial == Trial.HUNT || trial == Trial.PERCH;
                        test.assertTrue(!mob.isNoGravity() && hits == (hit ? 1 : 0), trial + " failed landing or hit count " + hits);
                        if (trial == Trial.PERCH) {
                            test.assertTrue(level.getBlockState(obstruction).is(Blocks.STONE) && offset.z > .9
                                    && offset.lengthSqr() < 6.25 && Math.abs(offset.y) < .01, "missed safe landing spot " + offset);
                        } else test.assertTrue(offset.lengthSqr() < 1, "did not return to nest center");
                        if (trial == Trial.SHELTER)
                            test.assertTrue(level.getBlockState(roof).is(Blocks.STONE), "destroyed shelter");
                        test.assertTrue(mob.saveWithoutId(new CompoundTag()).getInt("FlightCooldown") > 0,
                                "lost flight cooldown");
                        test.succeed();
                    }
                    return;
                }
                if (!mob.airborne()) return;
                if (offset.y > 6.8) {
                    west |= offset.x < -2;
                    south |= offset.z > 2;
                }
                if (mob.diving() && !dived) {
                    test.assertTrue(west && south && hits == 0 && !mob.doHurtTarget(cow), "missing orbit or early bite");
                    dived = true;
                    if (trial == Trial.DODGE) cow.setPos(home.east(11).south(4).getBottomCenter());
                    if (trial == Trial.SHELTER) level.setBlock(roof, Blocks.STONE.defaultBlockState(), 2);
                    if (trial == Trial.NAME) cow.setCustomName(Component.literal("Hearth"));
                    if (trial == Trial.PERCH) level.setBlock(obstruction, Blocks.STONE.defaultBlockState(), 2);
                }
                if (trial == Trial.RELOAD && mob.diving() && offset.x > 3) {
                    var saved = mob.saveWithoutId(new CompoundTag());
                    mob.discard();
                    mob = RedcragDrake.TYPE.get().create(level);
                    mob.load(saved);
                    test.assertTrue(level.addFreshEntity(mob) && mob.getUUID().equals(original.getUUID())
                            && mob.nest().equals(home) && mob.airborne() && !mob.diving()
                            && mob.getDeltaMovement().lengthSqr() == 0 && !mob.canAttack(cow), "unsafe dive reload");
                }
                if (dived && !mob.diving()) {
                    test.assertTrue(mob.getTarget() == null && !mob.canAttack(cow), trial + " did not disengage");
                    if (trial == Trial.DODGE)
                        test.assertTrue(offset.x > 8 && Math.abs(offset.z) < 1, "dive tracked sidestepping victim");
                    if (trial == Trial.NAME || trial == Trial.SHELTER)
                        test.assertTrue(offset.x < 2, trial + " did not abort immediately");
                    returning = true;
                }
            }
        });
    }

    @GameTest(template = "site", batch = BATCH, skyAccess = true, timeoutTicks = 400)
    public static void wildHuntOrbitDiveAndLanding(GameTestHelper test) { flight(test, Trial.HUNT); }

    @GameTest(template = "site", batch = BATCH, skyAccess = true, timeoutTicks = 240)
    public static void evadeMarkedStrike(GameTestHelper test) { flight(test, Trial.DODGE); }

    @GameTest(template = "site", batch = BATCH, skyAccess = true, timeoutTicks = 240)
    public static void shelterDuringDive(GameTestHelper test) { flight(test, Trial.SHELTER); }

    @GameTest(template = "site", batch = BATCH, skyAccess = true, timeoutTicks = 240)
    public static void protectedDuringDive(GameTestHelper test) { flight(test, Trial.NAME); }

    @GameTest(template = "site", batch = BATCH, skyAccess = true, timeoutTicks = 240)
    public static void reloadDuringDive(GameTestHelper test) { flight(test, Trial.RELOAD); }

    @GameTest(template = "site", batch = BATCH, skyAccess = true, timeoutTicks = 240)
    public static void avoidBlockedAdultLanding(GameTestHelper test) { flight(test, Trial.PERCH); }

    @GameTest(template = "site", batch = BATCH, skyAccess = true, timeoutTicks = 280)
    public static void finishGrowingOnlyAfterLanding(GameTestHelper test) {
        var home = arena(test);
        var cow = prey(test, home);
        var young = drake(test, home, false);
        young.setBaby(true);
        young.setHealth(20);
        var saved = young.saveWithoutId(new CompoundTag());
        saved.putInt("MythGrowingTicks", 1);
        young.load(saved);
        young.setTarget(cow);
        test.assertTrue(young.isBaby() && test.getLevel().addFreshEntity(young), "missing young sentry");
        test.onEachTick(new Runnable() {
            boolean flew, struck;

            @Override public void run() {
                if (young.airborne()) {
                    flew = true;
                    health(test,young,40,20);
                    test.assertTrue(young.isBaby() && young.getBbWidth() == 2.35F
                            && young.getY() <= home.getY() + 6, "grew during flight or used adult altitude");
                    if (cow.getHealth() < cow.getMaxHealth()) {
                        struck = true;
                        cow.setCustomName(Component.literal("Hearth"));
                    }
                }
                if (!young.isBaby()) {
                    health(test,young,80,40);
                    test.assertTrue(flew && struck && young.onGround()
                            && young.getBbWidth() == 3.8F && young.nest().equals(home)
                            && young.position().distanceToSqr(home.getBottomCenter()) < 1, "growth before safe landing");
                    test.succeed();
                }
            }
        });
    }
}
