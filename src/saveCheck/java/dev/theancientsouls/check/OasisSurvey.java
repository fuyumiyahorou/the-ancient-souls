package dev.theancientsouls.check;

import dev.theancientsouls.world.GreatRangesGenerator;
import dev.theancientsouls.world.Oasis;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Real biome lookup and worldgen, without writing any part of the spring. */
final class OasisSurvey {
    static final String TAG="tas_oasis_test";
    static final boolean MESA=Boolean.getBoolean("tas.badlands");
    static final boolean RANGES=Boolean.getBoolean("tas.ranges");
    private static final List<ChunkPos> candidates=new ArrayList<>();
    private static CompletableFuture<?> task;
    private static int phase,ticks,next;
    static BlockPos spring,shade,bank,water,camp;
    private static String biome;

    static void run(Minecraft mc,Consumer<ServerPlayer> work) {
        var server=mc.getSingleplayerServer();
        var who=mc.player.getUUID();
        task=server.submit(()->work.accept(server.getPlayerList().getPlayer(who)));
    }

    private static boolean dry(net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> b) {
        return MESA ? b.is(Biomes.BADLANDS)||b.is(Biomes.ERODED_BADLANDS)||b.is(Biomes.WOODED_BADLANDS) : b.is(Biomes.DESERT);
    }

    private static void shortlist(ServerPlayer p) {
        var level=p.serverLevel();
        var generator=level.getChunkSource().getGenerator();
        expect((generator instanceof GreatRangesGenerator)==RANGES,"wrong preset");
        p.setGameMode(GameType.SPECTATOR);
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,level.getServer());
        level.setDayTime(6000);
        level.setWeatherParameters(10000,0,false,false);
        var source=generator.getBiomeSource();
        var sampler=level.getChunkSource().randomState().sampler();
        var start=p.chunkPosition();
        for(int r=0;r<=960 && candidates.size()<88;r+=4) {
            for(int dx=-r;dx<=r;dx+=4)for(int dz=-r;dz<=r;dz+=4) {
                if(Math.max(Math.abs(dx),Math.abs(dz))!=r)continue;
                int x0=(start.x+dx)&~3,z0=(start.z+dz)&~3;
                for(int x=x0+1;x<=x0+2;x++)for(int z=z0+1;z<=z0+2;z++) {
                    if(!Oasis.candidate(level.getSeed(),x,z))continue;
                    if(dry(source.getNoiseBiome(x*4+2,18,z*4+2,sampler))) candidates.add(new ChunkPos(x,z));
                }
            }
        }
        candidates.sort(Comparator.comparingDouble(c->c.getMiddleBlockPosition(70).distSqr(p.blockPosition())));
        System.out.println("TAS_OASIS_SEARCH seed="+level.getSeed()+" start="+start+" ranges="+RANGES+" mesa="+MESA+" candidates="+candidates.size());
        expect(!candidates.isEmpty(),"no climate candidates");
    }

    private static BlockPos landing(ServerLevel level, int x, int z) {
        var feet=level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,new BlockPos(x,0,z));
        return VillageSurvey.clear(level,feet)&&level.getFluidState(feet.below()).isEmpty()?feet:null;
    }

    private static void find(ServerPlayer p) {
        var level=p.serverLevel();
        int end=Math.min(next+2,candidates.size());
        while (next<end) {
            var pos=candidates.get(next++);
            var chunk=level.getChunk(pos.x,pos.z);
            var pool=Oasis.locate(chunk);
            if(pool==null||!dry(level.getBiome(pool.above()))) continue;
            biome=level.getBiome(pool.above()).unwrapKey().orElseThrow().location().getPath();
            BlockPos sun=null,tree=null,drink=null;
            int sources=0,leaves=0;
            for(int x=pool.getX()-5;x<=pool.getX()+5;x++)for(int z=pool.getZ()-5;z<=pool.getZ()+5;z++) {
                var base=new BlockPos(x,pool.getY(),z);
                if(level.getBlockState(base).is(Blocks.WATER)&&level.getFluidState(base).isSource())sources++;
                var at=landing(level,x,z);
                if(at==null||Math.abs(at.getY()-pool.getY()-1)>1)continue;
                int top=chunk.getHeight(Heightmap.Types.MOTION_BLOCKING,x,z);
                if(top>at.getY() && chunk.getBlockState(at.atY(top)).is(BlockTags.LEAVES)) {
                    leaves++;
                    if(tree==null||at.distSqr(pool)<tree.distSqr(pool))tree=at;
                }else if(level.canSeeSky(at) && at.getY()<=pool.getY()+2) {
                    for(var d:Direction.Plane.HORIZONTAL) {
                        var target=at.relative(d).atY(pool.getY());
                        if(level.getBlockState(target).is(Blocks.WATER)&&level.getFluidState(target).isSource()
                                &&level.isEmptyBlock(target.above())&&level.isEmptyBlock(at.relative(d.getOpposite()))
                                && (sun==null||at.getY()<sun.getY())) {
                            sun=at;
                            drink=target;
                        }
                    }
                }
            }
            System.out.println("TAS_OASIS_POOL candidate="+next+" pos="+pool+" biome="+biome+" sources="+sources+" canopy="+leaves+" bank="+sun);
            if(tree==null||sun==null)continue;
            expect(sources>5,"small pool");
            shade=tree;bank=sun;water=drink;spring=pool;
            var data=p.getPersistentData();
            data.putLong(TAG,spring.asLong());
            camera(p,false);
            return;
        }
        expect(next<candidates.size(),"no accessible natural spring");
    }

    static void camera(ServerPlayer p,boolean close) {
        var level=p.serverLevel();
        Vec3 center=spring.getCenter().add(0,close?1.05:1.6,0);
        BlockPos log=null;
        for(var at:BlockPos.withinManhattan(spring.above(2),5,2,5)){
            if(level.getBlockState(at).is(BlockTags.LOGS)){log=at.immutable();break;}
        }
        Vec3 dir=log==null?new Vec3(.7,0,.7):new Vec3(spring.getX()-log.getX(),0,spring.getZ()-log.getZ()).normalize();
        Vec3 eye=center.add(dir.yRot(close?-.9f:.62f).scale(close?8.1:12.4)).add(0,close?3.2:7.4,0);
        Vec3 view=center.subtract(eye);
        p.teleportTo(level,eye.x,eye.y-p.getEyeHeight(),eye.z,(float)Math.toDegrees(Math.atan2(-view.x,view.z)),
                (float)Math.toDegrees(Math.atan2(-view.y,view.horizontalDistance())));
    }

    static void photo(Minecraft mc,String shot) {
        var pending=new CompletableFuture<Void>();
        task=pending;
        String name="oasis_"+Long.getLong("tas.seedNumber",77113L)+(RANGES?"_ranges":"")+(MESA?"_mesa":"")+"_"+shot;
        Screenshot.grab(mc.gameDirectory,name+".png",mc.getMainRenderTarget(),message->{
            if(message.getContents() instanceof TranslatableContents t && "screenshot.success".equals(t.getKey()))
                pending.complete(null);
            else pending.completeExceptionally(new IllegalStateException(message.getString()));
        });
    }

    static boolean tick(Minecraft mc,boolean audit) {
        if(task!=null){
            if(!task.isDone())return false;
            task.join();task=null;
        }
        if(mc.screen!=null)return false;
        mc.getToasts().clear();
        mc.gui.getChat().clearMessages(false);
        if(++ticks>1100) throw new IllegalStateException("oasis stage "+phase+" pos="+mc.player.blockPosition());
        if(phase>=5)return OasisWater.tick(mc);
        switch(phase) {
            case 0 -> {
                if(ticks<24)return false;
                mc.options.setCameraType(CameraType.FIRST_PERSON);
                mc.options.fov().set(59);
                mc.getWindow().setWindowed(1280,720);
                mc.options.hideGui=true;
                if(audit){
                    run(mc,OasisWater::audit);
                    phase=4;ticks=0;return false;
                }
                run(mc,OasisSurvey::shortlist);
            }
            case 1 -> {if(spring==null){run(mc,OasisSurvey::find);return false;}}
            case 2 -> {
                if(ticks<58||!mc.level.getBlockState(spring).is(Blocks.WATER))return false;
                photo(mc,"pool");
            }
            case 3 -> run(mc,p->camera(p,true));
            case 4 -> {
                if(ticks<38||!mc.level.getBlockState(spring).is(Blocks.WATER))return false;
                if(audit) {
                    mc.options.hideGui=false;
                    System.out.println("TAS_OASIS_OK reopened=true");
                    return true;
                }
                photo(mc,"shore");
            }
        }
        phase++;ticks=0;
        return false;
    }
}
