package dev.theancientsouls.clientmap;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.theancientsouls.abyss.AbyssSite;
import dev.theancientsouls.abyss.gate.AbyssGates;
import net.minecraft.core.BlockPos;
import dev.theancientsouls.core.PlayerState;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.GameShuttingDownEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.clientmap.SurveyTile.*;

/** Client-thread owner of the current player's active atlas. A viewport never samples the world. */
@EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
public final class MapSurvey {
    public record Pin(int id,int x,int z,int icon,String name) {}
    public record Stats(long tick,long nanos,long samples,long uploads,long releases,
                        int chunks,int columns,int regions,int textures,int pending,int dirty) {}
    private record Offset(int x,int z) {}
    private static final int RADIUS=72;
    private static final List<Offset> ORDER=order();
    private static long tick,nanos,samples;
    static long uploads,releases;
    private static int chunks,columns,dirty;
    private static boolean sampling=true;
    private static MapSurvey live;

    private final ClientLevel level;
    private final BlockPos site;
    private final UUID identity,owner;
    private final SurveyTerrain terrain;
    private final SurveyCache cache;
    // At most one entry per offset in the current 11×11 search. No chunk objects are retained.
    private final LongOpenHashSet missing=new LongOpenHashSet();
    private final LongLinkedOpenHashSet arrived=new LongLinkedOpenHashSet();
    private int cx=Integer.MIN_VALUE,cz,cursor,remaining;
    private int lastX=Integer.MIN_VALUE,lastZ;

    private static List<Offset> order() {
        var result=new ArrayList<Offset>();
        for (int x=-5;x<=5;x++) for (int z=-5;z<=5;z++) result.add(new Offset(x,z));
        result.sort(Comparator.comparingInt(d->d.x*d.x+d.z*d.z));
        return List.copyOf(result);
    }

    private MapSurvey(Minecraft mc,UUID id,String source) {
        level=mc.level;
        identity=id;
        owner=mc.player.getUUID();
        site=level.dimension()==AbyssGates.ABYSS ? AbyssSite.center(mc.player.blockPosition()) : null;
        terrain=site==null ? new SurveyTerrain(level) : null;
        String location=level.dimension().location().toString();
        if (site!=null) location+="|"+site.getX()+"|"+site.getZ();
        cache=new SurveyCache(new SurveyFiles(mc.gameDirectory.toPath(),source+"|"+id+"|"+owner,
                location),site!=null);
    }

    private boolean sameSite(BlockPos pos) { return site==null || AbyssSite.same(site,pos); }

    public static Stats stats() {
        var cache=live==null ? null : live.cache;
        return new Stats(tick,nanos,samples,uploads,releases,chunks,columns,
                cache==null?0:cache.regions(),cache==null?0:cache.textures(),cache==null?0:cache.pending(),dirty);
    }

    public static void samplingForTest(boolean enabled) {
        if (System.getProperty("tas.saveCheck","").isBlank()) throw new IllegalStateException("Isolated fixture only");
        sampling=enabled;
    }

    public static boolean ready() {
        var mc=Minecraft.getInstance();
        return live!=null && mc.level==live.level && mc.player!=null && mc.player.level()==mc.level
                && mc.player.isAlive() && !mc.player.isSpectator() && mc.getCameraEntity()==mc.player
                && live.owner.equals(mc.player.getUUID()) && live.sameSite(mc.player.blockPosition()) && live.cache.ready();
    }

    private static void clear() {
        var previous=live;
        live=null;
        if (previous!=null) previous.cache.close();
    }

    @SubscribeEvent public static void leave(ClientPlayerNetworkEvent.LoggingOut event) { clear(); }
    @SubscribeEvent public static void shutdown(GameShuttingDownEvent event) { clear(); }

    @SubscribeEvent public static void arrived(ChunkEvent.Load event) {
        // The client may receive the centre last after a portal. Revisit exactly the misses
        // without starting a new sweep or reading any blocks on the packet event.
        if (!(event.getLevel() instanceof ClientLevel level) || !Minecraft.getInstance().isSameThread()
                || live==null || live.level!=level || live.site!=null) return;
        var pos=event.getChunk().getPos();
        long address=key(pos.x,pos.z);
        if (live.missing.remove(address)) live.arrived.add(address);
    }

    @SubscribeEvent public static void step(ClientTickEvent.Post event) {
        tick++;
        chunks=columns=dirty=0;
        nanos=0;
        var mc=Minecraft.getInstance();
        var player=mc.player;
        var level=mc.level;
        if (level==null || player==null || player.level()!=level || mc.getConnection()==null) {
            clear();
            return;
        }
        var identity=PlayerState.mapWorld(player);
        if (live!=null && (live.level!=level || !live.identity.equals(identity)
                || !live.owner.equals(player.getUUID()) || !live.sameSite(player.blockPosition()))) clear();
        if (identity==null || level.dimension()!=Level.OVERWORLD && level.dimension()!=Level.END
                && level.dimension()!=Level.NETHER && level.dimension()!=AbyssGates.ABYSS) return;
        if (live==null) {
            String source;
            var integrated=mc.getSingleplayerServer();
            if (integrated!=null) {
                var path=integrated.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
                if (path.getFileName()==null) return;
                source="local:"+path.getFileName();
            } else {
                var server=mc.getCurrentServer();
                if (server==null || server.ip==null || server.ip.isBlank()) return;
                source="remote:"+server.ip.strip().toLowerCase(Locale.ROOT);
            }
            live=new MapSurvey(mc,identity,source);
        }
        live.cache.tick(tick);
        if (live.site!=null || !sampling || !player.isAlive() || player.isSpectator() || mc.getCameraEntity()!=player
                || mc.isPaused() || !live.cache.ready()) return;
        long start=System.nanoTime();
        live.scan(player.getX(),player.getZ());
        nanos=System.nanoTime()-start;
    }

    private void scan(double px,double pz) {
        int bx=(int)Math.floor(px), bz=(int)Math.floor(pz);
        if (!inBounds(bx,bz)) return;
        if (cx!=bx>>4 || cz!=bz>>4) {
            if (Math.abs((long)cx-(bx>>4))>1 || Math.abs((long)cz-(bz>>4))>1) cursor=0;
            missing.clear();
            arrived.clear();
            cx=bx>>4;
            cz=bz>>4;
        }
        if (lastX!=bx || lastZ!=bz) {
            remaining=ORDER.size();
            lastX=bx;
            lastZ=bz;
        }
        // Continuous movement: at most two nearby chunks. At rest poll slowly for edits.
        boolean idle=remaining==0 && arrived.isEmpty();
        if (idle && tick%4!=0) return;
        int budget=idle ? 1 : 2;
        for (int attempt=0;attempt<ORDER.size() && chunks<budget;attempt++) {
            var offset=ORDER.get(cursor);
            boolean retry=!arrived.isEmpty();
            long address=retry ? arrived.firstLong() : key(cx+offset.x,cz+offset.z);
            int x=(int)(address>>32)<<4, z=(int)address<<4;
            double dx=Math.max(0,Math.abs(px-x-8)-7.5), dz=Math.max(0,Math.abs(pz-z-8)-7.5);
            if (x<LIMIT && z<LIMIT && x+15>=-LIMIT && z+15>=-LIMIT && dx*dx+dz*dz<=RADIUS*RADIUS) {
                var tile=cache.request(x>>8,z>>8,true);
                if (tile==null) {
                    if (!cache.delayed(x>>8,z>>8)) break;
                    if (retry) arrived.removeFirstLong();
                    else cursor=(cursor+1)%ORDER.size();
                    continue;
                }
                chunks++;
                var chunk=level.getChunkSource().getChunkNow(x>>4,z>>4);
                if (chunk==null) missing.add(address);
                else if (level.dimension()==Level.NETHER || chunk.hasPrimedHeightmap(Heightmap.Types.WORLD_SURFACE)) {
                    int changes=0;
                    for (int wz=z;wz<z+16;wz++) {
                        double sz=wz+.5-pz;
                        for (int wx=x;wx<x+16;wx++) {
                            double sx=wx+.5-px;
                            if (sx*sx+sz*sz>RADIUS*RADIUS || !inBounds(wx,wz)) continue;
                            columns++;
                            if (terrain.sample(chunk,tile,wx,wz)) changes++;
                        }
                    }
                    if (changes>0) {
                        dirty++;
                        cache.dirty(x-FADE,z-FADE,x+16+FADE,z+16+FADE);
                    }
                }
            }
            if (retry) arrived.removeFirstLong();
            else {
                cursor=(cursor+1)%ORDER.size();
                if (remaining>0) remaining--;
            }
        }
        samples+=columns;
    }

    public static List<Pin> pins() { return ready() ? live.cache.pins() : List.of(); }
    // Personal ink and grave markers need no explored terrain inside the current arena.
    static boolean canMark(int x,int z) {
        return ready() && inBounds(x,z) && (live.site==null ? known(x,z)
                : live.sameSite(new BlockPos(x,live.site.getY(),z)));
    }
    public static boolean savePin(int id,int x,int z,int icon,String name) {
        return name!=null && canMark(x,z)
                && live.cache.edit(id,new Pin(id==0?1:id,x,z,icon,name.strip()));
    }
    public static boolean removePin(int id) { return id>0 && ready() && live.cache.edit(id,null); }

    static boolean known(int x,int z) {
        var tile=live.cache.get(x,z);
        return tile!=null && tile.known.get(index(x,z));
    }

    static int elevation(int x,int z,int fallback) {
        var tile=live.cache.get(x,z);
        int i=index(x,z);
        return tile==null || !tile.known.get(i) || tile.height[i]==VOID ? fallback : tile.height[i];
    }

    public static boolean explored(int x,int z) { return ready() && known(x,z); }
    public static int height(int x,int z) { return ready() ? elevation(x,z,Integer.MIN_VALUE) : Integer.MIN_VALUE; }

    public static int rgb(int x,int z) {
        if (!ready()) return 0;
        var tile=live.cache.get(x,z);
        return tile==null ? 0 : SurveyInk.RGB[tile.ink[index(x,z)]&255];
    }

    public static boolean visible(int x,int z) {
        if (!explored(x,z) || (rgb(x,z)==1 && !SurveyRaster.star(x,z))) return false;
        for (int d=1;d<=FADE;d++) {
            if (show(x,z,d)) return true;
            for (int dx=-d;dx<=d;dx++) {
                int dz=d-Math.abs(dx);
                if (!known(x+dx,z-dz) || !known(x+dx,z+dz)) return false;
            }
        }
        return true;
    }

    public static void draw(GuiGraphics g,int x,int y,int w,int h,int centerX,int centerZ,int zoom) {
        var level=Minecraft.getInstance().level;
        if (level!=null && level.dimension()==AbyssGates.ABYSS) {
            g.fill(x,y,x+w,y+h,0xff000000);
            return;
        }
        if (!ready() || w<=0 || h<=0 || !inBounds(centerX,centerZ) || (zoom!=1 && zoom!=2 && zoom!=4)) return;
        int left=centerX-Math.ceilDiv(w/2,zoom), top=centerZ-Math.ceilDiv(h/2,zoom);
        int lastX=centerX+(w-1-w/2)/zoom, lastZ=centerZ+(h-1-h/2)/zoom;
        g.enableScissor(x,y,x+w,y+h);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        try {
            for (int rz=top>>8;rz<=(lastZ>>8);rz++) for (int rx=left>>8;rx<=(lastX>>8);rx++) {
                live.cache.draw(g,rx,rz,x+w/2+((rx<<8)-centerX)*zoom,y+h/2+((rz<<8)-centerZ)*zoom,zoom);
            }
        } finally {
            RenderSystem.disableBlend();
            g.disableScissor();
        }
    }
}
