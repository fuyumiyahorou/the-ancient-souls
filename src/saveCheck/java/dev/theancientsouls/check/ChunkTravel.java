package dev.theancientsouls.check;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.world.GreatRangesGenerator;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkEvent;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Rapid travel through overlapping generation areas. Test worlds only. */
@EventBusSubscriber(modid = "tas_save_check", value = Dist.CLIENT)
public final class ChunkTravel {
    private static final int[] ORDER = {0,1,2,0,3,4,2,5,3,1,5,4,0,2,4,1,3,5};
    private static final int[] REVERSE = {5,4,3,2,1,0};
    private static final AtomicInteger unloaded = new AtomicInteger();
    private static volatile boolean running;
    private static int next, ticks, seen, visits, disk, food;
    private static BlockPos current;
    private static CompletableFuture<Void> pending;
    private static long started;

    private static BlockPos camp(int i) {
        int z = i / 2;
        return new BlockPos((z-1)*2336 + (i%2)*144 + 8, 306, (z==1 ? 2496 : -2048) + 8);
    }

    @SubscribeEvent
    public static void unload(ChunkEvent.Unload event) {
        if (running && event.getLevel() instanceof ServerLevel && event.getChunk() instanceof net.minecraft.world.level.chunk.LevelChunk)
            unloaded.incrementAndGet();
    }

    private static void step(ServerPlayer p, boolean audit, int i) {
        var level = p.serverLevel();
        if (visits==0) {
            expect((level.getChunkSource().getGenerator() instanceof GreatRangesGenerator)==Boolean.getBoolean("tas.ranges"), "generator");
            if (!audit) {
                p.setGameMode(GameType.SPECTATOR);
                p.getInventory().setItem(2,new ItemStack(Items.BREAD,13));
                PlayerState.setSouls(p,157);
                PlayerState.setSkill(p,"attack",6);
            } else expect(p.blockPosition().equals(camp(5).above(2)), "traveller position lost");
            running=true;
        }
        expect(PlayerState.souls(p)==157 && PlayerState.skill(p,"attack")==6
                && p.getInventory().countItem(Items.BREAD)==13,"traveller data changed");
        var pos = camp(i);
        var chunk = new ChunkPos(pos);
        boolean seenBefore = (seen & (1<<i))!=0;
        boolean absent = level.getChunkSource().getChunkNow(chunk.x,chunk.z)==null;
        long start = System.nanoTime();
        p.teleportTo(level,pos.getX()+.5,pos.getY()+2,pos.getZ()+.5,0,56);
        var here = level.getChunkAt(pos);
        long elapsed=(System.nanoTime()-start)/1_000_000;
        if (!audit && !seenBefore) {
            expect(level.isEmptyBlock(pos),"occupied camp");
            expect(level.setBlockAndUpdate(pos,Blocks.BARREL.defaultBlockState()), "place camp");
        }
        expect(here.getBlockEntity(pos) instanceof BarrelBlockEntity,"missing camp "+i);
        var barrel=(BarrelBlockEntity)here.getBlockEntity(pos);
        if (!audit && !seenBefore) barrel.setItem(i,new ItemStack(Items.APPLE,i+1));
        int count = 0;
        for (int slot=0;slot<barrel.getContainerSize();slot++) {
            var stack=barrel.getItem(slot);
            if (stack.isEmpty()) continue;
            expect(slot==i && stack.is(Items.APPLE), "wrong slot or item");
            count+=stack.getCount();
        }
        expect(count==i+1,"lost or duplicated cargo");
        if (!seenBefore) food+=count;
        if ((audit||seenBefore)&&absent) disk++;
        seen |= 1<<i;
        visits++;
        System.out.println("TAS_STREAM_STEP audit="+audit+" visit="+visits+" site="+i+" cold="+absent
                +" ms="+elapsed+" chunks="+level.getChunkSource().getLoadedChunksCount()+" drops="+unloaded.get());
    }

    static boolean tick(Minecraft mc, boolean audit) {
        if(pending!=null) {
            if(!pending.isDone())return false;
            pending.join();
            pending=null;
            ticks=0;
        }
        if(mc.screen!=null)return false;
        int[] order=audit?REVERSE:ORDER;
        if(++ticks>360) throw new IllegalStateException("chunk travel timeout "+current);
        if(current!=null && (!mc.player.blockPosition().equals(current.above(2))
                || !mc.level.getBlockState(current).is(Blocks.BARREL)))return false;
        if(next==order.length) {
            running=false;
            expect(seen==63 && food==21 && visits==order.length && disk>0 && unloaded.get()>0,"no reload evidence");
            System.out.println("TAS_STREAM_OK audit="+audit+" seed="+Long.getLong("tas.seedNumber",77113L)
                    +" ranges="+Boolean.getBoolean("tas.ranges")+" visits="+visits+" barrels=6 apples="+food
                    +" cold_returns="+disk+" unloads="+unloaded.get()+" bread=13 souls=157 attack=6 elapsed_ms="
                    +(System.nanoTime()-started)/1_000_000);
            return true;
        }
        if(ticks<(next==0?20:7))return false;
        if(next==0)started=System.nanoTime();
        var server=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        int index=order[next++];
        current=camp(index);
        pending=server.submit(()->step(server.getPlayerList().getPlayer(id),audit,index));
        return false;
    }
}
