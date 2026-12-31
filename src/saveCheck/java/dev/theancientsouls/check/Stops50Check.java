package dev.theancientsouls.check;

import dev.theancientsouls.landmarks.WayfarerRuin;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;

import static dev.theancientsouls.check.SaveCheck.expect;

/** One candidate per server submission. No structure commands, forced placement or altered ground. */
public final class Stops50Check {
    private static final int LIMIT=20;
    private static final boolean DRY=Boolean.getBoolean("tas.fieldAudit");
    private static final List<ChunkPos> candidates=new ArrayList<>();
    private static final TreeMap<String,Integer> stops=new TreeMap<>();
    private static int step,ticks,cursor,stations;
    private static BlockPos cache;
    private static String theme;
    private static CompletableFuture<Void> pending;

    private static void server(Minecraft mc,Consumer<ServerPlayer> action) {
        var host=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        pending=host.submit(()->action.accept(host.getPlayerList().getPlayer(id)));
    }

    private static void scan(ServerPlayer p) {
        var level=p.serverLevel();
        if (candidates.isEmpty()) {
            expect(SaveCheck.WORLD_LABEL.equals(level.getServer().getWorldData().getLevelName())
                    && level.getSeed()==Long.getLong("tas.seedNumber",77113L),"foreign stops world");
            p.setGameMode(GameType.SPECTATOR);
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,level.getServer());
            level.setDayTime(5200);
            level.setWeatherParameters(6000,0,false,false);
            // A separate arid transect, anchored on the seed 77113 desert in dens-0.26.0.csv.
            var spawn=DRY ? new ChunkPos(-35,-9).getMiddleBlockPosition(70) : level.getSharedSpawnPos();
            var start=new ChunkPos(spawn);
            for (int x=start.x-20;x<=start.x+20;x++) for (int z=start.z-20;z<=start.z+20;z++)
                if (WayfarerRuin.candidate(level.getSeed(),x,z)) candidates.add(new ChunkPos(x,z));
            candidates.sort(Comparator.comparingDouble(c->c.getMiddleBlockPosition(spawn.getY()).distSqr(spawn)));
            expect(candidates.size()>=LIMIT,"candidate envelope too small");
        }
        var cp=candidates.get(cursor++);
        var chunk=level.getChunk(cp.x,cp.z);
        int sites=0;
        for (var pos:Set.copyOf(chunk.getBlockEntitiesPos())) {
            if (!(chunk.getBlockEntity(pos) instanceof BarrelBlockEntity barrel)) continue;
            String name=barrel.getPersistentData().getString("the_ancient_souls:wayfarer_stop");
            if (WayfarerRuin.isCache(barrel)) {
                expect(name.isEmpty(),"stop counted as station");
                stations++;
                sites++;
            }
            if (name.isEmpty()) continue;
            sites++;
            expect(Set.of("camp","bark","dig").contains(name) && barrel.getLootTable()!=null
                    && barrel.getLootTable().location().getPath().equals("chests/wayfarer_stop_"+name)
                    && barrel.hasCustomName(),"invalid stop barrel "+pos);
            stops.merge(name,1,Integer::sum);
            System.out.println("TAS_STOP50_SITE "+name+" "+pos.toShortString()+" "+level.getBiome(pos).unwrapKey().orElseThrow().location());
            String preferred=DRY?"dig":"camp";
            if (cache==null || !theme.equals(preferred) && name.equals(preferred)) {
                cache=pos.immutable();
                theme=name;
            }
        }
        expect(sites<=1,"shared main and small footprint "+cp);
        if (cursor<LIMIT) return;
        System.out.println("TAS_STOP50_COUNT seed="+level.getSeed()+" candidates="+cursor+" main="+stations+" stops="
                +stops.values().stream().mapToInt(Integer::intValue).sum()+" types="+stops);
        expect(cache!=null,"no natural stop in fixed sample");
        if (DRY) expect("dig".equals(theme),"no test pit in desert transect");
        p.teleportTo(level,cache.getX()+1.35,cache.getY()+2.5,cache.getZ()+4.35,163,50);
    }

    private static void open(ServerPlayer p) {
        var level=p.serverLevel();
        var barrel=(BarrelBlockEntity)level.getBlockEntity(cache);
        expect(barrel!=null && !WayfarerRuin.isCache(barrel) && barrel.getLootTable()!=null,"cache changed");
        p.teleportTo(level,cache.getX()+.5,cache.getY(),cache.getZ()+2.5,180,25);
        p.setGameMode(GameType.SURVIVAL);
        expect(p.openMenu(barrel).isPresent() && p.containerMenu instanceof ChestMenu,"first opening");
        int items=0;
        for (int i=0;i<barrel.getContainerSize();i++) {
            int count=barrel.getItem(i).getCount();
            if (count==0) continue;
            items+=count;
            expect(!p.containerMenu.quickMoveStack(p,i).isEmpty(),"cannot withdraw");
        }
        expect(items>=2 && items<=3 && barrel.isEmpty() && barrel.getLootTable()==null,"unexpected loot "+items);
        p.closeContainer();
        expect(p.openMenu(barrel).isPresent() && barrel.isEmpty() && !WayfarerRuin.isCache(barrel),"loot refilled");
        p.closeContainer();
        System.out.println("TAS_STOP50_OK cache="+cache.toShortString()+" theme="+theme+" items="+items+" reopened=empty");
    }

    public static boolean tick(Minecraft mc) {
        if (pending!=null) {
            if (!pending.isDone()) return false;
            pending.join();
            pending=null;
        }
        expect(++ticks<1200,"stops50 timeout "+step);
        if (mc.getOverlay()!=null || mc.screen!=null || mc.player.tickCount<20) return false;
        if (step==0) {
            if (cursor<LIMIT) {
                server(mc,Stops50Check::scan);
                return false;
            }
            mc.options.hideGui=true;
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.options.fov().set(59);
            mc.getWindow().setWindowed(960,540);
            mc.resizeDisplay();
            step++;
            ticks=0;
        } else if (step==1) {
            if (ticks<65 || !mc.level.getBlockState(cache).is(Blocks.BARREL) || mc.player.distanceToSqr(cache.getCenter())>40) return false;
            var done=new CompletableFuture<Void>();
            pending=done;
            Screenshot.grab(mc.gameDirectory,"stop50_"+theme+".png",mc.getMainRenderTarget(),message->{
                if (message.getContents() instanceof TranslatableContents t && t.getKey().equals("screenshot.success"))
                    done.complete(null);
                else done.completeExceptionally(new IllegalStateException(message.getString()));
            });
            step++;
        } else if (step==2) {
            server(mc,Stops50Check::open);
            step++;
        } else return true;
        return false;
    }
}
