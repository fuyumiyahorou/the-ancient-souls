package dev.theancientsouls.bosses;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.souls.SoulOrb;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.SmallFireball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class GuardianRetreatTests {
    private static final String SAMPLE = TheAncientSouls.MOD_ID + ":guardian_sample";
    private static final String AWAY = TheAncientSouls.MOD_ID + ":guardian_away";

    private static FakePlayer challenger(GameTestHelper test, BlockPos home) {
        var player = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "tas-visitor"));
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(home.east(2).above().getBottomCenter());
        return player;
    }

    private static void offer(FakePlayer player, BlockPos cache) {
        var hit = new BlockHitResult(cache.getCenter(), Direction.UP, cache, false);
        Bosses.summon(new PlayerInteractEvent.RightClickBlock(player, InteractionHand.MAIN_HAND, cache, hit));
    }

    @GameTest(template = "site", batch = "guardian_retreat")
    public static void absentGuardReturnsToAirAboveIce(GameTestHelper test) {
        var world = test.getLevel();
        var home = test.absolutePos(new BlockPos(8, 8, 8)).above(72);
        var before = world.getBlockState(home.below());
        try {
            world.setBlock(home.below(), Blocks.BLUE_ICE.defaultBlockState(), 2);
            var mob = EntityType.STRAY.create(world);
            GuardianCombat.bind(mob, home);
            mob.setPos(home.east(30).getBottomCenter());
            mob.setHealth(7);
            var now = world.getGameTime();
            mob.getPersistentData().putLong(SAMPLE, now - 60);
            for (int i = 0; i < 6; i++) GuardianCombat.advance(world, mob);
            test.assertTrue(mob.blockPosition().equals(home) && mob.getHealth() == 7
                    && GuardianCombat.expiresAt(world, mob) == now + 1140, "incorrect regroup or reset");
        } finally { world.setBlock(home.below(), before, 2); }
        test.succeed();
    }

    @GameTest(template = "site", batch = "guardian_retreat")
    public static void retreatAndChallengeAgain(GameTestHelper test) {
        var world = test.getLevel();
        // Keep other tests' connected players outside this encounter's radius.
        var home = test.absolutePos(new BlockPos(8, 8, 8)).above(72);
        var cache = home.north(2);
        world.setBlock(home, Blocks.STONE.defaultBlockState(), 2);
        world.setBlock(cache, Blocks.BARREL.defaultBlockState(), 2);
        world.getBlockEntity(cache).getPersistentData().putString(TheAncientSouls.MOD_ID + ":shrine", "snow_tomb");
        var player = challenger(test, home);
        var start = player.position();
        player.setShiftKeyDown(true);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.AMETHYST_SHARD, 3));
        var area = new AABB(home).inflate(5);
        offer(player, cache);
        offer(player, cache);
        var first = world.getEntitiesOfClass(net.minecraft.world.entity.monster.Stray.class, area, GuardianIdentity::isGuardian);
        test.assertTrue(first.size() == 1 && player.getMainHandItem().getCount() == 2, "initial challenge charged twice");
        var guardian = first.getFirst();
        test.assertTrue(GuardianCombat.expiresAt(world, guardian) == world.getGameTime() + 1200, "wrong first deadline");
        player.setPos(home.east(60).getBottomCenter());
        guardian.setNoAi(true);
        GuardianCombat.advance(world, guardian);
        test.assertTrue(guardian.getTarget() == null, "chased departing player");
        // Simulate an unloaded interval; the final twelve ticks run on the actual server.
        guardian.getPersistentData().putLong(SAMPLE, world.getGameTime() - 1188);
        test.runAfterDelay(6, () -> test.assertTrue(guardian.isAlive(), "retreated early"));
        test.runAfterDelay(18, () -> {
            test.assertTrue(guardian.isRemoved() && !guardian.isDeadOrDying(), "did not retreat on time");
            test.assertTrue(world.getEntitiesOfClass(ItemEntity.class, area).isEmpty()
                    && world.getEntitiesOfClass(SoulOrb.class, area).isEmpty(), "retreat granted a reward");
            player.setPos(start);
            offer(player, cache);
            var next = world.getEntitiesOfClass(net.minecraft.world.entity.monster.Stray.class, area, GuardianIdentity::isGuardian);
            test.assertTrue(next.size() == 1 && next.getFirst() != guardian && player.getMainHandItem().getCount() == 1,
                    "retreat blocked or overcharged the next challenge");
            next.getFirst().discard();
            world.setBlock(home, Blocks.AIR.defaultBlockState(), 2);
            world.setBlock(cache, Blocks.AIR.defaultBlockState(), 2);
            System.out.println("TAS_RETREAT first=1 duplicate=0 timeout=1200 drops=0 souls=0 rematch=1");
            test.succeed();
        });
    }

    @GameTest(template = "site")
    public static void guardianReloadDeadline(GameTestHelper test) {
        var world = test.getLevel();
        var home = test.absolutePos(new BlockPos(8, 8, 8));
        var original = EntityType.BLAZE.create(world);
        original.setPos(home.above().getBottomCenter());
        original.addTag(GuardianIdentity.MARK);
        GuardianCombat.bind(original, home);
        original.getPersistentData().putInt(AWAY, 600);
        original.getPersistentData().putLong(SAMPLE, world.getGameTime() - 599);
        var saved = original.saveWithoutId(new CompoundTag());
        var loaded = EntityType.BLAZE.create(world);
        // Entity.load retains the NeoForgeData compound by reference. Model separate disk reads.
        loaded.load(saved.copy());
        var before = loaded.getPersistentData().copy();
        test.assertTrue(GuardianCombat.expiresAt(world, loaded) == world.getGameTime() + 1
                && !GuardianCombat.expired(world, loaded) && before.equals(loaded.getPersistentData()),
                "reload or deadline query changed the remaining time");
        var visitor = challenger(test, home);
        loaded.setTarget(visitor);
        GuardianCombat.checkRange(new EntityTickEvent.Pre(loaded));
        test.assertTrue(GuardianCombat.expiresAt(world, loaded) == world.getGameTime() + 1200,
                "arrival one tick before expiry ignored");
        var stale = EntityType.BLAZE.create(world);
        stale.load(saved.copy());
        stale.getPersistentData().putLong(SAMPLE, world.getGameTime() - 600);
        stale.setTarget(visitor);
        test.assertTrue(stale.getPersistentData().getInt(AWAY) == 600 && GuardianCombat.expired(world, stale),
                "reload lost accumulated absence");
        test.assertTrue(!GuardianCombat.advance(world, stale)
                && stale.isRemoved() && !stale.isDeadOrDying(), "stale fight revived on arrival");
        System.out.println("TAS_RETREAT persisted=600 unloaded=599 return=reset expiredReload=discard");
        test.succeed();
    }

    @GameTest(template = "site")
    public static void guardianBoundary(GameTestHelper test) {
        var world = test.getLevel();
        var at = test.absolutePos(new BlockPos(8, 8, 8));
        var edge = at.west(46);
        var blaze = EntityType.BLAZE.create(world);
        blaze.setPos(at.getBottomCenter());
        blaze.addTag(GuardianIdentity.MARK);
        GuardianCombat.bind(blaze, edge);
        var cow = EntityType.COW.create(world);
        cow.setPos(at.east().getBottomCenter());
        blaze.setTarget(cow);
        test.assertTrue(blaze.getTarget() == cow, "valid in-bounds target rejected");
        cow.setPos(at.east(3).getBottomCenter());
        GuardianCombat.checkRange(new EntityTickEvent.Pre(blaze));
        blaze.setTarget(cow);
        test.assertTrue(blaze.getTarget() == null, "vanilla AI reacquired a target outside the arena");
        test.assertTrue(!cow.hurt(world.damageSources().mobAttack(blaze), 3)
                && !blaze.hurt(world.damageSources().mobAttack(cow), 3), "damage crossed arena boundary");
        var shot = new SmallFireball(world, blaze, new Vec3(1, 0, 0));
        shot.setPos(blaze.getEyePosition());
        world.addFreshEntity(shot);
        var hit = NeoForge.EVENT_BUS.post(new ProjectileImpactEvent(shot, new EntityHitResult(cow)));
        test.assertTrue(hit.isCanceled() && shot.isRemoved(), "fireball crossed arena boundary");
        var wing = EntityType.PHANTOM.create(world);
        wing.setPos(at.above(65).getBottomCenter());
        GuardianCombat.bind(wing, at);
        GuardianCombat.advance(world, wing);
        test.assertTrue(at.closerToCenterThan(wing.position(), 10), "wing guardian stranded above the arena");
        System.out.println("TAS_RETREAT radius=48 targets=bounded melee=bounded fireball=bounded wing=returned");
        test.succeed();
    }
}
