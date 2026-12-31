package dev.theancientsouls.bosses;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.landmarks.Landmarks;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.souls.SoulOrb;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class GuardianRouteTests {
    @GameTest(template = "site", batch = "guardian_expiry")
    public static void expiredBeforeFirstTick(GameTestHelper test) {
        var world = test.getLevel();
        var home = test.absolutePos(new BlockPos(8, 4, 8));
        var area = new AABB(home).inflate(3);
        var original = EntityType.BLAZE.create(world);
        original.addTag(GuardianIdentity.MARK);
        original.setPos(home.above().getBottomCenter());
        GuardianCombat.bind(original, home);
        var snapshot = original.saveWithoutId(new CompoundTag());
        var expired = EntityType.BLAZE.create(world);
        expired.load(snapshot.copy());
        expired.getPersistentData().putLong(TheAncientSouls.MOD_ID + ":guardian_sample", world.getGameTime() - 1200);
        test.assertTrue(world.addFreshEntity(expired), "expired fixture missing");
        var roster = GuardianRoster.get(world);
        roster.remember(world, expired);
        var damage = world.damageSources().generic();
        test.assertTrue(!expired.hurt(damage, 1000) && expired.isRemoved() && !expired.isDeadOrDying()
                && !roster.occupied(world, home), "environment killed an expired encounter");
        test.assertTrue(world.getEntitiesOfClass(ItemEntity.class, area).isEmpty()
                && world.getEntitiesOfClass(SoulOrb.class, area).isEmpty(), "retreat generated rewards");

        var active = EntityType.BLAZE.create(world);
        active.load(snapshot);
        test.assertTrue(world.addFreshEntity(active) && active.hurt(damage, 1000), "active guardian immune");
        var trophies = world.getEntitiesOfClass(ItemEntity.class, area, e -> e.getItem().is(Bosses.EMBER.get()));
        var souls = world.getEntitiesOfClass(SoulOrb.class, area);
        test.assertTrue(trophies.size() == 1 && souls.size() == 1, "active death lost or duplicated rewards");
        active.discard();
        trophies.forEach(Entity::discard);
        souls.forEach(Entity::discard);
        test.succeed();
    }

    private record Site(ServerLevel level, String name, Block terrain, BlockPos shrine, BlockPos supply,
                        BlockPos vault, Item prize, EntityType<?> guardian) {
        void build(GameTestHelper test, BlockPos center) {
            for (var at : BlockPos.betweenClosed(center.offset(-7, -13, -7), center.offset(7, -1, 7)))
                level.setBlock(at, terrain.defaultBlockState(), Block.UPDATE_CLIENTS);
            var id = ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID, name + "_dungeon");
            var feature = level.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE).get(id);
            test.assertTrue(feature != null && feature.place(level, level.getChunkSource().getGenerator(),
                    level.random, center), "dungeon placement failed in " + name);
            test.assertTrue(Landmarks.challengeOrigin(level, shrine) != null
                    && Landmarks.challengeOrigin(level, supply) == null && Landmarks.challengeOrigin(level, vault) == null,
                    "incorrect shrine or side loot in " + name);
        }

        void clear(BlockPos center) {
            level.getEntitiesOfClass(Mob.class, new AABB(center).inflate(12), GuardianIdentity::isGuardian)
                    .forEach(Entity::discard);
            for (var at : BlockPos.betweenClosed(center.offset(-7, -13, -7), center.offset(7, 8, 7))) {
                if (level.isEmptyBlock(at)) continue;
                if (level.getBlockEntity(at) instanceof Container storage) storage.clearContent();
                level.setBlock(at, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_SUPPRESS_DROPS);
            }
        }

        void visit(GameTestHelper test, ServerPlayer player) {
            var pos = shrine.south().getBottomCenter();
            player.teleportTo(level, pos.x, pos.y, pos.z, 180, 0);
            test.assertTrue(player.serverLevel() == level, "blocked travel to " + name);
            var chest = (BarrelBlockEntity) level.getBlockEntity(vault);
            var supplyChest = (BarrelBlockEntity) level.getBlockEntity(supply);
            test.assertTrue(chest.countItem(prize) > 0 && supplyChest.countItem(Items.AMETHYST_SHARD) == 1,
                    "missing independent route or offering at " + name);
            for (int i = 0; i < supplyChest.getContainerSize(); ++i) {
                if (supplyChest.getItem(i).is(Items.AMETHYST_SHARD)) {
                    player.setItemInHand(InteractionHand.MAIN_HAND, supplyChest.removeItem(i, 1));
                    break;
                }
            }
            test.assertTrue(!GuardianRoster.get(level).occupied(level, shrine), "foreign or automatic encounter in " + name);
            player.setShiftKeyDown(true);
            var hit = new BlockHitResult(shrine.getCenter().add(0, .5, 0), Direction.UP, shrine, false);
            Bosses.summon(new PlayerInteractEvent.RightClickBlock(player, InteractionHand.MAIN_HAND, shrine, hit));
            var mobs = level.getEntitiesOfClass(Mob.class, new AABB(shrine).inflate(10), GuardianIdentity::isGuardian);
            test.assertTrue(player.getMainHandItem().isEmpty() && mobs.size() == 1 && mobs.getFirst().getType() == guardian,
                    "could not challenge " + name + " without a previous victory");
        }
    }

    // The Nether can already contain a natural foundry far below the fixture.
    // Respect its one-foundry-per-column guard and move all three pads together.
    private static ChunkPos freeColumn(ServerLevel nether, ChunkPos start) {
        for (int dx = 0; dx < 4; dx++) {
            var candidate = new ChunkPos(start.x + dx, start.z);
            var center = candidate.getMiddleBlockPosition(205);
            if (nether.getChunkAt(center).getBlockEntitiesPos().stream()
                    .noneMatch(pos -> Landmarks.challengeOrigin(nether, pos) != null)) return candidate;
        }
        throw new IllegalStateException("No free Nether column for guardian route near " + start);
    }

    @GameTest(template = "site", batch = "guardian_routes", timeoutTicks = 300)
    public static void endFirstWithoutTrophies(GameTestHelper test) {
        var world = test.getLevel();
        var server = world.getServer();
        var chunk = freeColumn(server.getLevel(Level.NETHER), new ChunkPos(test.absolutePos(new BlockPos(8, 0, 8))));
        // Matching coordinates in all dimensions exercise dimension-local roster ownership.
        // These are configured features on artificial terrain, not a rarity or biome survey.
        var o = chunk.getMiddleBlockPosition(205);
        var sites = List.of(
                new Site(server.getLevel(Level.END), "crystal_hollow", Blocks.END_STONE,
                        o.north(5), o.offset(-5, -5, -1), o.offset(5, -5, -5), Items.SHULKER_SHELL, EntityType.PHANTOM),
                new Site(server.getLevel(Level.NETHER), "ruined_foundry", Blocks.NETHERRACK,
                        o.offset(2, 0, -4), o.offset(4, 0, 5), o.offset(-5, -5, -5), Materials.EMBER_STEEL_INGOT.get(), EntityType.BLAZE),
                new Site(world, "snow_tomb", Blocks.STONE,
                        o.offset(0, -6, -5), o.offset(-5, -6, 1), o.offset(5, -6, 6), Materials.FROST_IRON_INGOT.get(), EntityType.STRAY));
        // GameTestServer runs hundreds of ticks during cold End/Nether generation. Load the
        // fixture terrain before starting the wait for the separate entity-section reads.
        // FULL visibility is enough for tracking the guardians; no ticking neighbours needed.
        for (var site : sites) {
            site.level.getChunkSource().addRegionTicket(TicketType.POST_TELEPORT, chunk, 0, -1);
            site.level.getChunkAt(o);
        }
        test.startSequence().thenWaitUntil(() -> {
            for (var site : sites)
                site.level.getChunkSource().addRegionTicket(TicketType.POST_TELEPORT, chunk, 0, -1);
            for (var site : sites) {
                test.assertTrue(site.level.areEntitiesLoaded(chunk.toLong()), "waiting for " + site.name
                        + " terrain=" + (site.level.getChunkSource().getChunkNow(chunk.x, chunk.z) != null));
            }
        }).thenExecute(() -> {
            for (var site : sites)
                for (var at : BlockPos.betweenClosed(o.offset(-7, -13, -7), o.offset(7, 8, 7)))
                    test.assertTrue(site.level.isEmptyBlock(at), "occupied fixture at " + site.name);
            var profile = new GameProfile(UUID.randomUUID(), "ShrineVisitor");
            var cookie = new CommonListenerCookie(profile, 0, ClientInformation.createDefault(), false, ConnectionType.NEOFORGE);
            var player = new ServerPlayer(server, world, profile, cookie.clientInformation());
            var connection = new Connection(PacketFlow.SERVERBOUND);
            var channel = new EmbeddedChannel(connection);
            NetworkRegistry.configureMockConnection(connection);
            server.getPlayerList().placeNewPlayer(connection, player, cookie);
            try {
                player.setGameMode(GameType.SURVIVAL);
                player.getInventory().clearContent();
                for (var site : sites) {
                    site.build(test, o);
                    site.visit(test, player);
                }
                for (var site : sites)
                    test.assertTrue(GuardianRoster.get(site.level).occupied(site.level, o),
                            "crossing dimensions released " + site.name);
                System.out.println("TAS_GUARDIAN_ROUTE order=end,nether,overworld independent=3 victories=0");
            } finally {
                player.disconnect();
                server.getPlayerList().remove(player);
                channel.finishAndReleaseAll();
                for (var site : sites) {
                    site.clear(o);
                    site.level.getChunkSource().removeRegionTicket(TicketType.POST_TELEPORT, chunk, 0, -1);
                }
            }
        }).thenSucceed();
    }
}
