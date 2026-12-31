package dev.theancientsouls;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.guide.Milestone;
import dev.theancientsouls.travel.Travel;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class TravelTests {
    private static ServerPlayer join(GameTestHelper test) {
        var server = test.getLevel().getServer();
        var id = UUID.randomUUID();
        var profile = new GameProfile(id, "tas-" + id.toString().substring(0, 8));
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(server, test.getLevel(), profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        player.getInventory().clearContent();
        player.giveExperienceLevels(3);
        PlayerState.setSouls(player, 40);
        PlayerState.setSkill(player, "attack", 6);
        return player;
    }

    private static void leave(ServerPlayer player) {
        player.disconnect();
        player.serverLevel().getServer().getPlayerList().remove(player);
    }

    private static AbstractContainerMenu open(ServerPlayer player, BlockPos pos) {
        // Aim at a real side face. The top of the destination is sealed, so aiming at
        // its center from one block away intersects the block above it first.
        var center = pos.getCenter();
        var side = Direction.getNearest(player.getX()-center.x, 0, player.getZ()-center.z);
        Travel.interact(new PlayerInteractEvent.RightClickBlock(player, InteractionHand.MAIN_HAND, pos,
                new BlockHitResult(center.relative(side,0.5), side, pos, false)));
        return player.containerMenu;
    }

    private static void click(ServerPlayer player, AbstractContainerMenu menu, int slot) {
        menu.clicked(slot, 0, ClickType.PICKUP, player);
    }

    // EmbeddedChannel has no client handshake. Run just the travel handler on each
    // real server tick, without invoking unrelated network synchronization handlers.
    private static void progress(ServerPlayer player) {
        Travel.resumeTrip(new PlayerTickEvent.Post(player));
    }

    private static AbstractContainerMenu depart(ServerPlayer player, BlockPos from, int index) {
        var menu = open(player, from);
        click(player, menu, index);
        click(player, menu, 22);
        click(player, menu, 22); // Duplicate submit from the same menu.
        return menu;
    }

    private static void activate(GameTestHelper test, ServerPlayer player, BlockPos site) {
        var menu = open(player,site);
        var sites = PlayerState.permanent(player).getCompound("waystones").getCompound("minecraft:overworld");
        test.assertTrue(menu!=player.inventoryMenu && sites.contains(Long.toString(site.asLong())),
                "fixture could not activate "+site+" from "+player.position()+" record "+sites);
        test.assertTrue(Milestone.WAYSTONE.done(player), "touching a valid waystone did not mark discovery");
        player.closeContainer();
    }

    private static void assertPending(GameTestHelper test, ServerPlayer player, AbstractContainerMenu menu) {
        test.assertTrue(menu!=player.inventoryMenu && menu==player.containerMenu && menu.getSlot(22).getItem().is(Items.CLOCK),
                "expected pending trip for "+player.getScoreboardName()+" at "+player.position()+" level "+player.experienceLevel
                        +", menu "+menu.getClass().getSimpleName()+" open "+(menu==player.containerMenu)
                        +", destination "+menu.getSlot(0).getItem()+", status "+menu.getSlot(22).getItem());
    }

    @GameTest(template = "empty", batch = "site_names")
    public static void waystoneNamesAndLegacyRecords(GameTestHelper test) {
        var level = test.getLevel();
        var base = test.absolutePos(BlockPos.ZERO);
        var from = new BlockPos((base.getX() & ~15)+4,217,(base.getZ() & ~15)+7);
        var to = from.east(16);
        var cache = to.east(6);
        var p = join(test);
        try {
            test.assertTrue(!Milestone.WAYSTONE.done(p), "new traveler already discovered a waystone");
            level.setBlockAndUpdate(from,Travel.WAYSTONE.get().defaultBlockState());
            level.setBlockAndUpdate(to,Travel.WAYSTONE.get().defaultBlockState());
            level.setBlockAndUpdate(cache,Blocks.BARREL.defaultBlockState());
            var barrel = (net.minecraft.world.level.block.entity.BarrelBlockEntity)level.getBlockEntity(cache);
            var table = net.minecraft.world.level.storage.loot.BuiltInLootTables.IGLOO_CHEST;
            barrel.setLootTable(table,55L);
            barrel.getPersistentData().putBoolean("the_ancient_souls:wayfarer_cache",true);
            p.setPos(to.south().getBottomCenter());
            activate(test,p,to);
            test.assertTrue(table.equals(barrel.getLootTable()),"activation opened the loot barrel");
            var owner = PlayerState.permanent(p);
            String key = Long.toString(to.asLong());
            var places = owner.getCompound("waystone_places").getCompound("minecraft:overworld");
            test.assertTrue("wayfarer_ruin".equals(places.getString(key)), "ruin label was not discovered");
            places.remove(key); // Old saves recorded the exact position and biome only.
            p.setPos(from.south().getBottomCenter());
            var old = open(p,from).getSlot(0).getItem().get(DataComponents.ITEM_NAME);
            test.assertTrue(old!=null && !old.getString().contains("waystone."),"old biome label missing");
            p.closeContainer();
            p.setPos(to.south().getBottomCenter());
            activate(test,p,to);
            barrel.setLootTable(null,0);
            level.removeBlock(cache,false);
            activate(test,p,to);
            p.setPos(from.south().getBottomCenter());
            var updated = open(p,from).getSlot(0).getItem().get(DataComponents.ITEM_NAME);
            test.assertTrue(updated!=null && updated.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t
                && t.getKey().equals("waystone.the_ancient_souls.named")
                && "wayfarer_ruin".equals(places.getString(key)), "lost site after the cache was mined");
            test.assertTrue(p.experienceLevel==3 && PlayerState.souls(p)==40,"naming charged a fare");
        } finally {
            leave(p);
            for(var pos : List.of(cache,from,to)) level.removeBlock(pos,false);
        }
        test.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 500)
    public static void unloadedWaystoneReturn(GameTestHelper test) {
        var world = test.getLevel();
        var cache = world.getChunkSource();
        var base = test.absolutePos(BlockPos.ZERO);
        var source = new BlockPos((base.getX() & ~15) + 8, 230, (base.getZ() & ~15) + 8);
        // The only safe destination is in the chunk east of the stone. Both will unload.
        var target = source.east(1495);
        var broken = target.north(3);
        var destination = new ChunkPos(target);
        var adjacent = new ChunkPos(target.east());
        var first = join(test);
        var second = join(test);
        var start = source.south().getBottomCenter();
        var guestStart = source.east().getBottomCenter();
        // Only fixture creation touches the remote terrain synchronously.
        for (var site : List.of(source, target, broken)) world.setBlockAndUpdate(site, Travel.WAYSTONE.get().defaultBlockState());
        for (var stone : List.of(source.south().below(), source.north().below(), source.east().below(),
                target.east().below(), target.above()))
            world.setBlockAndUpdate(stone, Blocks.STONE.defaultBlockState());
        first.setPos(broken.west().getBottomCenter());
        activate(test,first,broken);
        world.removeBlock(broken, false);
        for (var player : List.of(first, second)) {
            player.setNoGravity(true);
            player.setPos(target.east().getBottomCenter());
            activate(test,player,target);
            player.setPos(player==first ? start : guestStart);
            activate(test,player,source);
        }
        second.giveExperienceLevels(3);
        test.startSequence().thenWaitUntil(() -> {
            for (var chunk : List.of(destination, adjacent))
                test.assertTrue(!cache.hasChunk(chunk.x,chunk.z) && cache.getChunkNow(chunk.x,chunk.z)==null
                        && !world.areEntitiesLoaded(chunk.toLong()), "fixture did not unload " + chunk);
        }).thenExecute(() -> {
            var cancel = depart(first, source, 0);
            assertPending(test, first, cancel);
            test.assertTrue(cache.getChunkNow(destination.x,destination.z)==null, "first submit loaded target synchronously");
            var insufficient = depart(second, source, 0);
            assertPending(test, second, insufficient);
            test.assertTrue(cache.getChunkNow(destination.x,destination.z)==null, "second submit loaded target synchronously");
            click(first, cancel, 24);
            click(first, cancel, 22);
            test.assertTrue(first.containerMenu==first.inventoryMenu && first.experienceLevel==3,
                    "pending cancel moved or charged");
            test.assertTrue(!Milestone.TRAVEL.done(first) && !Milestone.TRAVEL.done(second),
                    "pending or canceled travel completed arrival guidance");
            // A balance change during the load expires the request without reserving XP.
            second.giveExperienceLevels(-6);
            progress(second);
            test.assertTrue(second.containerMenu==second.inventoryMenu && second.position().equals(guestStart)
                    && second.experienceLevel==0, "stale balance allowed a trip");
            second.giveExperienceLevels(6);
            depart(first, source, 1); // Activated earlier, then destroyed before chunk unload.
            depart(second, source, 0);
        }).thenWaitUntil(() -> {
            progress(first);
            progress(second);
            test.assertTrue(first.containerMenu==first.inventoryMenu && second.containerMenu==second.inventoryMenu,
                    "remote stone did not settle");
        }).thenExecute(() -> {
            test.assertTrue(first.position().equals(start) && first.experienceLevel==3,
                    "destroyed remote stone moved or charged");
            test.assertTrue(second.blockPosition().equals(target.east()) && second.experienceLevel==4,
                    "remote arrival or single charge failed");
            test.assertTrue(Milestone.TRAVEL.done(second) && !Milestone.TRAVEL.done(first),
                    "only the paid arrival should complete travel guidance");
            var list = open(first, source);
            test.assertTrue(list.getSlot(1).getItem().is(Items.BARRIER), "lost destroyed stone history");
            first.closeContainer();
            depart(second, target, 0);
        }).thenWaitUntil(() -> {
            progress(second);
            test.assertTrue(second.containerMenu==second.inventoryMenu, "return trip did not settle");
        }).thenExecute(() -> {
            try {
                test.assertTrue(second.blockPosition().equals(source.north()) && second.experienceLevel==2
                        && PlayerState.souls(second)==40 && PlayerState.skill(second,"attack")==6,
                        "wrong return landing, charge or player state");
                test.assertTrue(!world.getForcedChunks().contains(destination.toLong())
                        && !world.getForcedChunks().contains(adjacent.toLong()),"permanent forced chunk");
            } finally {
                leave(first);
                leave(second);
                for (var block : List.of(source,source.south().below(),source.north().below(),source.east().below(),
                        target,target.east().below(),target.above()))
                    world.removeBlock(block,false);
            }
        }).thenWaitUntil(() -> {
            for (var chunk : List.of(destination, adjacent))
                test.assertTrue(!cache.hasChunk(chunk.x,chunk.z) && cache.getChunkNow(chunk.x,chunk.z)==null
                        && !world.areEntitiesLoaded(chunk.toLong()), "arrival ticket retained " + chunk);
        }).thenSucceed();
    }

    @GameTest(template = "empty")
    public static void waystoneObstructions(GameTestHelper test) {
        var p = join(test);
        var level = test.getLevel();
        var site = test.absolutePos(new BlockPos(2, 1, 2));
        var source = site.south(2);
        var start = source.east().getBottomCenter();
        try {
            level.setBlockAndUpdate(site, Travel.WAYSTONE.get().defaultBlockState());
            level.setBlockAndUpdate(source, Travel.WAYSTONE.get().defaultBlockState());
            p.setPos(site.east(2).getBottomCenter());
            level.setBlockAndUpdate(site.east(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(site.east().above(), Blocks.STONE.defaultBlockState());
            test.assertTrue(open(p, site) == p.inventoryMenu, "activated through a wall");
            level.removeBlock(site.east(), false);
            level.removeBlock(site.east().above(), false);
            p.setPos(start);
            open(p, site);
            p.closeContainer();
            var menu = open(p, source);
            test.assertTrue(menu.getSlot(0).getItem().has(DataComponents.LORE), "destination tooltip missing");
            click(p, menu, 0);
            click(p, menu, 24);
            click(p, menu, 22);
            test.assertTrue(p.containerMenu == p.inventoryMenu && p.experienceLevel == 3, "payment after cancel");

            menu = open(p, source);
            click(p, menu, 0);
            level.setBlockAndUpdate(site, Blocks.AIR.defaultBlockState());
            click(p, menu, 22);
            test.assertTrue(p.experienceLevel == 3 && open(p, source).getSlot(0).getItem().is(Items.BARRIER),
                    "destroyed stone was available");
            p.closeContainer();
            level.setBlockAndUpdate(site, Travel.WAYSTONE.get().defaultBlockState());
            for (var side : Direction.Plane.HORIZONTAL)
                level.setBlockAndUpdate(site.relative(side), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(site.above(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(site.east(), Blocks.AIR.defaultBlockState());
            for (var floor : List.of(Blocks.FROSTED_ICE, Blocks.MAGMA_BLOCK, Blocks.CAMPFIRE, Blocks.LAVA, Blocks.POWDER_SNOW)) {
                level.setBlockAndUpdate(site.east().below(), floor.defaultBlockState());
                menu = open(p, source);
                test.assertTrue(menu.getSlot(0).getItem().is(Items.ENDER_PEARL), "lost permanent activation");
                click(p, menu, 0);
                click(p, menu, 22);
                test.assertTrue(p.experienceLevel == 3 && p.position().equals(start), "hazardous landing on " + floor);
            }
            level.setBlockAndUpdate(site.east().below(), Blocks.STONE.defaultBlockState());
            menu = open(p, source);
            click(p, menu, 0);
            p.giveExperienceLevels(-3);
            click(p, menu, 22);
            test.assertTrue(p.position().equals(start) && p.experienceLevel == 0, "unpaid trip");
            p.giveExperienceLevels(3);
            menu = open(p, source);
            click(p, menu, 0);
            level.setBlockAndUpdate(source, Blocks.AIR.defaultBlockState());
            click(p, menu, 22);
            test.assertTrue(p.position().equals(start) && p.experienceLevel == 3, "destroyed source");
        } finally { leave(p); }
        test.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 300)
    public static void waystoneNetworks(GameTestHelper test) {
        var p = join(test);
        var guest = join(test);
        var world = test.getLevel();
        var server = world.getServer();
        var nether = server.getLevel(Level.NETHER);
        var end = server.getLevel(Level.END);
        // High, empty air above the test structures and above the Nether ceiling.
        var pos = test.absolutePos(BlockPos.ZERO);
        var target = new BlockPos(pos.getX() | 15, 220, pos.getZ());
        var source = target.west(20);
        var start = source.south().getBottomCenter();
        var landing = target.east();
        Runnable cleanup = () -> {
            leave(p);
            leave(guest);
            for (var level : List.of(world, nether, end)) level.removeBlock(source, false);
            for (var block : List.of(target, target.above(), landing.below())) world.removeBlock(block, false);
        };
        try {
            p.setNoGravity(true);
            guest.setNoGravity(true);
            var map = MapItem.create(world, target.getX(), target.getZ(), (byte) 2, true, true);
            p.getInventory().add(map.copy());
            guest.getInventory().add(map.copy());
            world.setBlockAndUpdate(target, Travel.WAYSTONE.get().defaultBlockState());
            world.setBlockAndUpdate(landing.below(), Blocks.STONE.defaultBlockState());
            p.setPos(landing.getBottomCenter());
            test.assertTrue(open(p, target) != p.inventoryMenu, "target activation failed");
            p.closeContainer();
            world.setBlockAndUpdate(target.above(), Blocks.STONE.defaultBlockState());
            AbstractContainerMenu stale = null;
            for (var level : List.of(world, nether, end)) {
                level.setBlockAndUpdate(source, Travel.WAYSTONE.get().defaultBlockState());
                p.teleportTo(level, start.x, start.y, start.z, 0, 0);
                if (stale != null) {
                    click(p, stale, 22);
                    test.assertTrue(p.serverLevel() == level && p.experienceLevel == 3 && !stale.stillValid(p),
                            "cross-dimension request accepted");
                }
                var menu = open(p, source);
                if (level == world) {
                    guest.setPos(start);
                    test.assertTrue(open(guest, source).getSlot(0).getItem().isEmpty(), "map activated guest destination");
                    click(p, menu, 0);
                    stale = menu;
                } else {
                    test.assertTrue(menu != p.inventoryMenu && menu.getSlot(0).getItem().isEmpty(), "foreign destination");
                    p.closeContainer();
                }
            }
            test.assertTrue(PlayerState.permanent(p).getCompound("waystones").size() == 3, "lost network");
            p.teleportTo(world, start.x, start.y, start.z, 0, 0);
            depart(p, source, 0);
        } catch (RuntimeException failure) {
            cleanup.run();
            throw failure;
        }
        // The safety query may have to wait for the neighboring chunk's entities.
        test.startSequence().thenWaitUntil(() -> {
            progress(p);
            test.assertTrue(p.containerMenu==p.inventoryMenu, "waiting for cross-chunk landing");
        }).thenExecute(() -> {
            try {
                test.assertTrue(p.blockPosition().equals(landing) && p.experienceLevel == 2
                        && PlayerState.souls(p) == 40 && PlayerState.skill(p, "attack") == 6,
                        "cross-chunk trip failed or charged twice");
            } finally { cleanup.run(); }
        }).thenSucceed();
    }
}
