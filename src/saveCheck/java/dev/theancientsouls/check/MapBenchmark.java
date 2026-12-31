package dev.theancientsouls.check;

import dev.theancientsouls.clientmap.MapSurvey;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.common.NeoForge;
import static dev.theancientsouls.check.SaveCheck.expect;

/** One real-key warm-up and four ABBA sprints down the same lane in an isolated hidden client.
 * Both conditions draw the same fixed-size live map. Only actual terrain sampling is toggled. */
final class MapBenchmark {
    private static final int Y=270, WINDOW=80;
    private static final boolean[] ENABLED={true,false,true,true,false};
    private static final long[] FRAMES=new long[16384], TICKS=new long[WINDOW], ACTIVE=new long[WINDOW], DIRTY=new long[WINDOW];
    private static CompletableFuture<Void> pending;
    private static int phase,wait,pass,n,active,attempts,dirty,changed,columns,sprint;
    private static long previous,lastTick,startUploads,releases;
    private static int expectedRelease;
    private static double distance;
    private static boolean draw;

    private static void submit(Minecraft mc,Consumer<ServerPlayer> task) {
        var server=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        pending=server.submit(()->task.accept(server.getPlayerList().getPlayer(id)));
    }

    private static void reset(ServerPlayer player) {
        player.teleportTo(player.getServer().overworld(),8.5,Y,8.5,0f,14f);
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
    }

    private static void frame(RenderFrameEvent.Pre event) {
        if (previous==0) return;
        long now=System.nanoTime();
        if (n<FRAMES.length) FRAMES[n++]=now-previous;
        previous=now;
    }

    private static void overlay(RenderGuiEvent.Post event) {
        if (!draw || !MapSurvey.ready()) return;
        var mc=Minecraft.getInstance();
        MapSurvey.draw(event.getGuiGraphics(),5,5,92,76,mc.player.getBlockX(),mc.player.getBlockZ(),1);
    }

    private static long percentile(long[] data,int count,int p) {
        return count==0?0:data[(p*count+99)/100-1];
    }

    private static void report(Minecraft mc,MapSurvey.Stats sample) {
        previous=0;
        var p=mc.player;
        double travelled=p.getZ()-8.5;
        expect(Math.abs(p.getX()-8.5)<.1 && Math.abs(p.getY()-Y)<.1 && travelled>18 && travelled<29
                && sprint>=WINDOW-4,"sprint drift "+p.position()+" sprint="+sprint);
        expect(n>2 && n<FRAMES.length,"bad benchmark frame count "+n);
        if (pass==0) distance=travelled;
        else expect(Math.abs(distance-travelled)<.5,"unequal sprint lengths "+distance+" / "+travelled);
        expect(ENABLED[pass] ? columns>0 && active>0 : columns==0 && attempts==0,"wrong sampling state");
        Arrays.sort(FRAMES,0,n);
        Arrays.sort(TICKS);
        Arrays.sort(ACTIVE,0,active);
        Arrays.sort(DIRTY,0,changed);
        if (pass>0 && ENABLED[pass]) expect(changed>0,"no changed terrain sampled");
        System.out.printf(Locale.ROOT,
                "TAS_MAP_RUN pass=%d warmup=%b sampling=%b view=%d sim=%d size=%dx%d distance=%.3f sprint=%d ticks=%d frames=%d frame_ms=%.4f/%.4f tick_ns=%d/%d active_ns=%d/%d active=%d attempts=%d dirty=%d columns=%d uploads=%d textures=%d regions=%d dirtyTicks=%d dirty_ns=%d/%d%n",
                pass,pass==0,ENABLED[pass],mc.options.renderDistance().get(),mc.options.simulationDistance().get(),
                mc.getWindow().getWidth(),mc.getWindow().getHeight(),travelled,sprint,WINDOW,n,
                percentile(FRAMES,n,50)/1e6,percentile(FRAMES,n,95)/1e6,
                percentile(TICKS,WINDOW,50),percentile(TICKS,WINDOW,95),percentile(ACTIVE,active,50),
                percentile(ACTIVE,active,95),active,attempts,dirty,columns,sample.uploads()-startUploads,
                sample.textures(),sample.regions(),changed,percentile(DIRTY,changed,50),percentile(DIRTY,changed,95));
    }

    static boolean tick(Minecraft mc) {
        if (pending!=null) {
            if (!pending.isDone()) return false;
            pending.join();
            pending=null;
        }
        var sample=MapSurvey.stats();
        expect(sample.chunks()<=2 && sample.columns()<=512 && sample.dirty()<=sample.chunks(),"cartography budget");
        var p=mc.player;
        switch (phase) {
            case 0 -> {
                if (p.tickCount<30 || mc.screen!=null || !MapSurvey.ready()) return false;
                NeoForge.EVENT_BUS.addListener(MapBenchmark::frame);
                NeoForge.EVENT_BUS.addListener(MapBenchmark::overlay);
                mc.options.enableVsync().set(false);
                mc.options.framerateLimit().set(260);
                mc.options.toggleSprint().set(false);
                mc.getToasts().clear();
                mc.gui.getChat().clearMessages(false);
                submit(mc,player->{
                    var level=player.serverLevel();
                    expect(level.getSeed()==Long.getLong("tas.seedNumber",77113L),"unexpected benchmark seed");
                    player.setGameMode(GameType.CREATIVE);
                    for (int x=7;x<=9;x++) for (int z=4;z<44;z++) {
                        level.setBlockAndUpdate(new BlockPos(x,Y-1,z),Blocks.STONE.defaultBlockState());
                        for (int y=Y;y<Y+3;y++) level.setBlockAndUpdate(new BlockPos(x,y,z),Blocks.AIR.defaultBlockState());
                    }
                    reset(player);
                });
                phase=1;
            }
            case 1 -> {
                if (mc.screen!=null || !p.isCreative() || !p.onGround() || Math.abs(p.getZ()-8.5)>.1
                        || Math.abs(p.getY()-Y)>.1 || !MapSurvey.ready()) return false;
                draw=true;
                if (++wait<(pass==0?100:24)) return false;
                expect(mc.options.renderDistance().get()==5 && mc.options.simulationDistance().get()==5,"benchmark view");
                n=wait=active=attempts=dirty=changed=columns=sprint=0;
                MapSurvey.samplingForTest(ENABLED[pass]);
                mc.options.keyUp.setDown(true);
                mc.options.keySprint.setDown(true);
                p.setSprinting(true);
                lastTick=sample.tick();
                startUploads=sample.uploads();
                previous=System.nanoTime();
                phase=2;
            }
            case 2 -> {
                expect(sample.tick()==lastTick+1,"missed survey tick");
                lastTick=sample.tick();
                if (p.isSprinting()) sprint++;
                TICKS[wait]=sample.nanos();
                if (sample.columns()>0) ACTIVE[active++]=sample.nanos();
                if (sample.dirty()>0) DIRTY[changed++]=sample.nanos();
                attempts+=sample.chunks();
                dirty+=sample.dirty();
                columns+=sample.columns();
                if (++wait<WINDOW) return false;
                mc.options.keyUp.setDown(false);
                mc.options.keySprint.setDown(false);
                p.setSprinting(false);
                report(mc,sample);
                wait=0;
                phase=3;
            }
            case 3 -> {
                if (++wait<10) return false;
                wait=0;
                if (++pass<ENABLED.length) {
                    // Pair 1 uses sandstone for A and B, pair 2 uses stone for B and A.
                    // Geometry, friction and route stay identical. Keep these edits outside timing.
                    MapSurvey.samplingForTest(false);
                    int pair=(pass-1)/2;
                    submit(mc,player->{
                        var floor=(pair==0?Blocks.SANDSTONE:Blocks.STONE).defaultBlockState();
                        for (int z=4;z<44;z++) {
                            for (int x=7;x<=9;x++) player.serverLevel().setBlockAndUpdate(new BlockPos(x,Y-1,z),floor);
                            // A small side marker guarantees a real altitude delta even above the snow line.
                            if ((z&15)==8) player.serverLevel().setBlockAndUpdate(new BlockPos(6,Y,z),
                                    pair==0?floor:Blocks.AIR.defaultBlockState());
                        }
                        reset(player);
                    });
                    phase=1;
                } else {
                    MapSurvey.samplingForTest(true);
                    expect(sample.textures()>0 && sample.uploads()>0,"missing GPU map");
                    releases=sample.releases();
                    expectedRelease=sample.textures();
                    draw=false;
                    submit(mc,player->player.teleportTo(player.getServer().getLevel(Level.NETHER),8.5,130,8.5,0,0));
                    phase=4;
                }
            }
            case 4 -> {
                if (mc.level.dimension()!=Level.NETHER || !MapSurvey.ready() || mc.screen!=null) return false;
                expect(MapSurvey.stats().releases()-releases>=expectedRelease && sample.textures()==0,"retained overworld textures");
                System.out.println("TAS_MAP_CROSS released="+(sample.releases()-releases)+" remaining="+sample.textures());
                submit(mc,MapBenchmark::reset);
                phase=5;
            }
            case 5 -> {
                if (mc.level.dimension()!=Level.OVERWORLD || !MapSurvey.ready() || mc.screen!=null) return false;
                draw=true;
                if (sample.textures()==0 || !MapSurvey.explored(8,8)) return false;
                releases=sample.releases();
                expectedRelease=sample.textures();
                draw=false;
                return true;
            }
        }
        return false;
    }

    static void disconnected() {
        var stats=MapSurvey.stats();
        expect(expectedRelease>0 && stats.releases()-releases>=expectedRelease && stats.textures()==0
                && stats.pending()==0 && stats.regions()==0 && !MapSurvey.ready(),"retained map after disconnect "+stats);
        System.out.println("TAS_MAP_RELEASE released="+(stats.releases()-releases)+" "+stats);
    }
}
