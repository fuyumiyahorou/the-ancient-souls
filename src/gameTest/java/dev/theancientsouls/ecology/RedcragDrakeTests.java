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
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class RedcragDrakeTests {
    private static BlockPos arena(GameTestHelper test) {
        var level = test.getLevel();
        var start = test.absolutePos(new BlockPos(7, 5, 12));
        for (int x = -2; x <= 12; x++) for (int z = -5; z <= 5; z++) {
            var at = start.offset(x, 0, z);
            level.setBlock(at.below(), Blocks.STONE.defaultBlockState(), 2);
            for (int i = 0; i < 4; i++) level.setBlock(at.above(i), Blocks.AIR.defaultBlockState(), 2);
        }
        return start;
    }

    private static RedcragDrake drake(GameTestHelper test, BlockPos at, boolean deep) {
        var mob = RedcragDrake.TYPE.get().create(test.getLevel());
        mob.setPos(at.getBottomCenter());
        mob.setOnGround(true);
        mob.bindNest(at, deep);
        return mob;
    }

    private static Cow prey(GameTestHelper test, BlockPos pos) {
        var cow = EntityType.COW.create(test.getLevel());
        cow.setPos(pos.getBottomCenter());
        cow.setNoAi(true);
        test.assertTrue(test.getLevel().addFreshEntity(cow), "missing prey");
        return cow;
    }

    @GameTest(template = "site", batch = "drake_age")
    public static void legacyHatchlingAndAdultDimensions(GameTestHelper test) {
        var home = arena(test);
        var dragon = RedcragDrake.TYPE.get().create(test.getLevel());
        test.assertTrue(!dragon.isBaby() && dragon.getBbWidth() == 3.8F && dragon.getBbHeight() == 3.55F
                && dragon.getEyeHeight() == 2.92F && dragon.getMaxHealth() == 80
                && dragon.getAttributeValue(Attributes.ATTACK_DAMAGE) == 9
                && dragon.getAmbientSound() == net.minecraft.sounds.SoundEvents.RAVAGER_AMBIENT,
                "unbound drake should be adult");
        dragon.setPos(home.getBottomCenter());
        dragon.bindNest(home, true);
        var bounds = dragon.getBoundingBoxForCulling();
        test.assertTrue(bounds.getXsize() == 16 && bounds.getZsize() == 16
                && bounds.minY == dragon.getY() - 5 && bounds.maxY == dragon.getY() + 9,
                "adult wing or tail culling");
        dragon.setHealth(29);
        var saved = dragon.saveWithoutId(new CompoundTag());
        saved.remove("MythGrowingTicks");
        for (int i = 0; i < 3; ++i) {
            dragon = RedcragDrake.TYPE.get().create(test.getLevel());
            dragon.load(saved);
            test.assertTrue(dragon.isBaby() && dragon.getBbWidth() == 2.35F && dragon.getBbHeight() == 1.95F
                    && dragon.getEyeHeight() == 1.52F && dragon.nest().equals(home) && dragon.denWatcher()
                    && dragon.getHealth() == 29 && dragon.getMaxHealth() == 58
                    && dragon.getAttributeValue(Attributes.ATTACK_DAMAGE) == 7, "legacy deep reload " + i);
            saved = dragon.saveWithoutId(new CompoundTag());
            test.assertTrue(saved.getInt("MythGrowingTicks") == (i == 0 ? 24000 : 387), "age reset " + i);
            saved.putInt("MythGrowingTicks", 387);
        }
        var cow = prey(test, home.east(4));
        test.assertTrue(!dragon.doHurtTarget(cow), "juvenile used an adult's reach");
        dragon.setBaby(false);
        test.assertTrue(!dragon.isBaby() && dragon.getBbWidth() == 3.8F && dragon.getHealth() == 56
                && dragon.getMaxHealth() == 112 && dragon.getAttributeValue(Attributes.ATTACK_DAMAGE) == 12
                && dragon.doHurtTarget(cow), "growth lost health fraction, dimensions or reach");
        var copy = RedcragDrake.TYPE.get().create(test.getLevel());
        copy.load(dragon.saveWithoutId(new CompoundTag()));
        test.assertTrue(!copy.isBaby() && copy.getHealth() == 56 && copy.getBbHeight() == 3.55F
                && copy.getEyeHeight() == 2.92F, "adult reload");
        test.succeed();
    }

    @GameTest(template = "site", batch = "drake_age")
    public static void youngAndAdultFireReach(GameTestHelper test) {
        var home = arena(test);
        var young = drake(test, home, false);
        young.setBaby(true);
        var adult = drake(test, home, false);
        var cow = prey(test, home.east(9));
        young.setTarget(cow);
        adult.setTarget(cow);
        young.customServerAiStep();
        test.assertTrue(!young.breathing() && cow.getHealth() == cow.getMaxHealth(), "juvenile fired too far");
        adult.customServerAiStep();
        test.assertTrue(adult.breathing() && cow.getHealth() < cow.getMaxHealth(), "adult missed outer fire range");
        var damage = cow.getMaxHealth() - cow.getHealth();
        cow.setPos(home.east(6).getBottomCenter());
        cow.setHealth(cow.getMaxHealth());
        cow.invulnerableTime = 0;
        young.customServerAiStep();
        test.assertTrue(young.breathing() && cow.getHealth() < cow.getMaxHealth()
                && cow.getMaxHealth() - cow.getHealth() < damage, "juvenile guard did not use weaker breath");
        test.succeed();
    }

    @GameTest(template = "site", batch = "drake_fire")
    public static void lockedConeAndCover(GameTestHelper test) {
        var level = test.getLevel();
        var home = arena(test);
        var mob = drake(test, home, false);
        var front = prey(test, home.east(5));
        var inside = prey(test, home.east(5).south(2));
        var outside = prey(test, home.east(4).south(4));
        var covered = prey(test, home.east(5).north(2));
        var pet = EntityType.WOLF.create(level);
        pet.setTame(true, false);
        pet.setPos(home.east(4).south().getBottomCenter());
        level.addFreshEntity(pet);
        float petHealth = pet.getHealth();
        var wall = home.east(3).north();
        level.setBlock(wall, Blocks.STONE.defaultBlockState(), 2);
        level.setBlock(wall.above(), Blocks.STONE.defaultBlockState(), 2);
        mob.setTarget(front);
        mob.customServerAiStep();
        test.assertTrue(mob.breathing() && front.getHealth() < front.getMaxHealth()
                && inside.getHealth() < inside.getMaxHealth(), "missing immediate or collateral fire damage");
        test.assertTrue(outside.getHealth() == outside.getMaxHealth() && covered.getHealth() == covered.getMaxHealth()
                && !mob.canAttack(pet) && pet.getHealth() == petHealth, "hit outside cone, behind wall or tamed pet");
        float hurt = front.getHealth();
        front.setPos(home.east(4).south(3).getBottomCenter());
        front.invulnerableTime = 0;
        inside.invulnerableTime = 0;
        float beforeSecond = inside.getHealth();
        for (int i = 0; i < 10; i++) mob.customServerAiStep();
        test.assertTrue(mob.breathing() && front.getHealth() == hurt && inside.getHealth() < beforeSecond,
                "breath tracked sidestep or missed second pulse");
        for (int i = 0; i < 5; i++) mob.customServerAiStep();
        test.assertTrue(!mob.breathing() && level.getBlockState(wall).is(Blocks.STONE)
                && level.getBlockState(wall.above()).is(Blocks.STONE), "jaw did not close or damaged shelter");
        test.succeed();
    }

    @GameTest(template = "site", batch = "drake_hunt", timeoutTicks = 200)
    public static void huntsWildPreyInActualTicks(GameTestHelper test) {
        var home = arena(test);
        var mob = drake(test, home, false);
        var named = prey(test, home.east(3));
        named.setCustomName(Component.literal("Hearth"));
        var wild = prey(test, home.east(6));
        mob.getRandom().setSeed(77113L);
        test.assertTrue(!mob.canAttack(named) && mob.canAttack(wild) && test.getLevel().addFreshEntity(mob),
                "wrong initial prey eligibility");
        // No target injection. Exercise the animal selector, the live server tick and synced jaw state.
        test.succeedWhen(() -> test.assertTrue(mob.getTarget() == wild && mob.breathing()
                && wild.getHealth() < wild.getMaxHealth() && named.getHealth() == named.getMaxHealth(),
                "failed to catch wild prey while sparing the named animal"));
    }

    @GameTest(template = "site", batch = "drake_cover")
    public static void interruptedAttackAndBite(GameTestHelper test) {
        var level = test.getLevel();
        var home = arena(test);
        var mob = drake(test, home, false);
        var target = prey(test, home.east(6));
        mob.setTarget(target);
        mob.customServerAiStep();
        test.assertTrue(mob.breathing(), "no sustained breath");
        // The adult sees over the near edge. The neck and flame must not cross it.
        var wall = home.east(2);
        level.setBlock(wall, Blocks.STONE.defaultBlockState(), 2);
        level.setBlock(wall.above(), Blocks.STONE.defaultBlockState(), 2);
        mob.customServerAiStep();
        target.setPos(home.east(4).getBottomCenter());
        target.invulnerableTime = 0;
        test.assertTrue(!mob.breathing() && mob.getTarget() == null && !mob.doHurtTarget(target),
                "new cover failed to stop attack");
        level.setBlock(wall, Blocks.AIR.defaultBlockState(), 2);
        level.setBlock(wall.above(), Blocks.AIR.defaultBlockState(), 2);
        target.setHealth(target.getMaxHealth());
        target.setPos(home.east(4).getBottomCenter().add(.6, 0, 0));
        mob.setTarget(target);
        mob.customServerAiStep();
        test.assertTrue(mob.getDeltaMovement().x > .4 && mob.getDeltaMovement().y > 0, "missing ground pounce");
        target.setPos(home.east(4).getBottomCenter());
        test.assertTrue(mob.doHurtTarget(target) && target.getHealth() < target.getMaxHealth(), "missed bite");
        target.invulnerableTime = 0;
        test.assertTrue(!mob.doHurtTarget(target), "bit twice without cooldown");
        test.succeed();
    }

    @GameTest(template = "site", batch = "drake_save")
    public static void deepNestAndCooldown(GameTestHelper test) {
        var home = arena(test);
        var deep = drake(test, home, true);
        var surface = drake(test, home, false);
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        player.setPos(home.east(18).getBottomCenter());
        test.assertTrue(!surface.canAttack(player) && deep.canAttack(player)
                && deep.getMaxHealth() > surface.getMaxHealth()
                && deep.getAttributeValue(Attributes.ATTACK_DAMAGE) > surface.getAttributeValue(Attributes.ATTACK_DAMAGE),
                "incorrect nest range or strength");
        var target = prey(test, home.east(8));
        deep.setTarget(target);
        deep.customServerAiStep();
        test.assertTrue(deep.breathing() && target.getHealth() < target.getMaxHealth(), "deep breath did not reach");
        deep.setHealth(42);
        var saved = deep.saveWithoutId(new CompoundTag());
        var copy = RedcragDrake.TYPE.get().create(test.getLevel());
        copy.load(saved);
        test.assertTrue(copy.denWatcher() && copy.nest().equals(home) && copy.isPersistenceRequired()
                && copy.getHealth() == 42 && copy.getMaxHealth() == deep.getMaxHealth()
                && copy.getPersistentData().getBoolean(Elites.ELITE) && !copy.breathing(),
                "reload lost nest, healed, or replayed attack");
        copy.setTarget(target);
        for (int i = 0; i < 74; i++) copy.customServerAiStep();
        test.assertTrue(!copy.breathing(), "reloading reset cooldown");
        copy.customServerAiStep();
        test.assertTrue(copy.breathing(), "breath failed to recover after reload");
        test.succeed();
    }

    @GameTest(template = "site", batch = "drake_return", timeoutTicks = 120)
    public static void abandonIntruderAndWalkHome(GameTestHelper test) {
        var home = arena(test);
        var mob = drake(test, home, false);
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        mob.setPos(home.east(10).getBottomCenter());
        player.setPos(home.east(15).getBottomCenter());
        test.assertTrue(mob.canAttack(player), "ignored intruder");
        mob.setTarget(player);
        mob.customServerAiStep();
        test.assertTrue(mob.breathing(), "did not confront intruder");
        player.setPos(home.east(17).getBottomCenter());
        mob.customServerAiStep();
        test.assertTrue(!mob.breathing() && mob.getTarget() == null && !mob.canAttack(player),
                "followed a retreating intruder outside the boundary");
        player.setPos(home.east(11).getBottomCenter());
        test.assertTrue(!mob.canAttack(player) && !mob.doHurtTarget(player), "ambushed during return");
        test.assertTrue(test.getLevel().addFreshEntity(mob), "missing returner");
        test.succeedWhen(() -> test.assertTrue(mob.isAlive() && mob.onGround() && mob.canAttack(player)
                && mob.position().distanceToSqr(home.getBottomCenter()) <= 9, "did not walk back to nest"));
    }
}
