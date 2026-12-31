package dev.theancientsouls.check;

import dev.theancientsouls.clientmap.MapSurvey;
import dev.theancientsouls.core.PlayerState;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Isolated Windows client. The old witness is 140 blocks beyond the return point. */
final class MapLockCheck {
    private static final int OLD=384, HOME=244, Z=144;
    private static int step, age, ink, height;
    private static Path sheet, pins;
    private static byte[] original, labels;
    private static FileChannel sheetLock,pinLock;
    private static CompletableFuture<Void> pending;

    private static String hash(String value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private static void travel(Minecraft mc, int x) {
        var server=mc.getSingleplayerServer();
        var uuid=mc.player.getUUID();
        pending=server.submit(()->{
            var player=server.getPlayerList().getPlayer(uuid);
            var level=x==0?server.getLevel(Level.NETHER):server.overworld();
            int y=x==0?130:270;
            level.setBlockAndUpdate(new BlockPos(x,y-1,Z),Blocks.STONE.defaultBlockState());
            player.setGameMode(GameType.CREATIVE);
            player.teleportTo(level,x+.5,y,Z+.5,0,0);
            player.resetFallDistance();
        });
    }

    private static void unlock() throws IOException {
        try { if (sheetLock!=null) sheetLock.close(); }
        finally { if (pinLock!=null) pinLock.close(); }
    }

    static boolean tick(Minecraft mc) throws Exception {
        try {
            expect(++age<540,"map lock timeout "+step+" "+MapSurvey.stats());
            if (pending!=null) {
                if (!pending.isDone()) return false;
                pending.join();
                pending=null;
            }
            if (mc.screen!=null || !MapSurvey.ready()) return false;
            switch (step) {
                case 0 -> {
                    if (mc.player.tickCount<30) return false;
                    var root=mc.gameDirectory.toPath().toRealPath();
                    expect(root.endsWith("build/save-check"),"unexpected profile");
                    var name=mc.getSingleplayerServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getFileName();
                    Path folder=root.resolve("the_ancient_souls/maps")
                            .resolve(hash("local:"+name+"|"+PlayerState.mapWorld(mc.player)+"|"+mc.player.getUUID()))
                            .resolve(hash("minecraft:overworld"));
                    sheet=folder.resolve("r.1.0.tas");
                    pins=folder.resolve("pins.tas");
                    travel(mc,OLD);
                }
                case 1 -> {
                    if (mc.player.getBlockX()!=OLD || !MapSurvey.explored(OLD,Z)) return false;
                    ink=MapSurvey.rgb(OLD,Z);
                    height=MapSurvey.height(OLD,Z);
                    expect(MapSurvey.savePin(0,OLD,Z,1,"Keep"),"create original");
                    travel(mc,0);
                }
                case 2 -> {
                    if (mc.level.dimension()!=Level.NETHER) return false;
                    original=Files.readAllBytes(sheet);
                    labels=Files.readAllBytes(pins);
                    var deny=(OpenOption)Class.forName("com.sun.nio.file.ExtendedOpenOption").getField("NOSHARE_READ").get(null);
                    sheetLock=FileChannel.open(sheet,StandardOpenOption.READ,deny);
                    pinLock=FileChannel.open(pins,StandardOpenOption.READ,deny);
                    travel(mc,HOME);
                }
                case 3 -> {
                    if (mc.level.dimension()!=Level.OVERWORLD || mc.player.getBlockX()!=HOME
                            || !MapSurvey.explored(HOME,Z) || age<110) return false;
                    expect(!MapSurvey.explored(260,Z) && !MapSurvey.savePin(0,HOME,Z,0,"blocked"),
                            "unreadable history treated as empty");
                    unlock();
                    expect(Arrays.equals(original,Files.readAllBytes(sheet)) && Arrays.equals(labels,Files.readAllBytes(pins)),
                            "changed while locked");
                }
                case 4 -> {
                    if (!MapSurvey.explored(OLD,Z) || MapSurvey.pins().isEmpty()) return false;
                    expect(MapSurvey.rgb(OLD,Z)==ink && MapSurvey.height(OLD,Z)==height && MapSurvey.pins().equals(
                            List.of(new MapSurvey.Pin(1,OLD,Z,1,"Keep"))),"old data lost after retry");
                    expect(MapSurvey.savePin(0,HOME,Z,2,"New"),"editing not restored");
                    travel(mc,0);
                }
                case 5 -> {
                    if (mc.level.dimension()!=Level.NETHER) return false;
                    travel(mc,HOME);
                }
                case 6 -> {
                    if (mc.level.dimension()!=Level.OVERWORLD || !MapSurvey.explored(OLD,Z)) return false;
                    expect(MapSurvey.pins().equals(List.of(new MapSurvey.Pin(1,OLD,Z,1,"Keep"),
                            new MapSurvey.Pin(2,HOME,Z,2,"New"))),"merged history not preserved");
                    System.out.println("TAS_MAP_LOCK_OK NOSHARE_READ adjacent=true retry=true oldColumn=true pins=2");
                    return true;
                }
            }
            step++;
            age=0;
            return false;
        } catch (Exception failure) {
            unlock();
            throw failure;
        }
    }
}
