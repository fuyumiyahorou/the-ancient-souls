package dev.theancientsouls.check;

import dev.theancientsouls.travel.Travel;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.StructureTags;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Survey only. Generate actual vanilla villages in a disposable seeded world, without placing any stones. */
final class VillageSurvey {
    private static final boolean SAMPLE = Boolean.getBoolean("tas.villageSample");
    private static final int[][] OFFSETS = {{0,0},{2304,0},{0,-2304},{-2304,0},{0,2304}};
    private static final Set<ChunkPos> seen = new HashSet<>();
    private static CompletableFuture<?> pending;
    private static BlockPos origin, center, stone;
    private static int phase, ticks, index, found, usable;
    private static String village;
    private static boolean ready;

    private static void run(Minecraft mc, Consumer<ServerPlayer> action) {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        pending = server.submit(() -> action.accept(server.getPlayerList().getPlayer(id)));
    }

    private static void visit(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        if (origin == null) {
            p.setGameMode(GameType.SPECTATOR);
            origin = p.blockPosition();
            level.setDayTime(3000);
            level.setWeatherParameters(6000, 0, false, false);
        }
        int[] offset = OFFSETS[index];
        var target = level.findNearestMapStructure(StructureTags.VILLAGE, origin.offset(offset[0],0,offset[1]), 12, false);
        expect(target != null, "no nearby village");
        var chunk = level.getChunkAt(target);
        expect(seen.add(chunk.getPos()), "duplicate survey chunk " + chunk.getPos());
        var structures = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        var start = chunk.getAllStarts().entrySet().stream().filter(e -> e.getValue().isValid()
                && structures.getKey(e.getKey()).getPath().startsWith("village_")).findFirst().orElseThrow();
        village = structures.getKey(start.getKey()).getPath();
        center = chunk.getPos().getMiddleBlockPosition(start.getValue().getPieces().getFirst().getBoundingBox().getCenter().getY());
        p.teleportTo(level,center.getX()+.5, center.getY()+16, center.getZ()+.5, 180, 50);
        stone = null;
        ready = false;
        System.out.println("TAS_CHECK_VILLAGE_START " + village + " chunk=" + chunk.getPos() + " center=" + center);
    }

    static boolean clear(ServerLevel level, BlockPos feet) {
        return level.getBlockState(feet.below()).isFaceSturdy(level,feet.below(), Direction.UP)
                && level.isEmptyBlock(feet) && level.isEmptyBlock(feet.above());
    }

    static ArrayList<BlockPos> stones(ServerLevel level, BlockPos center) {
        var result = new ArrayList<BlockPos>();
        ChunkPos cp = new ChunkPos(center);
        for (BlockPos p : BlockPos.betweenClosed(cp.getMinBlockX(), Math.max(center.getY()-36,level.getMinBuildHeight()), cp.getMinBlockZ(),
                cp.getMaxBlockX(), Math.min(center.getY()+36,level.getMaxBuildHeight()-1),cp.getMaxBlockZ()))
            if (level.getBlockState(p).is(Travel.WAYSTONE.get())) result.add(p.immutable());
        return result;
    }

    private static void inspect(ServerPlayer p) {
        var level=p.serverLevel();
        var list = stones(level,center);
        var villagers=level.getEntitiesOfClass(Villager.class,new AABB(center).inflate(80));
        if (villagers.isEmpty() && ticks < 140) return;
        ready = true;
        boolean sky = false, landing = false;
        if (!list.isEmpty()) {
            found++;
            stone = list.getFirst();
            expect(list.size()==1 && stone.equals(dev.theancientsouls.travel.VillageWaystones.locate(level.getChunkAt(stone))),"post registry " + list);
            sky = level.canSeeSky(stone.above());
            for (var d : Direction.Plane.HORIZONTAL) if (clear(level,stone.relative(d))) landing=true;
            if (landing && sky) usable++;
        }
        System.out.println("TAS_CHECK_VILLAGE_POST seed="+level.getSeed()+" type="+village+" center="+center+" stone="+stone
                +" count="+list.size()+" floor="+(stone==null?"none":level.getBlockState(stone.below()).getBlock())
                +" sky="+sky+" landing="+landing+" villagers="+villagers.size());
        if (stone == null) return;
        // Aim a camera from the least obstructed side. Keep all existing terrain and buildings intact.
        Vec3 aim=stone.getCenter().add(0,.6,0);
        double best=Double.NEGATIVE_INFINITY;
        Vec3 from=Vec3.ZERO;
        for (int i=0;i<16;i++) for (int height : new int[]{2,4,6}) {
            var eye=aim.add(6*Math.cos(i*Math.PI/8), height, 6*Math.sin(i*Math.PI/8));
            double score = -height*.35;
            for (int j=1;j<=20;j++) {
                var check=BlockPos.containing(aim.lerp(eye,j/20.0));
                if (!level.isEmptyBlock(check)) score-=2;
            }
            for (int j=0;j<=8;j++){
                var bg=BlockPos.containing(aim.lerp(eye,-.15*j));
                if (level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,bg.getX(),bg.getZ())>stone.getY()+1) score+=.31;
            }
            if (score>best) { best=score; from=eye; }
        }
        Vec3 v=aim.subtract(from);
        p.teleportTo(level,from.x,from.y-p.getEyeHeight(),from.z,
                (float)Math.toDegrees(Math.atan2(-v.x,v.z)), (float)Math.toDegrees(Math.atan2(-v.y,v.horizontalDistance())));
    }

    static CompletableFuture<Void> capture(Minecraft mc,String name) {
        var result=new CompletableFuture<Void>();
        Screenshot.grab(mc.gameDirectory,"village_"+name+".png",mc.getMainRenderTarget(),message -> {
            if (message.getContents() instanceof TranslatableContents t && "screenshot.success".equals(t.getKey()))
                result.complete(null);
            else result.completeExceptionally(new IllegalStateException(message.getString()));
        });
        return result;
    }

    static boolean tick(Minecraft mc,boolean audit) {
        if (audit || phase==4) return VillageRoute.tick(mc, audit, stone);
        if (pending!=null) {
            if (!pending.isDone()) return false;
            pending.join(); pending=null;
        }
        expect(++ticks < 900,"village timeout "+phase);
        mc.getToasts().clear();
        switch(phase) {
            case 0 -> {
                if (ticks<22 || mc.screen!=null) return false;
                mc.options.setCameraType(CameraType.FIRST_PERSON);
                mc.options.fov().set(58);
                mc.getWindow().setWindowed(1280,720);
                mc.options.hideGui=true;
                run(mc,VillageSurvey::visit);
            }
            case 1 -> {
                if (ticks<42) return false;
                if (!ready) { run(mc,VillageSurvey::inspect); return false; }
            }
            case 2 -> {
                if(stone!=null) {
                    if(ticks<28 || !mc.level.getBlockState(stone).is(Travel.WAYSTONE.get())) return false;
                    pending=capture(mc,Long.getLong("tas.seedNumber",77113L)+"_"+index);
                }
            }
            case 3 -> {
                if (!SAMPLE && stone!=null) {
                    mc.options.hideGui=false;
                    phase=4;
                    return false;
                }
                // Do not end a temporary world immediately after five long-distance jumps.
                // Give pending lighting, generation and unload work time to drain.
                if (SAMPLE && !Boolean.getBoolean("tas.rapidSurvey") && ticks < (index + 1 == OFFSETS.length ? 165 : 35)) return false;
                if (++index<OFFSETS.length) {
                    run(mc,VillageSurvey::visit);
                    phase=1; ticks=0;
                    return false;
                }
                mc.options.hideGui=false;
                System.out.println("TAS_CHECK_VILLAGE_SAMPLE seed="+Long.getLong("tas.seedNumber",77113L)+" starts="+index+" found="+found+" sky_safe="+usable);
                expect(SAMPLE && found>0 && usable==found,"no usable village sample");
                return true;
            }
        }
        phase++; ticks=0;
        return false;
    }
}
