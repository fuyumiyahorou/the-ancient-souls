package dev.theancientsouls;

import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.guide.Milestone;
import dev.theancientsouls.souls.SoulOrb;
import dev.theancientsouls.souls.Souls;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class SoulOrbTests {
    private static final BlockPos CENTER = new BlockPos(2, 1, 2);

    private static ServerPlayer join(GameTestHelper test) {
        var level = test.getLevel();
        UUID id = UUID.randomUUID();
        var profile = new GameProfile(id, "tas-" + id.toString().substring(0, 8));
        var cookie = new CommonListenerCookie(profile, 0, ClientInformation.createDefault(), false, ConnectionType.NEOFORGE);
        var player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        // placeNewPlayer skips negotiation. Advertise the registered play channels for real state sync.
        NetworkRegistry.configureMockConnection(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        test.setBlock(CENTER.below(), Blocks.STONE);
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(test.absolutePos(CENTER).getBottomCenter());
        player.getInventory().clearContent();
        return player;
    }

    private static void leave(ServerPlayer player) {
        player.disconnect();
        player.serverLevel().getServer().getPlayerList().remove(player);
    }

    private static SoulOrb load(GameTestHelper test, CompoundTag tag) {
        var orb = new SoulOrb(Souls.ORB.get(), test.getLevel());
        orb.load(tag);
        test.assertTrue(test.getLevel().addFreshEntity(orb), "orb load failed");
        return orb;
    }

    private static int value(SoulOrb orb) {
        return orb.saveWithoutId(new CompoundTag()).getInt("SoulValue");
    }

    @GameTest(template = "empty")
    public static void soulPurchaseRespawn(GameTestHelper test) {
        var p = join(test);
        try {
            var foot = test.absolutePos(CENTER);
            test.assertTrue(!Milestone.SKILL.done(p) && !Milestone.PERK.done(p),
                    "new player already completed soul allocation guidance");
            var bed = Blocks.RED_BED.defaultBlockState();
            var head = foot.relative(bed.getValue(BedBlock.FACING));
            var level = test.getLevel();
            level.setBlockAndUpdate(head.below(), Blocks.STONE.defaultBlockState());
            int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
            level.setBlock(foot, bed.setValue(BedBlock.PART, BedPart.FOOT), flags);
            level.setBlock(head, bed.setValue(BedBlock.PART, BedPart.HEAD), flags);
            PlayerState.setSouls(p, 95);
            test.assertTrue(!Milestone.SOUL.done(p), "manual balance credited a soul pickup");
            int skill = Souls.encode(false, 0, 2);
            int perk = Souls.encode(true, 0, 1);
            p.startSleeping(head);
            Souls.handleIntent(p, 0);
            Souls.handleIntent(p, -1);
            Souls.handleIntent(p, skill);
            test.assertTrue(PlayerState.souls(p) == 95, "closed panel charged for an upgrade");
            test.assertTrue(!Milestone.SKILL.done(p) && !Milestone.PERK.done(p),
                    "rejected closed-panel purchase completed guidance");
            Souls.handleIntent(p, 0);
            Souls.handleIntent(p, skill);
            Souls.handleIntent(p, skill);
            p.stopSleeping();
            Souls.handleIntent(p, perk);
            test.assertTrue(PlayerState.souls(p) == 75 && PlayerState.skill(p, "attack") == 2
                    && PlayerState.perk(p, "attack") == 0, "replay or wake charged a second time");
            test.assertTrue(Milestone.SKILL.done(p) && !Milestone.PERK.done(p),
                    "skill purchase marked the wrong guidance milestone");
            p.startSleeping(head);
            Souls.handleIntent(p, 0);
            Souls.handleIntent(p, perk);
            Souls.handleIntent(p, perk);
            Souls.handleIntent(p, Souls.encode(false, 0, 3));
            test.assertTrue(PlayerState.souls(p) == 15 && PlayerState.perk(p, "attack") == 1,
                    "perk or unaffordable skill charged incorrectly");
            test.assertTrue(Milestone.PERK.done(p), "specialty purchase did not complete guidance");
            p.kill();
            p.connection.handleClientCommand(new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
            p = p.connection.player;
            test.assertTrue(p.isAlive() && PlayerState.souls(p) == 0 && PlayerState.skill(p, "attack") == 2
                    && PlayerState.perk(p, "attack") == 1 && !Souls.choosing(p), "respawn rolled back purchased progress");
            test.assertTrue(Milestone.SKILL.done(p) && Milestone.PERK.done(p) && !Milestone.SOUL.done(p),
                    "respawn lost purchased guidance or fabricated a soul pickup");
            test.assertEntityNotPresent(Souls.ORB.get());
        } finally {
            leave(p);
        }
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void soulRaceAndRemainder(GameTestHelper test) {
        var first = join(test);
        var next = join(test);
        try {
            test.assertTrue(!Milestone.SOUL.done(first) && !Milestone.SOUL.done(next),
                    "fresh players already collected a soul");
            next.setPos(first.position().add(0.45, 0, 0));
            Vec3 at = first.position().add(0, 0.5, 0);
            SoulOrb.drop(test.getLevel(), at, 13);
            var orb = test.findOneEntity(Souls.ORB.get());
            orb.tick();
            orb.tick();
            test.assertTrue(orb.isRemoved() && PlayerState.souls(first) == 13 && PlayerState.souls(next) == 0,
                    "two nearby players shared or duplicated an ordinary pickup");
            test.assertTrue(Milestone.SOUL.done(first) && !Milestone.SOUL.done(next),
                    "soul pickup marked the wrong player's guidance");

            PlayerState.setSouls(first, Integer.MAX_VALUE - 3);
            SoulOrb.drop(test.getLevel(), at, 20);
            orb = test.findOneEntity(Souls.ORB.get());
            orb.tick();
            test.assertTrue(PlayerState.souls(first) == Integer.MAX_VALUE && value(orb) == 17,
                    "partial pickup overflowed or consumed the excess");
            var saved = orb.saveWithoutId(new CompoundTag());
            orb.discard();
            var restored = load(test, saved);
            restored.tick();
            orb.tick();
            test.assertTrue(restored.isRemoved() && PlayerState.souls(first) == Integer.MAX_VALUE
                    && PlayerState.souls(next) == 17, "full player blocked the remainder or stale orb paid twice");
            test.assertTrue(Milestone.SOUL.done(next), "remainder pickup did not complete second player's guidance");
        } finally {
            leave(next);
            leave(first);
        }
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void soulsAndMending(GameTestHelper test) {
        var p = join(test);
        try {
            var wings = new ItemStack(Items.ELYTRA);
            wings.enchant(p.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.MENDING), 1);
            wings.setDamageValue(40);
            p.setItemSlot(EquipmentSlot.CHEST, wings);
            var xp = new ExperienceOrb(test.getLevel(), p.getX(), p.getY(), p.getZ(), 5);
            test.getLevel().addFreshEntity(xp);
            SoulOrb.drop(test.getLevel(), xp.position(), 4);
            SoulOrb.drop(test.getLevel(), xp.position(), 16);
            var orb = test.findOneEntity(Souls.ORB.get());
            orb.tick();
            test.assertTrue(orb.isRemoved() && PlayerState.souls(p) == 20 && wings.getDamageValue() == 40
                    && xp.isAlive() && p.totalExperience == 0 && p.takeXpDelay == 0, "soul touched vanilla XP or mending");
            xp.playerTouch(p);
            test.assertTrue(xp.isRemoved() && wings.getDamageValue() == 30 && p.totalExperience == 0
                    && PlayerState.souls(p) == 20, "mending consumed souls or missed vanilla XP");
        } finally {
            leave(p);
        }
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void soulFarmDeaths(GameTestHelper test) {
        var world = test.getLevel();
        var pos = test.absolutePos(CENTER).getBottomCenter();
        long start = System.nanoTime();
        for (int i = 0; i < 128; ++i) {
            var cow = EntityType.COW.create(world);
            cow.setPos(pos);
            cow.setBaby(true);
            world.addFreshEntity(cow);
            var cause = cow.damageSources().fellOutOfWorld();
            var cancelled = new LivingDeathEvent(cow, cause);
            cancelled.setCanceled(true);
            Souls.onDeath(cancelled);
            if (i == 0) test.assertEntityNotPresent(Souls.ORB.get());
            cow.hurt(cause, 1000);
            cow.die(cause);
            cow.discard();
        }
        var orb = test.findOneEntity(Souls.ORB.get());
        test.assertTrue(value(orb) == 128, "cancelled, repeated or environmental death miscounted");
        LogUtils.getLogger().info("128 farm deaths -> one soul orb in {} ns", System.nanoTime() - start);
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void soulCrowdAfterLoad(GameTestHelper test) {
        var level = test.getLevel();
        // Isolate the idle crowd from players in neighbouring GameTests.
        Vec3 at = test.absolutePos(CENTER).getCenter().add(0, 16, 0);
        var bounds = AABB.ofSize(at, 3, 3, 3);
        var seed = new SoulOrb(Souls.ORB.get(), level);
        seed.setPos(at);
        var tag = seed.saveWithoutId(new CompoundTag());
        tag.remove("UUID");
        tag.putInt("Age", 100);
        int expected = 0;
        for (int i = 1; i <= 256; ++i) {
            tag.putInt("SoulValue", i);
            load(test, tag);
            expected += i;
        }
        var orbs = level.getEntitiesOfClass(SoulOrb.class, bounds);
        test.assertTrue(orbs.size() == 256, "incomplete reload fixture");
        long start = System.nanoTime();
        for (int tick = 0; tick < 16; ++tick) {
            for (var orb : orbs) if (orb.isAlive()) level.tickNonPassenger(orb);
        }
        long elapsed = System.nanoTime() - start;
        var remaining = level.getEntitiesOfClass(SoulOrb.class, bounds);
        test.assertTrue(remaining.size() == 1 && value(remaining.getFirst()) == expected, "crowd merge lost souls");
        LogUtils.getLogger().info("256 loaded soul orbs -> one over 16 entity ticks in {} ns", elapsed);
        SoulOrb.drop(level, at, Integer.MAX_VALUE);
        SoulOrb.drop(level, at, -1);
        remaining = level.getEntitiesOfClass(SoulOrb.class, bounds);
        for (int tick = 0; tick < 16; ++tick) {
            for (var orb : remaining) if (orb.isAlive()) level.tickNonPassenger(orb);
        }
        test.assertTrue(remaining.size() == 2 && remaining.stream().filter(SoulOrb::isAlive)
                .mapToLong(SoulOrbTests::value).sum() == (long) Integer.MAX_VALUE + expected,
                "oversized merge lost or wrapped souls");
        remaining.forEach(SoulOrb::discard);
        test.succeed();
    }
}
