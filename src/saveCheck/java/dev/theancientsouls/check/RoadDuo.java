package dev.theancientsouls.check;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.exploration.SiteMaps;
import dev.theancientsouls.travel.Travel;
import dev.theancientsouls.travel.WaystoneScreen;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Two independent clients. Only the initial discovery visits use fixture teleports.
 * Both paid journeys use actual clicks and normal game packets. */
final class RoadDuo {
    // sqrt(601^2 + 800^2) is just above 1000. Rounding down before billing would lose a level.
    private static final BlockPos INN = new BlockPos(243, 195, 248);
    private static final BlockPos TOMB = INN.offset(601, 0, 800);
    private static final BlockPos CACHE = TOMB.north(2);
    private static final int FARE = 2;
    private static String alias(boolean guest) { return guest ? "Guest Lodge" : "Host River"; }

    private static void checkPersonal(ServerPlayer p, boolean guest) {
        String key = Long.toString(INN.asLong());
        var data = PlayerState.permanent(p);
        expect(data.getCompound("waystone_names").getCompound("minecraft:overworld").getString(key).equals(alias(guest))
                && data.getCompound("waystone_pins").getCompound("minecraft:overworld").getBoolean(key) == !guest,
                "shared waystone preferences for " + p.getScoreboardName());
    }

    private enum Step {
        DISCOVER, COMPARE, VISIT, OUTBOUND, CROSS, RETURN, HOME;

        String cue(boolean guest) {
            return (guest ? "guest-road-" : "host-road-") + name().toLowerCase(Locale.ROOT);
        }

        boolean hostParticipates() { return this != VISIT; }
    }

    static final String[] HOST = Arrays.stream(Step.values()).filter(Step::hostParticipates)
            .map(step -> step.cue(false)).toArray(String[]::new);
    static final String[] GUEST = Arrays.stream(Step.values()).map(step -> step.cue(true)).toArray(String[]::new);

    // Server thread only. Both players must report that they selected the route
    // before either receives permission to click the confirmation button.
    private static Step step;
    private static int started = -1, hostArrival, guestArrival;

    private static void release(Path folder, Step next, int now) throws IOException {
        step = next;
        started = now;
        hostArrival = guestArrival = -1;
        if (step.hostParticipates()) Files.createFile(folder.resolve(step.cue(false)));
        Files.createFile(folder.resolve(step.cue(true)));
        System.out.println("TAS_ROADS step=" + next + " tick=" + now);
    }

    private static void platform(ServerLevel level, BlockPos stone) {
        level.getChunkAt(stone);
        for (var pos : BlockPos.betweenClosed(stone.offset(-3,-1,-3), stone.offset(3,4,3))) {
            var block = pos.getY() < stone.getY() ? Blocks.STONE_BRICKS
                    : pos.getY() == stone.getY() + 4 ? Blocks.GLASS : Blocks.AIR;
            level.setBlock(pos, block.defaultBlockState(), 2);
        }
        level.setBlockAndUpdate(stone, Travel.WAYSTONE.get().defaultBlockState());
        var cache = stone.north(2);
        level.setBlockAndUpdate(cache, Blocks.BARREL.defaultBlockState());
        var barrel = level.getBlockEntity(cache);
        expect(barrel != null, "missing road cache");
        if (stone.equals(TOMB)) barrel.getPersistentData().putString("the_ancient_souls:shrine", "snow_tomb");
        else barrel.getPersistentData().putBoolean("the_ancient_souls:wayfarer_cache", true);
        barrel.setChanged();
    }

    private static void visit(ServerPlayer p, BlockPos stone, boolean guest) {
        var pos = guest ? stone.east(2) : stone.south(2);
        p.teleportTo(p.serverLevel(), pos.getX() + .5, pos.getY(), pos.getZ() + .5, guest ? 90 : 180, 34);
        p.resetFallDistance();
    }

    private static void prepare(ServerPlayer p, boolean guest, ItemStack chart) {
        expect(p.getInventory().isEmpty() && p.experienceLevel == 0
                && !PlayerState.permanent(p).contains("waystones"), "need fresh road fixture");
        p.setGameMode(GameType.SURVIVAL);
        p.getInventory().selected = 0;
        p.getInventory().setItem(0, chart.copy());
        p.inventoryMenu.broadcastChanges();
        p.giveExperienceLevels(guest ? 7 : 10);
        PlayerState.setSouls(p, guest ? 19 : 31);
        PlayerState.setSkill(p, "attack", guest ? 3 : 6);
        visit(p, guest ? INN : TOMB, guest);
    }

    private static void verify(Player p, boolean guest, int trips) {
        int xp = (guest ? 7 : 10) - trips * FARE;
        expect(p.experienceLevel == xp && PlayerState.souls(p) == (guest ? 19 : 31)
                && PlayerState.skill(p, "attack") == (guest ? 3 : 6),
                "wrong XP, souls or skill for " + p.getScoreboardName() + " trips=" + trips
                        + " xp=" + p.experienceLevel + " souls=" + PlayerState.souls(p));
        expect(CACHE.equals(SiteMaps.target(p.getMainHandItem())), "shared chart changed");
    }

    private static void network(ServerPlayer player, boolean inn, boolean tomb) {
        var active = PlayerState.permanent(player).getCompound("waystones").getCompound("minecraft:overworld");
        expect(active.size() == (inn ? 1 : 0) + (tomb ? 1 : 0)
                && (active.getLong(Long.toString(INN.asLong())) == INN.asLong()) == inn
                && (active.getLong(Long.toString(TOMB.asLong())) == TOMB.asLong()) == tomb,
                "non-personal stone network " + player.getScoreboardName() + " " + active);
    }

    private static void landing(ServerPlayer host, ServerPlayer guest, BlockPos end) {
        expect(hostArrival >= 0 && guestArrival >= 0 && host.blockPosition().distSqr(end) == 1 && guest.blockPosition().distSqr(end) == 1
                && !host.getBoundingBox().intersects(guest.getBoundingBox()),
                "wrong or overlapping arrival " + host.position() + " " + guest.position());
        System.out.println("TAS_ROADS landed=" + end + " host=" + host.blockPosition() + " guest="
                + guest.blockPosition() + " levels=" + host.experienceLevel + "/" + guest.experienceLevel
                + " arrival_ticks=" + hostArrival + "/" + guestArrival);
    }

    static boolean tick(ServerPlayer host, ServerPlayer guest, Path folder) throws Exception {
        var level = host.serverLevel();
        int now = level.getServer().getTickCount();
        if (started < 0) started = now;
        int age = now - started;
        if (age > 0 && age % 200 == 0) System.out.println("TAS_ROADS waiting=" + step + " age=" + age
                + " host=" + host.position() + " guest=" + (guest == null ? "absent" : guest.position()));
        expect(age < 1800, "road server timeout " + step);
        if (guest == null || !guest.isAlive() || guest.isChangingDimension()) return false;
        if (step == null) {
            expect(level == guest.serverLevel() && !host.getUUID().equals(guest.getUUID()), "two road players");
            platform(level, INN);
            platform(level, TOMB);
            // Put the tagged cache at the inner edge of the actual map search radius.
            var offer = SiteMaps.offer(level, CACHE.south(48));
            expect(offer != null && CACHE.equals(SiteMaps.target(offer.getResult())), "expected snow tomb map");
            prepare(host, false, offer.getResult());
            prepare(guest, true, offer.getResult());
            release(folder, Step.DISCOVER, now);
            return false;
        }
        if (step == Step.CROSS || step == Step.HOME) {
            // Catch a transient overlap before entity pushing or a client round trip can hide it.
            var end = step == Step.CROSS ? TOMB : INN;
            if (hostArrival < 0 && host.blockPosition().distSqr(end) == 1) hostArrival = now;
            if (guestArrival < 0 && guest.blockPosition().distSqr(end) == 1) guestArrival = now;
            expect(!host.getBoundingBox().intersects(guest.getBoundingBox()), "overlap on " + step
                    + " tick=" + now + " host=" + host.position() + " guest=" + guest.position());
        }
        if ((step.hostParticipates() && !Files.exists(folder.resolve(step.cue(false) + ".ok")))
                || !Files.exists(folder.resolve(step.cue(true) + ".ok"))) return false;
        boolean selected = step == Step.OUTBOUND || step == Step.RETURN;
        for (var player : new ServerPlayer[]{host, guest}) {
            if (selected) {
                expect(player.containerMenu != player.inventoryMenu
                        && player.containerMenu.getSlot(22).getItem().is(Items.LIME_DYE), "no selected destination");
            } else if (player.containerMenu != player.inventoryMenu) return false;
        }
        int paid = switch (step) { case CROSS, RETURN -> 1; case HOME -> 2; default -> 0; };
        verify(host, false, paid);
        verify(guest, true, paid);
        network(host, step != Step.DISCOVER, true);
        network(guest, true, step != Step.DISCOVER && step != Step.COMPARE);
        if (step != Step.DISCOVER) {
            checkPersonal(host,false);
            checkPersonal(guest,true);
        }
        expect(host.getMainHandItem().get(DataComponents.MAP_ID).equals(guest.getMainHandItem().get(DataComponents.MAP_ID)),
                "players hold different map IDs");
        switch (step) {
            case DISCOVER -> {
                visit(host, INN, false);
                release(folder, Step.COMPARE, now);
            }
            case COMPARE -> {
                expect(host.blockPosition().equals(INN.south(2)) && guest.blockPosition().equals(INN.east(2)),
                        "cancel moved player");
                System.out.println("TAS_ROADS shared_map=true host_destinations=1 guest_destinations=0 cancel_levels=10/7");
                visit(guest, TOMB, true);
                release(folder, Step.VISIT, now);
            }
            case VISIT -> {
                expect(guest.blockPosition().equals(TOMB.east(2)), "cancel moved guest");
                visit(guest, INN, true);
                release(folder, Step.OUTBOUND, now);
            }
            case OUTBOUND -> {
                System.out.println("TAS_ROADS private_aliases=true independent_pins=true reopened=true");
                release(folder, Step.CROSS, now);
            }
            case CROSS -> {
                landing(host, guest, TOMB);
                release(folder, Step.RETURN, now);
            }
            case RETURN -> release(folder, Step.HOME, now);
            case HOME -> {
                landing(host, guest, INN);
                System.out.println("TAS_ROADS_OK trips=4 distance_squared=1001201 fare=2 levels=6/3 souls=31/19 attack=6/3");
                return true;
            }
        }
        return false;
    }

    // Each client has its own event loop, independent of the server stage above.
    private static String current;
    private static int action, age, wait;
    private static boolean edited;
    private static long discoveryReadyAt;
    private static final long DISCOVERY_SETTLE_MS = 600L + 2L * Integer.getInteger("tas.duoDelayMs", 0);

    private static void click(WaystoneScreen screen, int x, int y) {
        x += (screen.width - 300) / 2;
        y += (screen.height - 237) / 2;
        expect(screen.mouseClicked(x, y, 0), "waystone button " + current + " " + x + " " + y);
        screen.mouseReleased(x, y, 0);
    }

    static boolean input(Minecraft mc, String name, Path folder) {
        if (!name.equals(current)) {
            current = name;
            action = age = wait = 0;
            mc.getToasts().clear();
            mc.gui.getChat().clearMessages(false);
        }
        expect(++age < 1100, "road client timeout " + name + " action=" + action + " screen=" + mc.screen
                + " pos=" + mc.player.position() + " xp=" + mc.player.experienceLevel);
        boolean guest = name.startsWith("guest-");
        var task = Step.valueOf(name.substring(name.lastIndexOf('-') + 1).toUpperCase(Locale.ROOT));
        if (task == Step.CROSS || task == Step.HOME) {
            if (action == 0) {
                expect(mc.screen instanceof WaystoneScreen, "screen closed before confirmation");
                click((WaystoneScreen)mc.screen, 245, 217);
                action = 1;
                return false;
            }
            var end = task == Step.CROSS ? TOMB : INN;
            if (mc.screen != null || mc.player.blockPosition().distSqr(end) != 1 || !mc.player.onGround()
                    || !mc.level.getBlockState(end).is(Travel.WAYSTONE.get()) || ++wait < 10) return false;
            verify(mc.player, guest, task == Step.CROSS ? 1 : 2);
            return true;
        }

        var origin = task == Step.VISIT || task == Step.RETURN || task == Step.DISCOVER && !guest ? TOMB : INN;
        var target = origin.equals(INN) ? TOMB : INN;
        boolean empty = task == Step.DISCOVER || task == Step.COMPARE && guest;
        if (action == 0) {
            if (mc.screen != null || !mc.player.onGround() || age < 12 || mc.player.blockPosition().distSqr(origin) > 4
                    || !mc.level.getBlockState(origin).is(Travel.WAYSTONE.get())
                    || !CACHE.equals(SiteMaps.target(mc.player.getMainHandItem()))) {
                wait = 0;
                return false;
            }
            if (task == Step.DISCOVER) {
                // The cue can arrive during login. Vanilla ignores block use while a position
                // acknowledgement is pending. Count stable ticks only after the fixture has synced,
                // and allow a full delayed round trip even if the client runs catch-up ticks.
                var stand = guest ? origin.east(2) : origin.south(2);
                if (mc.player.containerMenu != mc.player.inventoryMenu || !mc.player.blockPosition().equals(stand)
                        || !mc.level.getBlockState(stand.below()).is(Blocks.STONE_BRICKS)
                        || mc.player.experienceLevel != (guest ? 7 : 10)
                        || PlayerState.souls(mc.player) != (guest ? 19 : 31)
                        || PlayerState.skill(mc.player, "attack") != (guest ? 3 : 6)) {
                    wait = 0;
                    return false;
                }
                if (wait++ == 0) discoveryReadyAt = Util.getMillis();
                if (wait < 12 || Util.getMillis() - discoveryReadyAt < DISCOVERY_SETTLE_MS) return false;
                System.out.println("TAS_ROADS discover=" + name + " age=" + age + " stable=" + wait
                        + " settledMs=" + (Util.getMillis() - discoveryReadyAt));
                wait = 0;
            }
            var side = Direction.getNearest(mc.player.getX() - origin.getX() - .5,
                    mc.player.getY() - origin.getY(), mc.player.getZ() - origin.getZ() - .5);
            var hit = new BlockHitResult(origin.getCenter().relative(side, .5), side, origin, false);
            mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
            action = 1;
            return false;
        }
        if (!(mc.screen instanceof WaystoneScreen screen)) return false;
        var menu = screen.getMenu();
        if (!menu.getSlot(20).hasItem()) return false;
        var details = menu.getSlot(20).getItem().getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (++wait < 5) return false;
        expect(details.getLong("position") == origin.asLong() && details.getInt("count") == (empty ? 0 : 1),
                "wrong personal list " + name + " " + details);
        var row = menu.getSlot(0).getItem();
        // Both clients edit the same physical origin, even though only one knows a destination.
        // The guest unpins again so a shared boolean cannot pass the subsequent reopen checks.
        if (task == Step.COMPARE && !edited) {
            if (action == 1) {
                expect(details.getString("alias").isEmpty() && !details.getBoolean("pin"),"preferences leaked");
                click(screen,90,195);
                for (char c:alias(guest).toCharArray()) expect(screen.charTyped(c,0),"nickname input");
                action=3;
            } else if (action == 3) {
                click(screen,206,195);
                action=4;
            } else if (action == 4) {
                if (!alias(guest).equals(details.getString("alias"))) return false;
                click(screen,260,195);
                action=5;
            } else if (action == 5 && guest) {
                if (!details.getBoolean("pin")) return false;
                click(screen,260,195);
                action=6;
            } else {
                if (details.getBoolean("pin") == guest) return false;
                edited=true;
                action=1;
            }
            wait=0;
            return false;
        }
        if (task == Step.COMPARE || task == Step.OUTBOUND || task == Step.RETURN) {
            var meta=task==Step.RETURN ? row.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag() : details;
            expect(alias(guest).equals(meta.getString("alias")) && meta.getBoolean("pin") != guest,
                    "wrong personal waystone display " + name + " " + meta);
        }
        if (empty) {
            expect(row.isEmpty() && menu.getSlot(4).getItem().is(Items.MAP), "map unlocked destination");
        } else {
            expect(row.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getLong("position") == target.asLong(),
                    "wrong waystone target");
            if (action == 1) {
                click(screen, 140, 50);
                action = 2;
                wait = 0;
                return false;
            }
            if (!row.is(Items.ENDER_EYE) || !menu.getSlot(22).getItem().is(Items.LIME_DYE)) return false;
        }
        if (task == Step.COMPARE && !DuoCheck.picture(mc, guest ? "road_private" : "road_known")) return false;
        if (task == Step.RETURN && guest && !DuoCheck.picture(mc, "road_return")) return false;
        if (task != Step.OUTBOUND && task != Step.RETURN) click(screen, 156, 217);
        return true;
    }
}
