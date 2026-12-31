package dev.theancientsouls.check;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.expedition.deposits.DormantVeins;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;

import static dev.theancientsouls.check.SaveCheck.expect;
import static dev.theancientsouls.expedition.deposits.ExpeditionDeposits.Seam.ANCIENT;

/** Two launches. All mineral blocks and their chunk attachment must come from normal decoration. */
final class Ore55Check {
    private static final String KEY="tas_save_check:ore55";
    private static final TicketType<ChunkPos> TICKET=TicketType.create(KEY,Comparator.comparingLong(ChunkPos::toLong));
    private static CompletableFuture<Boolean> work;
    private static ChunkPos selected;
    private static int step,started,attempts,column,settled;
    private static Vec3 home;
    private static boolean done;

    static Block dormant(DormantVeins.Mineral seam) {
        return BuiltInRegistries.BLOCK.getOptional(seam.ore().getId().withPrefix("dormant_")).orElseThrow();
    }

    static boolean tick(Minecraft mc,boolean reopen) {
        if (work!=null) {
            if (!work.isDone()) return false;
            done=work.join();
            work=null;
        }
        if (mc.screen!=null || mc.player.tickCount<5) return false;
        if (!reopen && !Waypoint55Check.tick(mc)) return false;
        if (done) {
            if (!reopen) return true;
            expect(++settled<300,"client did not receive stage VI");
            return mc.level.dimension()==Level.OVERWORLD && PlayerState.permanent(mc.player).getByte("ore_stage")==5;
        }
        var server=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        work=server.submit(()->inspect(server.getPlayerList().getPlayer(id),reopen));
        return false;
    }

    private static boolean inspect(ServerPlayer player,boolean reopen) {
        var server=player.serverLevel().getServer();
        var world=server.overworld();
        expect(Boolean.getBoolean("tas.ore55") && "deposits".equals(System.getProperty("tas.saveCheck"))
                && SaveCheck.WORLD_LABEL.equals(server.getWorldData().getLevelName())
                && world.getSeed()==Long.getLong("tas.seedNumber",77113L),"wrong ore fixture");
        var source=world.getChunkSource();
        var data=player.getPersistentData();
        long[] sites=data.getLongArray(KEY);
        if (selected==null) {
            expect(WorldPressure.stage(world)==0 && player.serverLevel()==world && !player.isCreative()
                    && !player.isSpectator() && player.isAlive(),"expected fresh survival progression");
            if (reopen) {
                expect(sites.length>=2,"missing saved natural vein");
                selected=new ChunkPos(BlockPos.of(sites[0]));
            } else {
                expect(sites.length==0 && ++attempts<=12,"no usable fresh ancient vein");
                while (selected==null && column<256) {
                    int x=160+column%16,z=-192+column/16;
                    column++;
                    if (ANCIENT.anchor(world.getSeed(),x,z)!=null) selected=new ChunkPos(x,z);
                }
                expect(selected!=null,"no candidate cell");
            }
            source.addRegionTicket(TICKET,selected,0,selected);
            started=server.getTickCount();
            return false;
        }
        expect(server.getTickCount()-started<800,"ore check timeout "+step+" "+selected);
        var chunk=source.getChunkNow(selected.x,selected.z);
        if (chunk==null) return false;
        if (!reopen) {
            var cells=cells(chunk,dormant(ANCIENT));
            if (cells.length<2) {
                source.removeRegionTicket(TICKET,selected,0,selected);
                selected=null;
                return false;
            }
            expect(cells(chunk,ANCIENT.block()).length==0,"early active vein");
            var mined=BlockPos.of(cells[0]);
            expect(world.destroyBlock(mined,false) && world.setBlock(mined,Blocks.DEEPSLATE.defaultBlockState(),
                    Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE),"cannot rebuild mined slot");
            data.putLongArray(KEY,cells);
            chunk.setInhabitedTime(62000);
            chunk.setUnsaved(true);
            check(chunk,cells,false);
            source.removeRegionTicket(TICKET,selected,0,selected);
            System.out.println("TAS_ORE55_PREPARE chunk="+selected+" attempts="+attempts+" dormant="+(cells.length-1)
                    +" rebuilt="+mined.toShortString());
            return true;
        }
        switch (step) {
            case 0 -> {
                expect(WorldPressure.stage(world)==0 && chunk.getInhabitedTime()>=62000,"regenerated old chunk");
                check(chunk,sites,false);
                home=player.position();
                player.setInvulnerable(true);
                player.teleportTo(server.getLevel(Level.NETHER),8.5,130,8.5,0,0);
            }
            case 1 -> {
                expect(WorldPressure.stage(world)==1 && player.level().dimension()==Level.NETHER,"Nether visit");
                player.teleportTo(server.getLevel(Level.END),.5,96,.5,0,0);
            }
            case 2 -> {
                expect(player.level().dimension()==Level.END,"End visit");
                player.teleportTo(world,home.x,home.y,home.z,0,0);
                player.fallDistance=0;
                player.setInvulnerable(false);
                for (int i=0;i<9;i++) expect(WorldPressure.record(world,"boss",KEY+i,3),"fixture first kill "+i);
                expect(WorldPressure.stage(world)==4,"expected stage V");
            }
            case 3 -> {
                check(chunk,sites,false);
                expect(WorldPressure.record(world,"boss",KEY+9,3) && WorldPressure.stage(world)==5,"stage VI");
            }
            default -> {
                if (chunk.getBlockState(BlockPos.of(sites[1])).is(dormant(ANCIENT))) return false;
                check(chunk,sites,true);
                source.removeRegionTicket(TICKET,selected,0,selected);
                System.out.println("TAS_ORE55_REOPEN chunk="+selected+" stage=6 revealed="+(sites.length-1)
                        +" rebuilt=unchanged natural=true");
                return true;
            }
        }
        step++;
        return false;
    }

    private static long[] cells(LevelChunk chunk,Block block) {
        var c=chunk.getPos();
        var positions=new ArrayList<Long>();
        for (var pos:BlockPos.betweenClosed(c.getMinBlockX(),ANCIENT.minY(),c.getMinBlockZ(),
                c.getMaxBlockX(),ANCIENT.maxY(),c.getMaxBlockZ()))
            if (chunk.getBlockState(pos).is(block)) positions.add(pos.asLong());
        return positions.stream().mapToLong(Long::longValue).toArray();
    }

    private static void check(LevelChunk chunk,long[] sites,boolean revealed) {
        var rebuilt=BlockPos.of(sites[0]);
        expect(chunk.getBlockState(rebuilt).is(Blocks.DEEPSLATE),"replaced rebuilt wall "+rebuilt);
        var expected=revealed ? ANCIENT.block() : dormant(ANCIENT);
        for (int i=1;i<sites.length;i++) {
            var p=BlockPos.of(sites[i]);
            expect(chunk.getBlockState(p).is(expected),"wrong natural vein at "+p+" expected "+expected);
        }
        expect(cells(chunk,ANCIENT.block()).length==(revealed ? sites.length-1 : 0),"unexpected active cells");
    }
}
