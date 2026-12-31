package dev.theancientsouls.souls;

import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.core.PlayerState;
import io.netty.channel.embedded.EmbeddedChannel;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.EntityType;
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
public final class SoulFarmTests {
    private static final String BATCH = "soul_farm";
    private static final BlockPos CENTER = new BlockPos(2, 1, 2);

    private static ServerPlayer join(GameTestHelper test, Vec3 position) {
        var world = test.getLevel();
        var id = UUID.randomUUID();
        var profile = new GameProfile(id, "farm-" + id.toString().substring(0, 8));
        var cookie = new CommonListenerCookie(profile, 0, ClientInformation.createDefault(), false, ConnectionType.NEOFORGE);
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        var player = new ServerPlayer(world.getServer(), world, profile, cookie.clientInformation());
        world.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(position);
        return player;
    }

    private static void leave(ServerPlayer player) {
        player.disconnect();
        player.serverLevel().getServer().getPlayerList().remove(player);
    }

    private static int value(SoulOrb orb) {
        return orb.saveWithoutId(new CompoundTag()).getInt("SoulValue");
    }

    private static SoulOrb only(GameTestHelper test, Vec3 position) {
        var orbs = test.getLevel().getEntitiesOfClass(SoulOrb.class, AABB.ofSize(position, 2, 2, 2));
        test.assertTrue(orbs.size() == 1, "expected one farm orb, found " + orbs.size());
        return orbs.getFirst();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void interleavedFarmColumns(GameTestHelper test) {
        var world = test.getLevel();
        var center = test.absolutePos(CENTER);
        var origin = new Vec3((center.getX() & ~15) + .5, center.getY() + 48.5, (center.getZ() & ~15) + .5);
        var traps = new Vec3[64];
        var rules = Rules.server();
        int[] payouts = {rules.animalSouls(), rules.enemySouls(), rules.eliteSouls(), rules.bossSouls()};
        // All events run in the same server tick. Repeat the event for each source to exercise its death guard.
        for (int i = 0; i < traps.length; ++i) {
            traps[i] = origin.add(2 * (i % 8), 0, 2 * (i / 8));
            var mob = i % 4 == 0 ? EntityType.COW.create(world) : EntityType.ZOMBIE.create(world);
            mob.setPos(traps[i].add(0, -.4, 0));
            if (i % 4 >= 2) mob.getPersistentData().putBoolean(TheAncientSouls.MOD_ID + ":elite", true);
            if (i % 4 == 3) mob.getPersistentData().putBoolean(TheAncientSouls.MOD_ID + ":boss", true);
            var death = new LivingDeathEvent(mob, mob.damageSources().fall());
            Souls.onDeath(death);
            Souls.onDeath(death);
        }
        long start = System.nanoTime();
        for (int wave = 0; wave < 256; ++wave) {
            for (int i = 0; i < traps.length; ++i) {
                test.assertTrue(SoulOrb.mergeRecent(world, traps[i], payouts[i % 4]),
                        "alternating farm outlets required a section search");
            }
        }
        long elapsed = System.nanoTime() - start;
        long total = 0;
        for (int i = 0; i < traps.length; ++i) {
            var orb = only(test, traps[i]);
            test.assertTrue(value(orb) == 257 * payouts[i % 4], "wrong source or outlet " + i);
            total += value(orb);
            orb.discard();
        }
        LogUtils.getLogger().info("Soul farm: 64 same-chunk outlets, 16384 direct deposits in {} ns, total {}",
                elapsed, total);
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void sustainedFarmAndCollidingSites(GameTestHelper test) {
        var world = test.getLevel();
        var a = test.absolutePos(CENTER).getCenter().add(0, 32, 0);
        // These positions alias the same hint slot. A collision cannot change the merge box.
        var b = a.add(0, 16, 1);
        SoulOrb.drop(world, a, 1);
        SoulOrb.drop(world, b, 2);
        var lower = only(test, a);
        var upper = only(test, b);
        for (int tick = 1; tick <= 6400; ++tick) {
            if (tick % 20 == 0) {
                test.assertTrue(SoulOrb.mergeRecent(world, a, 3) && SoulOrb.mergeRecent(world, b, 7),
                        "colliding outlets forced section scans");
            }
            world.tickNonPassenger(lower);
            world.tickNonPassenger(upper);
        }
        test.assertTrue(only(test, a) == lower && only(test, b) == upper
                && value(lower) == 961 && value(upper) == 2242, "long farm cross-fed, expired or fragmented");
        lower.discard();
        upper.discard();
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void reloadedExpiryAndExactLimit(GameTestHelper test) {
        var world = test.getLevel();
        var at = test.absolutePos(CENTER).getCenter().add(0, 32, 0);
        var box = AABB.ofSize(at, 2, 2, 2);
        SoulOrb.drop(world, at, Integer.MAX_VALUE - 1);
        var first = only(test, at);
        var saved = first.saveWithoutId(new CompoundTag());
        first.discard();
        saved.putInt("Age", 5999);
        var expiring = new SoulOrb(Souls.ORB.get(), world);
        expiring.load(saved);
        test.assertTrue(world.addFreshEntity(expiring), "expiry fixture missing");
        world.tickNonPassenger(expiring);
        test.assertTrue(expiring.isRemoved(), "reload extended an unrefreshed stack beyond 6000 ticks");
        var refreshed = new SoulOrb(Souls.ORB.get(), world);
        refreshed.load(saved);
        test.assertTrue(world.addFreshEntity(refreshed), "refresh fixture missing");
        SoulOrb.drop(world, at, 1);
        world.tickNonPassenger(refreshed);
        test.assertTrue(refreshed.isAlive() && value(refreshed) == Integer.MAX_VALUE
                && refreshed.saveWithoutId(new CompoundTag()).getInt("Age") == 1, "exact-fit deposit failed to renew");
        SoulOrb.drop(world, at, 1);
        SoulOrb.drop(world, at, Integer.MAX_VALUE);
        test.assertTrue(SoulOrb.mergeRecent(world, at, 2), "full drop displaced partial stack");
        var orbs = world.getEntitiesOfClass(SoulOrb.class, box);
        test.assertTrue(orbs.size() == 3 && orbs.stream().mapToLong(SoulFarmTests::value).sum() == 2L * Integer.MAX_VALUE + 3,
                "full stacks swallowed or duplicated a deposit");
        orbs.forEach(SoulOrb::discard);
        test.succeed();
    }

    private static List<SoulOrb> reload(GameTestHelper test, List<SoulOrb> orbs) {
        var encoded = new ListTag();
        for (var orb : orbs) {
            var tag = new CompoundTag();
            test.assertTrue(orb.save(tag), "failed to serialize farm orb");
            encoded.add(tag);
            orb.discard();
        }
        var root = new CompoundTag();
        root.put("Entities", encoded);
        var bytes = new ByteArrayOutputStream();
        try {
            NbtIo.writeCompressed(root, bytes);
            root = NbtIo.readCompressed(new ByteArrayInputStream(bytes.toByteArray()), NbtAccounter.create(4 << 20));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        var saved = root.getList("Entities", Tag.TAG_COMPOUND);
        test.assertTrue(saved.size() == orbs.size(), "compressed orb list truncated");
        var restored = new ArrayList<SoulOrb>();
        for (int i = 0; i < saved.size(); ++i) {
            var tag = saved.getCompound(i);
            var orb = (SoulOrb) EntityType.create(tag, test.getLevel()).orElseThrow();
            test.assertTrue(test.getLevel().addFreshEntity(orb) && orb.getUUID().equals(orbs.get(i).getUUID())
                    && value(orb) == tag.getInt("SoulValue")
                    && orb.saveWithoutId(new CompoundTag()).getInt("Age") == tag.getInt("Age"), "orb reload drift");
            restored.add(orb);
        }
        return restored;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void crowdedReloadAndCollectorRelay(GameTestHelper test) {
        var world = test.getLevel();
        var at = test.absolutePos(CENTER).getCenter().add(0, 32, 0);
        var box = AABB.ofSize(at, 2, 2, 2);
        var players = new ArrayList<ServerPlayer>();
        var seed = new SoulOrb(Souls.ORB.get(), world);
        seed.setPos(at);
        var tag = seed.saveWithoutId(new CompoundTag());
        tag.remove("UUID");
        long expected = 0;
        for (int i = 0; i <= 512; ++i) {
            int amount = i == 0 ? Integer.MAX_VALUE - 13 : i;
            tag.putInt("SoulValue", amount);
            tag.putInt("Age", 5000 + i);
            var orb = new SoulOrb(Souls.ORB.get(), world);
            orb.load(tag);
            test.assertTrue(world.addFreshEntity(orb), "missing farm shard");
            expected += amount;
        }
        try {
            var original = world.getEntitiesOfClass(SoulOrb.class, box);
            test.assertTrue(original.size() == 513, "wrong crowd size");
            var loaded = reload(test, original);
            for (int tick = 0; tick < 32; ++tick)
                for (var orb : loaded) if (orb.isAlive()) world.tickNonPassenger(orb);
            var packed = world.getEntitiesOfClass(SoulOrb.class, box);
            test.assertTrue(packed.size() == 2 && packed.stream().mapToLong(SoulFarmTests::value).sum() == expected,
                    "reloaded crowd did not pack without loss");
            players.add(join(test, at));
            players.add(join(test, at.add(.1, 0, 0)));
            PlayerState.setSouls(players.get(0), Integer.MAX_VALUE - 3);
            PlayerState.setSouls(players.get(1), Integer.MAX_VALUE - 5);
            for (int tick = 0; tick < 12; ++tick)
                for (var orb : packed) if (orb.isAlive()) world.tickNonPassenger(orb);
            var remainder = world.getEntitiesOfClass(SoulOrb.class, box);
            test.assertTrue(players.stream().allMatch(p -> PlayerState.souls(p) == Integer.MAX_VALUE)
                    && remainder.stream().mapToLong(SoulFarmTests::value).sum() == expected - 8,
                    "two near-full balances lost the remainder");
            var reopened = reload(test, remainder);
            players.add(join(test, at.add(.2, 0, 0)));
            players.add(join(test, at.add(.3, 0, 0)));
            original.forEach(SoulOrb::tick);
            remainder.forEach(SoulOrb::tick);
            for (int tick = 0; tick < 12; ++tick)
                for (var orb : reopened) if (orb.isAlive()) world.tickNonPassenger(orb);
            long paid = 8L + PlayerState.souls(players.get(2)) + PlayerState.souls(players.get(3));
            test.assertTrue(paid == expected && PlayerState.souls(players.get(2)) == Integer.MAX_VALUE
                    && world.getEntitiesOfClass(SoulOrb.class, box).isEmpty(), "second reload replayed or lost payout");
            LogUtils.getLogger().info("Soul farm: 513 shards -> 2 orbs, 2 compressed NBT reloads, 4 collectors, {} paid", paid);
        } finally {
            players.forEach(SoulFarmTests::leave);
            world.getEntitiesOfClass(SoulOrb.class, box).forEach(SoulOrb::discard);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void farmBurstIdleAndMovingStack(GameTestHelper test) {
        var world = test.getLevel();
        var trap = test.absolutePos(CENTER).getCenter().add(0, 16, 0);
        long start = System.nanoTime();
        for (int i = 0; i < 4096; ++i) SoulOrb.drop(world, trap, 4);
        long drops = System.nanoTime() - start;
        var first = only(test, trap);
        test.assertTrue(value(first) == 16384, "continuous farm drops lost value");
        start = System.nanoTime();
        for (int i = 0; i < 1024; ++i) world.tickNonPassenger(first);
        LogUtils.getLogger().info("Soul farm: 4096 drops {} ns, 1024 idle ticks {} ns", drops, System.nanoTime() - start);
        test.assertTrue(first.saveWithoutId(new CompoundTag()).getInt("Age") == 1024, "idle lifetime changed");
        SoulOrb.drop(world, trap, 1);
        test.assertTrue(first.saveWithoutId(new CompoundTag()).getInt("Age") == 0, "fresh drop did not renew lifetime");
        first.setPos(trap.add(0, 4, 0));
        SoulOrb.drop(world, trap, 2);
        var second = only(test, trap);
        test.assertTrue(value(first) == 16385 && value(second) == 2, "a drop followed a moving stack");
        second.discard();
        SoulOrb.drop(world, trap, 3);
        var third = only(test, trap);
        test.assertTrue(third != second && value(third) == 3, "discarded stack consumed a fresh drop");
        for (int i = 0; i < 16; ++i) world.tickNonPassenger(third);
        first.setPos(trap.add(0.25, 0, 0));
        for (int i = 0; i < 16; ++i) world.tickNonPassenger(first);
        test.assertTrue(only(test, trap) == first && value(first) == 16388 && third.isRemoved(),
                "moving stack failed to merge into the idle crowd");
        first.discard();
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void oversizedStacksPackWithoutOverflow(GameTestHelper test) {
        var world = test.getLevel();
        var trap = test.absolutePos(CENTER).getCenter().add(0, 16, 0);
        var box = AABB.ofSize(trap, 2, 2, 2);
        for (int i = 0; i < 4; ++i) SoulOrb.drop(world, trap, 1_200_000_000);
        var original = world.getEntitiesOfClass(SoulOrb.class, box);
        for (int tick = 0; tick < 48; ++tick) {
            for (var orb : original) if (orb.isAlive()) world.tickNonPassenger(orb);
        }
        var packed = world.getEntitiesOfClass(SoulOrb.class, box);
        test.assertTrue(packed.size() == 3 && packed.stream().filter(o -> value(o) == Integer.MAX_VALUE).count() == 2,
                "large farm stacks fragmented");
        for (var orb : packed) {
            var tag = orb.saveWithoutId(new CompoundTag());
            orb.discard();
            var restored = new SoulOrb(Souls.ORB.get(), world);
            restored.load(tag);
            test.assertTrue(world.addFreshEntity(restored), "farm reload failed");
        }
        SoulOrb.drop(world, trap, 7);
        var restored = world.getEntitiesOfClass(SoulOrb.class, box);
        test.assertTrue(restored.size() == 3 && restored.stream().mapToLong(SoulFarmTests::value).sum() == 4_800_000_007L,
                "full stack or stale reference swallowed a drop across reload");
        restored.forEach(SoulOrb::discard);
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void disconnectedCollectorAndCrowdedLevel(GameTestHelper test) {
        var players = new ArrayList<ServerPlayer>();
        var at = test.absolutePos(CENTER).getCenter().add(0, 16, 0);
        try {
            var first = join(test, at);
            players.add(first);
            var next = join(test, at.add(0.4, 0, 0));
            players.add(next);
            first.disconnect();
            SoulOrb.drop(test.getLevel(), at, 7);
            var orb = only(test, at);
            orb.tick();
            test.assertTrue(orb.isRemoved() && PlayerState.souls(first) == 0 && PlayerState.souls(next) == 7,
                    "disconnected player captured a pickup before removal");
            // Exercise the section query as well as exact distance and balance checks.
            while (players.size() < 17) players.add(join(test, at.add(0, 9, 0)));
            var full = players.get(2);
            full.setPos(at);
            PlayerState.setSouls(full, Integer.MAX_VALUE);
            var corner = players.get(3);
            corner.setPos(at.add(5, 0, 5));
            next.setPos(at.add(0, 7, 0));
            SoulOrb.drop(test.getLevel(), at, 11);
            orb = only(test, at);
            orb.tick();
            test.assertTrue(orb.position().equals(at) && value(orb) == 11, "out-of-range or full collector attracted souls");
            next.setPos(at.add(0.2, 0, 0));
            for (int i = 0; i < 12; ++i) orb.tick();
            test.assertTrue(orb.isRemoved() && PlayerState.souls(next) == 18 && PlayerState.souls(first) == 0
                    && PlayerState.souls(corner) == 0 && PlayerState.souls(full) == Integer.MAX_VALUE,
                    "crowded collector search missed, duplicated or misdirected the payout");
        } finally {
            players.forEach(SoulFarmTests::leave);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void delayedUpgradeAfterPickupAndListenerChange(GameTestHelper test) {
        var world = test.getLevel();
        var foot = test.absolutePos(CENTER);
        var bed = Blocks.RED_BED.defaultBlockState();
        var head = foot.relative(bed.getValue(BedBlock.FACING));
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        world.setBlockAndUpdate(foot.below(), Blocks.STONE.defaultBlockState());
        world.setBlockAndUpdate(head.below(), Blocks.STONE.defaultBlockState());
        world.setBlock(foot, bed.setValue(BedBlock.PART, BedPart.FOOT), flags);
        world.setBlock(head, bed.setValue(BedBlock.PART, BedPart.HEAD), flags);
        var buyer = join(test, foot.getBottomCenter());
        var replacement = join(test, foot.getCenter().add(0, 12, 0));
        try {
            int code = Souls.encode(false, 0, 2);
            int fee = Souls.price(false, 2);
            buyer.startSleeping(head);
            Souls.handleIntent(buyer, 0, 0);
            SoulOrb.drop(world, buyer.position(), fee * 2);
            var orb = only(test, buyer.position());
            orb.tick();
            test.assertTrue(orb.isRemoved() && PlayerState.souls(buyer) == fee * 2, "sleeping player missed pickup");
            // A queued request on the old player must not use a listener now bound to its replacement.
            buyer.connection.player = replacement;
            try {
                Souls.handleIntent(buyer, code, fee);
                test.assertTrue(PlayerState.souls(buyer) == fee * 2 && PlayerState.skill(buyer, "attack") == 1,
                        "stale player accepted a delayed upgrade");
            } finally {
                buyer.connection.player = buyer;
            }
            Souls.handleIntent(buyer, code, fee);
            orb.tick();
            Souls.handleIntent(buyer, code, fee);
            test.assertTrue(PlayerState.souls(buyer) == fee && PlayerState.skill(buyer, "attack") == 2
                    && PlayerState.souls(replacement) == 0, "replayed pickup or upgrade altered the balance");
        } finally {
            leave(replacement);
            leave(buyer);
        }
        test.succeed();
    }
}
