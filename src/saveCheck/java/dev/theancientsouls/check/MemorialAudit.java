package dev.theancientsouls.check;

import com.mojang.blaze3d.platform.InputConstants;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.remains.MemorialPage;
import dev.theancientsouls.remains.MemorialScreen;
import java.util.HashSet;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import org.lwjgl.glfw.GLFW;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Six deaths in the same place, checked across two real launches of the disposable world. */
final class MemorialAudit {
    private static final int COUNT = 6;
    private static final HashSet<BlockPos> locations = new HashSet<>();
    private static CompletableFuture<Void> job;
    private static BlockPos site;
    private static int stage, ticks, deaths, recovered;

    private static void run(Minecraft mc, Consumer<ServerPlayer> work) {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        job = server.submit(() -> work.accept(server.getPlayerList().getPlayer(id)));
    }

    private static void die(ServerPlayer player, int number) {
        expect(player.getInventory().isEmpty() && PlayerState.souls(player) == 0
                && !player.isCreative() && !player.isSpectator(), "survival fixture");
        var world = player.serverLevel();
        if (number == 1) {
            site = player.blockPosition().atY(176);
            for (var p : BlockPos.betweenClosed(site.offset(-5,-1,-5), site.offset(5,4,5))) {
                world.setBlock(p, (p.getY() < 176 || p.getY() == 180 ? Blocks.GLASS : Blocks.AIR).defaultBlockState(), 2);
            }
            world.setDayTime(6000);
            player.setRespawnPosition(Level.OVERWORLD, site, 0, true, false);
        }
        player.teleportTo(world, site.getX()+.5, site.getY(), site.getZ()+.5, 0, 0);
        player.getInventory().setItem(0, new ItemStack(Items.GOLD_NUGGET, number));
        PlayerState.setSouls(player, number);
        player.kill();
        expect(MemorialPage.read(player, 0).total() == number, "missing death " + number);
    }

    private static void click(Minecraft mc, int offset) {
        var screen = mc.screen;
        int x = (screen.width-304)/2+offset, y = (screen.height-230)/2+210;
        expect(screen.mouseClicked(x, y, 0), "button " + offset);
        screen.mouseReleased(x, y, 0);
    }

    private static boolean page(Minecraft mc, int index) {
        if (!(mc.screen instanceof MemorialScreen screen) || screen.page() == null) return false;
        var page = screen.page();
        expect(page.page() == index && page.total() == COUNT && page.pages() == 2, "pagination " + page);
        int expected = COUNT - index * MemorialPage.PAGE_SIZE;
        expect(page.entries().size() == Math.min(expected, MemorialPage.PAGE_SIZE), "page length");
        for (var row : page.entries()) {
            expect(row.id() == expected && row.souls() == expected && row.items() == expected
                    && row.position() != null && !row.exchanged(), "bad entry " + row);
            locations.add(row.position());
            expected--;
        }
        return true;
    }

    private static void check(ServerPlayer player, int claimed) {
        var markers = player.serverLevel().getEntitiesOfClass(ArmorStand.class,
                new AABB(player.blockPosition()).inflate(9), m -> m.getTags().contains("the_ancient_souls:remains"));
        expect(markers.size() == COUNT - claimed && markers.stream().allMatch(m -> locations.contains(m.blockPosition()))
                && markers.stream().map(ArmorStand::blockPosition).distinct().count() == markers.size(), "marker count or location");
        int expected = claimed * (claimed + 1) / 2;
        expect(PlayerState.souls(player) == expected && player.getInventory().countItem(Items.GOLD_NUGGET) == expected
                && MemorialPage.read(player, 0).total() == COUNT - claimed, "recovery " + claimed);
    }

    static boolean tick(Minecraft mc, boolean reopen) {
        expect(++ticks < 600, "records timeout " + stage);
        if (job != null) {
            if (!job.isDone()) return false;
            job.join();
            job = null;
            ticks = 0;
        }
        if (ticks < 8) return false;
        switch (stage) {
            case 0 -> {
                if (mc.screen != null || !mc.player.isAlive() || mc.player.tickCount < 20 || ticks < 24) return false;
                if (!reopen && deaths < COUNT) {
                    int number = ++deaths;
                    run(mc, player -> die(player, number));
                    return false;
                }
                KeyMapping.click(dev.theancientsouls.clienthud.ClientKeys.JOURNAL.getKey());
            }
            case 1 -> {
                if (!(mc.screen instanceof dev.theancientsouls.clienthud.JournalScreen journal)) return false;
                expect(journal.mouseClicked(journal.width/2-73,journal.height/2+61,0),"open memorials");
            }
            case 2, 3, 4 -> {
                if (!page(mc, stage == 2 ? 0 : 1)) return false;
                click(mc, stage == 2 ? 104 : stage == 3 ? 174 : 36);
            }
            case 5 -> {
                if (!page(mc, 0)) return false;
                expect(locations.size() == COUNT, "overlapping locations " + locations);
                click(mc, 248);
                mc.screen.onClose();
                run(mc, player -> check(player, 0));
            }
            case 6 -> {
                System.out.println("TAS_CHECK_RECORDS reopen=" + reopen + " sorted=6 markers=6 pages=2 refresh=ok");
                if (!reopen) return true;
            }
            case 7 -> {
                if (ticks < 22) return false;
                int claimed = ++recovered;
                run(mc, player -> {
                    var commands = player.serverLevel().getServer().getCommands();
                    String line = "remains gather " + claimed + " 0";
                    commands.performPrefixedCommand(player.createCommandSourceStack(), line);
                    commands.performPrefixedCommand(player.createCommandSourceStack(), line);
                    check(player, claimed);
                });
                if (recovered < COUNT) return false;
            }
            case 8 -> {
                if (mc.player.getInventory().countItem(Items.GOLD_NUGGET) != 21) return false;
                System.out.println("TAS_CHECK_RECORDS_OK claimed=6 repeated=6 nuggets=21 souls=21 markers=0");
                return true;
            }
        }
        stage++;
        ticks = 0;
        return false;
    }
}
