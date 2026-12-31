package dev.theancientsouls.bosses;

import dev.theancientsouls.TheAncientSouls;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.SmallFireball;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class GuardianTests {
    private static final BlockPos AT = new BlockPos(7,9,7);

    private static <T extends Mob> T guardian(GameTestHelper test, EntityType<T> type, BlockPos at) {
        var mob = type.create(test.getLevel());
        var home = test.absolutePos(at);
        mob.setPos(home.getBottomCenter());
        GuardianCombat.bind(mob, home);
        return mob;
    }

    private static void advance(GameTestHelper test, Mob mob, int steps) {
        // Each step represents ten elapsed game ticks on this detached specimen.
        for (int i=0; i<steps; ++i) {
            mob.getPersistentData().putLong(TheAncientSouls.MOD_ID + ":guardian_sample", test.getLevel().getGameTime() - 10);
            GuardianCombat.advance(test.getLevel(),mob);
        }
    }

    @GameTest(template="site")
    public static void guardRushAndCover(GameTestHelper test) {
        var world = test.getLevel();
        var stray = guardian(test, EntityType.STRAY, AT);
        var target = EntityType.COW.create(world);
        target.setPos(test.absolutePos(AT.east(5)).getBottomCenter());
        stray.setTarget(target);
        stray.setOnGround(true);
        test.setBlock(AT.east(2).below(), Blocks.STONE);
        test.setBlock(AT.east(1).below(), Blocks.STONE);
        test.setBlock(AT.east(3).above(), Blocks.STONE);
        advance(test,stray,4);
        test.assertTrue(stray.getDeltaMovement().lengthSqr() == 0, "rushed through cover");
        test.setBlock(AT.east(3).above(), Blocks.AIR);
        stray.getSensing().tick();
        advance(test,stray,1);
        test.assertTrue(stray.getDeltaMovement().horizontalDistance() > .7, "did not close gap");
        stray.setDeltaMovement(0,0,0);
        advance(test,stray,6);
        test.assertTrue(stray.getDeltaMovement().lengthSqr()==0,"ignored cooldown");
        stray.setHealth(stray.getMaxHealth()/2);
        advance(test,stray,1);
        test.assertTrue(stray.getDeltaMovement().horizontalDistance() > .9,"missing second phase");
        test.succeed();
    }

    @GameTest(template="site")
    public static void guardianVolley(GameTestHelper test) {
        var world = test.getLevel();
        var blaze = guardian(test, EntityType.BLAZE, AT);
        var cow = EntityType.COW.create(world);
        cow.setPos(test.absolutePos(AT.east(6)).getBottomCenter());
        blaze.setTarget(cow);
        var area = blaze.getBoundingBox().inflate(2);
        test.setBlock(AT.east(3).above(), Blocks.STONE);
        advance(test, blaze, 5);
        test.assertTrue(world.getEntitiesOfClass(SmallFireball.class,area).isEmpty(),"shot through cover");
        test.setBlock(AT.east(3).above(), Blocks.AIR);
        blaze.getSensing().tick();
        advance(test, blaze, 1);
        test.assertTrue(world.getEntitiesOfClass(SmallFireball.class,area).size() == 2,"missing flank shots");
        blaze.setHealth(3);
        advance(test, blaze, 10);
        var shots = world.getEntitiesOfClass(SmallFireball.class,area);
        test.assertTrue(shots.size() == 5 && shots.stream().allMatch(s -> s.getOwner()==blaze), "lost owner or third shot");
        shots.forEach(SmallFireball::discard);
        test.succeed();
    }

    @GameTest(template="site")
    public static void guardianIslandAndRetreat(GameTestHelper test) {
        var world = test.getLevel();
        var phantom = guardian(test, EntityType.PHANTOM, AT);
        phantom.setPhantomSize(4);
        var target = EntityType.COW.create(world);
        target.setPos(test.absolutePos(AT.east(4)).getBottomCenter());
        phantom.setPos(test.absolutePos(AT.above(4)).getBottomCenter());
        phantom.setTarget(target);
        test.setBlock(AT.below(),Blocks.END_STONE);
        advance(test,phantom,4);
        test.assertTrue(target.getDeltaMovement().y > 0 && target.getDeltaMovement().horizontalDistance() > .4, "no low pass");
        var saved = phantom.saveWithoutId(new CompoundTag());
        var loaded = EntityType.PHANTOM.create(world);
        loaded.load(saved);
        var home = test.absolutePos(AT);
        test.assertTrue(GuardianCombat.rewardPoint(world,loaded).distanceTo(home.getBottomCenter()) < .5, "lost island home");
        loaded.addTag(TheAncientSouls.MOD_ID+":boss");
        world.addFreshEntity(loaded);
        loaded.moveTo(home.east(7), 0, 0);
        loaded.kill();
        var loot = world.getEntitiesOfClass(ItemEntity.class,new AABB(home).inflate(1), e -> e.getItem().is(Bosses.WIND.get()));
        test.assertTrue(loot.size()==1,"wing membrane dropped outside island");
        var other = guardian(test, EntityType.STRAY, AT);
        other.getPersistentData().putLong(TheAncientSouls.MOD_ID+":guardian_origin", home.above(150).asLong());
        advance(test,other,119);
        test.assertTrue(!other.isRemoved(),"abandoned guardian vanished too early");
        advance(test,other,1);
        test.assertTrue(other.isRemoved() && !other.isDeadOrDying(),"retreat should discard without killing");
        test.succeed();
    }
}
