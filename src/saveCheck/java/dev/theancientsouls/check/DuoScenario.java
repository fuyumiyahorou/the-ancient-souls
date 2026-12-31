package dev.theancientsouls.check;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.souls.SoulOrb;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import static dev.theancientsouls.check.SaveCheck.expect;

/**
 * Runs only on the integrated server thread. Files cue the two clients, but
 * interactions, commands, menu clicks, respawn, logout and login travel through
 * ordinary game connections. No direct call to a grave operation is made here.
 */
@EventBusSubscriber(modid = "tas_save_check", value = Dist.CLIENT)
final class DuoScenario {
    private static final BlockPos OW = new BlockPos(248, 195, 248);
    private static final BlockPos NETHER = new BlockPos(248, 108, 248);
    private static final String KEY = "the_ancient_souls:remains";
    private enum Stage {
        JOIN, FIRST, FIRST_RESPAWN, SECOND, SECOND_RESPAWN, LISTS, DENIED, CLAIM_SECOND,
        QUIT, LOGIN, RETURN, CLAIM_FIRST, REVERSE, AGAIN, OPEN, SINGLE, PACK_LOGIN, REOPEN, GATHER, FINISH
    }

    private static Stage stage = Stage.JOIN;
    private static int start = -1, now, deniedPackets, visitorPackets;
    private static UUID owner, other, target;
    private static ServerPlayer previous;
    private static DuoKit first, second, friend;
    private static CompoundTag beforeLogout;

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void interaction(PlayerInteractEvent.EntityInteractSpecific event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !event.getTarget().getUUID().equals(target)
                || !event.isCanceled()) return;
        if (stage == Stage.DENIED && p.getUUID().equals(other)) deniedPackets++;
        if (p.getUUID().equals(owner)) visitorPackets++;
    }

    private static void enter(Stage next) {
        stage = next;
        start = now;
        System.out.println("TAS_DUO stage=" + stage + " tick=" + now);
    }

    private static void signal(Path folder, String name, int id) throws IOException {
        var temp = folder.resolve(name + ".part");
        Files.writeString(temp, Integer.toString(id));
        Files.move(temp, folder.resolve(name), StandardCopyOption.ATOMIC_MOVE);
    }

    private static boolean ack(Path folder, String name) {
        return Files.isRegularFile(folder.resolve(name + ".ok"));
    }

    private static ListTag records(ServerPlayer p) {
        return p.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getList(KEY, Tag.TAG_COMPOUND);
    }

    private static CompoundTag record(ServerPlayer p, int id) {
        var list = records(p);
        for (int i = 0; i < list.size(); i++) {
            var r = list.getCompound(i);
            if (r.getInt("Id") != id) continue;
            expect(r.getUUID("Owner").equals(owner) && r.getString("Dimension").equals(
                    (id == 1 ? Level.NETHER : Level.OVERWORLD).location().toString())
                    && BlockPos.of(r.getLong("Position")).equals(id == 1 ? NETHER : OW), "wrong owner or site " + id);
            return r;
        }
        throw new IllegalStateException("TAS_DUO missing grave " + id + " at " + stage);
    }

    private static int marker(ServerPlayer p, int id) {
        var r = record(p, id);
        if (!r.hasUUID("Marker")) return -1;
        var stand = p.serverLevel().getEntity(r.getUUID("Marker"));
        if (!(stand instanceof ArmorStand) || !stand.getTags().contains(KEY)) return -1;
        target = stand.getUUID();
        return stand.getId();
    }

    private static void platform(ServerLevel level, BlockPos center) {
        level.getChunkAt(center);
        boolean hot = level.dimension() == Level.NETHER;
        for (var pos : BlockPos.betweenClosed(center.offset(-6, -1, -6), center.offset(6, 5, 6))) {
            int dx = Math.abs(pos.getX() - center.getX()), dz = Math.abs(pos.getZ() - center.getZ());
            boolean floor = pos.getY() < center.getY(), edge = dx == 6 || dz == 6;
            var block = floor ? hot ? Blocks.POLISHED_BLACKSTONE_BRICKS : Blocks.STONE_BRICKS : Blocks.AIR;
            if (pos.getY() == center.getY() + 5 || edge && !floor)
                block = hot ? Blocks.NETHER_BRICKS : Blocks.GLASS;
            if (edge && pos.getY() == center.getY() + 1 && (dx == 3 || dz == 3))
                block = hot ? Blocks.SHROOMLIGHT : Blocks.SEA_LANTERN;
            level.setBlock(pos, block.defaultBlockState(), 2);
        }
    }

    private static void move(ServerPlayer p, ServerLevel level, BlockPos pos, float yaw) {
        p.teleportTo(level, pos.getX() + .5, pos.getY(), pos.getZ() + .5, yaw, 12);
        p.fallDistance = 0;
    }

    private static void noLoss(ServerLevel level, BlockPos pos) {
        var box = new AABB(pos).inflate(6);
        expect(level.getEntitiesOfClass(ItemEntity.class, box).isEmpty(), "loose cargo on ground");
        expect(level.getEntitiesOfClass(ArmorStand.class, box, a -> a.getTags().contains(KEY)).isEmpty(),
                "uncleared marker");
    }

    private static void die(ServerPlayer player, BlockPos pos) {
        previous = player;
        var level = player.serverLevel();
        player.kill();
        expect(!player.isAlive() && DuoKit.blank(player), "death did not transfer the complete kit");
        var box = new AABB(pos).inflate(4);
        expect(level.getEntitiesOfClass(SoulOrb.class, box).isEmpty()
                && level.getEntitiesOfClass(ItemEntity.class, box).isEmpty(), "death created duplicate items or souls");
    }

    static boolean tick(ServerPlayer host, ServerPlayer guest, Path folder) throws Exception {
        var server = host.serverLevel().getServer();
        now = server.getTickCount();
        if (start == -1) start = now;
        int age = now - start;
        if (age > 0 && age % 200 == 0)
            System.out.println("TAS_DUO waiting=" + stage + " ticks=" + age + " visitor="
                    + (guest == null ? "absent" : guest.serverLevel().dimension().location() + " "
                        + guest.blockPosition() + " alive=" + guest.isAlive() + " records=" + records(guest).size())
                    + " packets=" + deniedPackets + "/" + visitorPackets);
        expect(age < 2400, "TAS_DUO timed out at " + stage + " guest="
                + (guest == null ? "absent" : guest.isAlive() + " " + guest.position() + " souls="
                    + PlayerState.souls(guest) + " records=" + records(guest).size())
                + " packets=" + deniedPackets + "/" + visitorPackets);
        if (guest == null && stage != Stage.QUIT && stage != Stage.SINGLE) return false;
        if (stage != Stage.JOIN && guest != null) expect(guest.getUUID().equals(owner), "different visitor identity");
        var main = server.overworld();
        var nether = server.getLevel(Level.NETHER);
        switch (stage) {
            case JOIN -> {
                if (!guest.isAlive() || guest.isChangingDimension()) return false;
                owner = guest.getUUID();
                other = host.getUUID();
                expect(!other.equals(owner) && records(host).isEmpty() && records(guest).isEmpty(), "need two fresh players");
                main.getGameRules().getRule(GameRules.RULE_DO_IMMEDIATE_RESPAWN).set(true, server);
                main.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(false, server);
                platform(main, OW);
                platform(nether, NETHER);
                host.setGameMode(GameType.SURVIVAL);
                guest.setGameMode(GameType.SURVIVAL);
                move(host, main, OW.west(2).south(2), -135);
                host.getInventory().setItem(8, new ItemStack(Items.EMERALD, 2));
                PlayerState.setSouls(host, 17);
                friend = DuoKit.read(host);
                guest.setRespawnPosition(Level.OVERWORLD, OW.south(2), 180, true, false);
                move(guest, nether, NETHER, 180);
                enter(Stage.FIRST);
            }
            case FIRST -> {
                if (age < 24 || guest.isChangingDimension() || !guest.onGround()) return false;
                expect(guest.serverLevel() == nether && guest.blockPosition().equals(NETHER), "first site");
                first = DuoKit.issue(guest, true);
                for (int i=0; i<4; i++)
                    guest.inventoryMenu.getCraftSlots().setItem(i,new ItemStack(Items.OAK_PLANKS,i+1));
                expect(guest.inventoryMenu.getSlot(0).getItem().is(Items.CRAFTING_TABLE),"crafting result missing");
                die(guest, NETHER);
                enter(Stage.FIRST_RESPAWN);
            }
            case FIRST_RESPAWN, SECOND_RESPAWN -> {
                if (guest == previous || !guest.isAlive() || guest.isChangingDimension()) return false;
                expect(guest.serverLevel() == main && DuoKit.blank(guest), "incorrect respawn");
                first.checkGrave(record(guest, 1), 20, 0);
                if (stage == Stage.FIRST_RESPAWN) {
                    expect(records(guest).size() == 1, "missing first grave");
                    move(guest, main, OW, 180);
                    enter(Stage.SECOND);
                } else {
                    expect(records(guest).size() == 2, "continuous deaths did not create two records");
                    second.checkGrave(record(guest, 2), 5, 0);
                    move(guest, main, OW.south(2), 180);
                    enter(Stage.LISTS);
                    signal(folder, "host-list", 0);
                    signal(folder, "guest-list", 0);
                    System.out.println("TAS_DUO deaths=2 nether=20 overworld=5 carried=0 host=17");
                }
            }
            case SECOND -> {
                if (age < 24 || !guest.onGround()) return false;
                expect(guest.blockPosition().equals(OW), "second site");
                second = DuoKit.issue(guest, false);
                die(guest, OW);
                enter(Stage.SECOND_RESPAWN);
            }
            case LISTS -> {
                if (!ack(folder, "host-list") || !ack(folder, "guest-list")) return false;
                int id = marker(guest, 2);
                if (id < 0) return false;
                enter(Stage.DENIED);
                signal(folder, "host-denied", id);
            }
            case DENIED -> {
                if (!ack(folder, "host-denied") || deniedPackets < 1 || age < 10) return false;
                friend.checkPlayer(host, 17);
                expect(records(host).isEmpty() && DuoKit.blank(guest), "intruder changed owner assets");
                first.checkGrave(record(guest, 1), 20, 0);
                second.checkGrave(record(guest, 2), 5, 0);
                int id = marker(guest, 2);
                expect(id >= 0, "marker disappeared after unauthorized interaction");
                System.out.println("TAS_DUO denied=" + deniedPackets + " owner_records=2 friend_unchanged=true");
                enter(Stage.CLAIM_SECOND);
                signal(folder, "guest-second", id);
            }
            case CLAIM_SECOND -> {
                if (!ack(folder, "guest-second") || records(guest).size() != 1 || age < 12) return false;
                second.checkPlayer(guest, 5);
                first.checkGrave(record(guest, 1), 20, 0);
                noLoss(main, OW);
                beforeLogout = record(guest, 1).copy();
                previous = guest;
                enter(Stage.QUIT);
                signal(folder, "guest-leave", 0);
            }
            case QUIT -> {
                if (guest != null || !ack(folder, "guest-leave")) return false;
                expect(server.getPlayerList().getPlayer(owner) == null, "guest still in player list");
                enter(Stage.LOGIN);
                signal(folder, "guest-rejoin", 0);
            }
            case LOGIN -> {
                if (!ack(folder, "guest-rejoin") || guest.isChangingDimension() || !guest.isAlive()) return false;
                expect(guest != previous && guest.serverLevel() == main && records(guest).size() == 1
                        && beforeLogout.equals(record(guest, 1)), "reconnect lost pending grave");
                second.checkPlayer(guest, 5);
                System.out.println("TAS_DUO rejoined=true records=1 nether=20 carried=5 full_kit=true");
                move(guest, nether, NETHER.south(2), 180);
                enter(Stage.RETURN);
            }
            case RETURN -> {
                if (age < 20 || guest.isChangingDimension() || guest.serverLevel() != nether) return false;
                int id = marker(guest, 1);
                if (id < 0) return false;
                first.checkGrave(record(guest, 1), 20, 0);
                enter(Stage.CLAIM_FIRST);
                signal(folder, "guest-first", id);
            }
            case CLAIM_FIRST, REVERSE, AGAIN -> {
                boolean reverse = stage == Stage.REVERSE;
                int revision = reverse ? 2 : stage == Stage.AGAIN ? 3 : 1;
                String name = reverse ? "guest-reverse" : stage == Stage.AGAIN ? "guest-again" : "guest-first";
                if (!ack(folder, name) || record(guest, 1).getInt("Revision") < revision
                        || guest.getPersistentData().getLong("the_ancient_souls:swapped") > nether.getGameTime()) return false;
                (reverse ? second : first).checkPlayer(guest, 25);
                (reverse ? first : second).checkGrave(record(guest, 1), 0, revision);
                System.out.println("TAS_DUO revision=" + revision + " carried=25 grave=0 gear=" + (reverse ? 2 : 1));
                if (revision == 3) {
                    enter(Stage.OPEN);
                    signal(folder, "guest-open", marker(guest, 1));
                } else {
                    enter(reverse ? Stage.AGAIN : Stage.REVERSE);
                    signal(folder, reverse ? "guest-again" : "guest-reverse", 0);
                }
            }
            case OPEN -> {
                if (!ack(folder, "guest-open") || guest.containerMenu == guest.inventoryMenu) return false;
                expect(guest.containerMenu.getSlot(42).hasItem(), "pack missing from preview");
                for (int i=0; i<4; i++)
                    expect(guest.containerMenu.getSlot(47+i).getItem().getCount()==i+1, "missing input "+i);
                enter(Stage.SINGLE);
                signal(folder, "guest-slot", 0);
            }
            case SINGLE -> {
                if (!ack(folder, "guest-slot") || guest != null || server.getPlayerList().getPlayer(owner) != null) return false;
                enter(Stage.PACK_LOGIN);
                signal(folder, "guest-pack-login", 0);
            }
            case PACK_LOGIN -> {
                if (!ack(folder, "guest-pack-login") || guest.isChangingDimension() || !guest.isAlive()) return false;
                expect(guest.serverLevel() == nether && guest.containerMenu == guest.inventoryMenu, "stale preview on reconnect");
                int id = marker(guest, 1);
                if (id < 0) return false;
                second.withoutPack(guest).checkGrave(record(guest, 1), 0, 4);
                first.combined(guest, second, false).checkPlayer(guest, 25);
                System.out.println("TAS_DUO menu_disconnect=true restored_dimension=nether revision=4 pack_count=1");
                enter(Stage.REOPEN);
                signal(folder, "guest-reopen", id);
            }
            case REOPEN -> {
                if (!ack(folder, "guest-reopen") || guest.containerMenu != guest.inventoryMenu) return false;
                expect(visitorPackets >= 4, "missing marker interactions");
                second.withoutPack(guest).checkGrave(record(guest, 1), 0, 4);
                first.combined(guest, second, false).checkPlayer(guest, 25);
                System.out.println("TAS_DUO revision=4 pack_transferred=1 duplicate=0 reopened=true");
                enter(Stage.GATHER);
                signal(folder, "guest-gather", 0);
            }
            case GATHER -> {
                if (!ack(folder, "guest-gather") || !records(guest).isEmpty()) return false;
                enter(Stage.FINISH);
            }
            case FINISH -> {
                if (age < 20) return false;
                friend.checkPlayer(host, 17);
                first.combined(guest, second, true).checkPlayer(guest, 25);
                expect(guest.getInventory().countItem(Items.OAK_PLANKS)==10
                        && guest.getInventory().countItem(Items.CRAFTING_TABLE)==0, "unpaid recipe result");
                System.out.println("TAS_DUO_CRAFT inputs=10 preview=0");
                expect(records(host).isEmpty() && records(guest).isEmpty(), "leftover records");
                noLoss(main, OW);
                noLoss(nether, NETHER);
                System.out.println("TAS_DUO_OK deaths=2 owner=25 host=17 records=0 packs=2 cargo=matched markers=0"
                        + " player_interactions=" + visitorPackets + " intruder_interactions=" + deniedPackets);
                return true;
            }
        }
        return false;
    }
}
