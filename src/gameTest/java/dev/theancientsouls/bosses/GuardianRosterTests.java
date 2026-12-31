package dev.theancientsouls.bosses;

import com.mojang.authlib.GameProfile;
import java.util.ArrayList;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("the_ancient_souls")
@PrefixGameTestTemplate(false)
public class GuardianRosterTests {
    @GameTest(template = "site", batch = "guardian_roster")
    public static void singleTrophy(GameTestHelper test) {
        var world = test.getLevel();
        var mob = EntityType.BLAZE.create(world);
        mob.setPos(test.absolutePos(new BlockPos(8, 3, 8)).getCenter());
        mob.addTag(GuardianIdentity.MARK);
        GuardianCombat.bind(mob, mob.blockPosition().below());
        var cause = world.damageSources().generic();
        var first = new LivingDropsEvent(mob, cause, new ArrayList<>(), true);
        Bosses.reward(first);
        Bosses.reward(first);
        test.assertTrue(first.getDrops().size() == 1 && first.getDrops().iterator().next().getItem().is(Bosses.EMBER.get()),
                "double emission on repeated event");
        var reloaded = EntityType.BLAZE.create(world);
        reloaded.load(mob.saveWithoutId(new CompoundTag()));
        var replay = new LivingDropsEvent(reloaded, cause, new ArrayList<>(), true);
        Bosses.reward(replay);
        test.assertTrue(replay.getDrops().isEmpty(), "duplicate trophy after reloading");
        System.out.println("TAS_GUARDIAN_TROPHY events=2 count=1 reload=0");
        test.succeed();
    }

    @GameTest(template = "site", batch = "guardian_roster")
    public static void absentGuardian(GameTestHelper test) {
        var level = test.getLevel();
        var player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "WatchTester"));
        player.setGameMode(GameType.SURVIVAL);
        var ground = test.absolutePos(new BlockPos(10, 3, 10));
        var cache = ground.north(2);
        level.setBlock(cache, Blocks.BARREL.defaultBlockState(), 2);
        level.getBlockEntity(cache).getPersistentData().putString("the_ancient_souls:shrine", "snow_tomb");
        level.setBlock(ground, Blocks.STONE.defaultBlockState(), 2);
        player.setPos(cache.east().getBottomCenter());
        player.setShiftKeyDown(true);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.AMETHYST_SHARD, 4));
        Runnable offer = () -> Bosses.summon(new PlayerInteractEvent.RightClickBlock(player, InteractionHand.MAIN_HAND,
                cache, new BlockHitResult(cache.getCenter(), Direction.UP, cache, false)));
        level.setBlock(ground.above(), Blocks.OBSIDIAN.defaultBlockState(), 2);
        offer.run();
        test.assertTrue(player.getMainHandItem().getCount() == 4, "blocked offering consumed a shard");
        level.setBlock(ground.above(), Blocks.AIR.defaultBlockState(), 2);
        offer.run();
        var mob = test.findOneEntity(EntityType.STRAY);
        var imposter = EntityType.STRAY.create(level);
        imposter.setCustomName(mob.getCustomName());
        test.assertTrue(!GuardianIdentity.isGuardian(imposter) && GuardianIdentity.isGuardian(mob), "name grants a crown");
        CompoundTag stored = mob.saveWithoutId(new CompoundTag());
        mob.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
        var roster = GuardianRoster.get(level);
        var snapshot = roster.save(new CompoundTag(), level.registryAccess());
        test.assertTrue(level.getEntity(mob.getUUID()) == null && GuardianRoster.load(snapshot, level.registryAccess())
                .occupied(level, ground), "watch lost while unloaded");
        var list = snapshot.getList("Watches", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) list.getCompound(i).putLong("Deadline", level.getGameTime());
        test.assertTrue(!GuardianRoster.load(snapshot, level.registryAccess()).occupied(level, ground), "expired watch still busy");
        offer.run();
        test.assertTrue(player.getMainHandItem().getCount() == 3, "missing guardian summoned twice");
        var restored = EntityType.STRAY.create(level);
        restored.load(stored);
        test.assertTrue(level.addFreshEntity(restored) && restored.getUUID().equals(mob.getUUID())
                && GuardianIdentity.isGuardian(restored), "could not load original guardian");
        restored.discard();
        offer.run();
        var replacement = test.findOneEntity(EntityType.STRAY);
        test.assertTrue(!replacement.getUUID().equals(mob.getUUID()) && player.getMainHandItem().getCount() == 2,
                "challenge not released after discard");
        replacement.discard();
        System.out.println("TAS_GUARDIAN_ROSTER blocked=free unloaded=busy stale=free reload=same_uuid rematch=one_shard");
        test.succeed();
    }
}
