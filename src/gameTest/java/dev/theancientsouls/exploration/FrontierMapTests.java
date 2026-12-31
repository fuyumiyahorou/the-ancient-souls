package dev.theancientsouls.exploration;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.core.PlayerState;
import io.netty.channel.embedded.EmbeddedChannel;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.landmarks.FrontierRuin.*;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public class FrontierMapTests {
    @GameTest(template = "site", batch = "frontier_maps")
    public static void frontierCharts(GameTestHelper test) {
        verify(test, test.getLevel(), test.absolutePos(new BlockPos(3, 2, 3)), CITY);
        verify(test, test.getLevel().getServer().getLevel(Level.END), new BlockPos(8, 185, 8), CROSSING);
        test.succeed();
    }

    private static void verify(GameTestHelper test, ServerLevel level, BlockPos pos, String kind) {
        var origin = pos.west(48);
        var index = SiteDirectory.get(level);
        var before = level.getBlockState(pos);
        test.assertTrue(before.isAir(), "test cache in occupied space");
        var registry = level.registryAccess();
        // NeoForge FakePlayer deliberately discards every advancement criterion.
        var profile = new GameProfile(UUID.randomUUID(), "RuinTester");
        var info = ClientInformation.createDefault();
        var player = new ServerPlayer(level.getServer(), level, profile, info);
        var connection = new Connection(PacketFlow.SERVERBOUND);
        var channel = new EmbeddedChannel(connection);
        try {
            new ServerGamePacketListenerImpl(level.getServer(), connection, player,
                    new CommonListenerCookie(profile, 0, info, false, ConnectionType.OTHER));
            level.setBlock(pos, Blocks.BARREL.defaultBlockState(), 2);
            var barrel = (BarrelBlockEntity)level.getBlockEntity(pos);
            var data = barrel.getPersistentData();
            data.putString(MARK, kind);
            data.putLong(ANCHOR, pos.east().asLong());
            test.assertTrue(chart(level, origin).isEmpty(), "copied barrel acquired a chart");
            data.putLong(ANCHOR, pos.asLong());
            player.setPos(origin.getCenter());
            var state = PlayerState.permanent(player).copy();
            var discovery = level.getServer().getAdvancements().get(ResourceLocation.fromNamespaceAndPath(MOD_ID, "exploration/" + kind));
            var opening = new PlayerContainerEvent.Open(player, ChestMenu.threeRows(1, player.getInventory(), barrel));
            Discoveries.onOpen(opening);
            var map = chart(level, origin);
            test.assertTrue(pos.equals(SiteMaps.target(map)) && !player.getAdvancements().getOrStartProgress(discovery).isDone()
                    && state.equals(PlayerState.permanent(player)), "missing chart, remote discovery or waystone activation");
            var copy = ItemStack.parse(registry, map.save(registry)).orElseThrow();
            var saved = index.save(new CompoundTag(), registry);
            var loaded = SiteDirectory.load(saved, registry);
            test.assertTrue(loaded.save(new CompoundTag(), registry).getLongArray(kind).length > 0
                    && pos.equals(SiteMaps.target(copy)) && !SiteMaps.obsolete(level, copy), "chart failed reload");
            player.setPos(pos.south().getCenter());
            Discoveries.onOpen(opening);
            test.assertTrue(player.getAdvancements().getOrStartProgress(discovery).isDone(), "local discovery missed");
            level.removeBlock(pos, false);
            test.assertTrue(SiteMaps.obsolete(level, copy) && chart(level, origin).isEmpty(), "destroyed cache still listed");
        } finally {
            channel.finishAndReleaseAll();
            level.setBlock(pos, before, 2);
            index.refresh(level.getChunkAt(pos));
        }
    }

    private static ItemStack chart(ServerLevel level, BlockPos origin) {
        var source = level.dimension() == Level.END ? BuiltInLootTables.END_CITY_TREASURE : BuiltInLootTables.SHIPWRECK_MAP;
        var params = new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, origin.getCenter())
                .create(LootContextParamSets.CHEST);
        var loot = ObjectArrayList.of(Items.PAPER.getDefaultInstance());
        var context = new LootContext.Builder(params).withQueriedLootTableId(source.location()).create(Optional.empty());
        return CommonHooks.modifyLoot(source.location(), loot, context).stream()
                .filter(stack -> SiteMaps.target(stack) != null).findFirst().orElse(ItemStack.EMPTY);
    }
}
