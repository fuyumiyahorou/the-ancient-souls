package dev.theancientsouls.bosses;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class GuardianTrackingTests {
    @GameTest(template = "site", batch = "guardian_tracking")
    public static void hiddenSectionKeepsChallenge(GameTestHelper test) {
        var world = test.getLevel();
        var home = test.absolutePos(new BlockPos(8, 3, 8));
        var barrel = home.north(2);
        world.setBlock(home, Blocks.STONE.defaultBlockState(), 2);
        world.setBlock(barrel, Blocks.BARREL.defaultBlockState(), 2);
        world.getBlockEntity(barrel).getPersistentData().putString(TheAncientSouls.MOD_ID + ":shrine", "snow_tomb");
        var player = new FakePlayer(world, new GameProfile(UUID.randomUUID(), "WatchTest"));
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(barrel.east().getBottomCenter());
        player.setShiftKeyDown(true);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.AMETHYST_SHARD, 2));
        var hit = new BlockHitResult(barrel.getCenter(), Direction.UP, barrel, false);
        Runnable offer = () -> Bosses.summon(new PlayerInteractEvent.RightClickBlock(player,
                InteractionHand.MAIN_HAND, barrel, hit));

        // Simulate the tracking-end callback before the hidden section is written to disk.
        // Unlike setRemoved(UNLOADED_TO_CHUNK), this callback has no removal reason.
        var hidden = EntityType.STRAY.create(world);
        hidden.setPos(home.east(20).above().getBottomCenter());
        hidden.addTag(GuardianIdentity.MARK);
        GuardianCombat.bind(hidden, home);
        var roster = GuardianRoster.get(world);
        roster.remember(world, hidden);
        Bosses.leave(new EntityLeaveLevelEvent(hidden, world));
        var data = roster.save(new CompoundTag(), world.registryAccess());
        test.assertTrue(GuardianRoster.load(data, world.registryAccess()).occupied(world, home),
                "hidden section lost its challenge before entity unload");
        offer.run();
        test.assertTrue(player.getMainHandItem().getCount() == 2, "charged twice while guardian was hidden");
        var restored = EntityType.STRAY.create(world);
        restored.load(hidden.saveWithoutId(new CompoundTag()));
        restored.setPos(home.above().getBottomCenter());
        test.assertTrue(world.addFreshEntity(restored), "could not restore original guardian");
        restored.discard();
        offer.run();
        var rematch = test.findOneEntity(EntityType.STRAY);
        test.assertTrue(player.getMainHandItem().getCount() == 1 && !rematch.getUUID().equals(hidden.getUUID()),
                "valid rematch blocked after the guardian left");
        rematch.discard();
        test.succeed();
    }

    @GameTest(template = "empty", batch = "guardian_tracking")
    public static void portalAndTrackingBoundaries(GameTestHelper test) {
        var world = test.getLevel();
        var guardian = EntityType.STRAY.create(world);
        var travel = new EntityTravelToDimensionEvent(guardian, Level.NETHER);
        test.assertTrue(!NeoForge.EVENT_BUS.post(travel).isCanceled(), "ordinary stray cannot travel");
        guardian.addTag(GuardianIdentity.MARK);
        GuardianCombat.bind(guardian, test.absolutePos(BlockPos.ZERO));
        test.assertTrue(NeoForge.EVENT_BUS.post(new EntityTravelToDimensionEvent(guardian, Level.NETHER)).isCanceled(),
                "portal could separate guardian from its roster");
        var profile = new GameProfile(UUID.randomUUID(), "WatchGuest");
        var info = ClientInformation.createDefault();
        var guest = new ServerPlayer(world.getServer(), world, profile, info);
        var connection = new Connection(PacketFlow.SERVERBOUND);
        var channel = new EmbeddedChannel(connection);
        try {
            // No guardian channel was negotiated. A display packet must not abort entity tracking.
            new ServerGamePacketListenerImpl(world.getServer(), connection, guest,
                    new CommonListenerCookie(profile, 0, info, false, ConnectionType.OTHER));
            GuardianIdentity.pair(new PlayerEvent.StartTracking(guest, guardian));
            test.assertTrue(channel.outboundMessages().isEmpty(), "sent an unnegotiated guardian payload");
        } finally {
            channel.finishAndReleaseAll();
        }
        test.succeed();
    }
}
