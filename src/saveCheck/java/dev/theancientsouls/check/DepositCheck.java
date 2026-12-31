package dev.theancientsouls.check;

import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.expedition.deposits.ExpeditionDeposits.Seam;
import dev.theancientsouls.world.RegionalBiomeSource;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;

import static dev.theancientsouls.check.SaveCheck.expect;
import static dev.theancientsouls.expedition.deposits.ExpeditionDeposits.Seam.*;

/** Ranges fixture. The only chunk mutation is an inhabited-time sentinel, after decoration.
 * Progress uses actual first visits and synthetic boss IDs on the disposable save. */
public final class DepositCheck {
    private static final String KEY="tas_save_check:deposits_";
    private static final RandomSource noise=RandomSource.create(77113);
    private static CompletableFuture<Boolean> work;
    private static Vec3 home;
    private static int step,generated,probes,settled,structures,retries;

    public static boolean tick(Minecraft mc,boolean reopen) {
        if (work!=null) {
            if (!work.isDone()) return false;
            if (work.join()) return true;
            work=null;
        }
        if (mc.screen!=null || mc.player.tickCount<5) return false;
        if (!reopen && step==15) {
            if (mc.level.dimension()!=Level.OVERWORLD || mc.player.position().distanceToSqr(home)>16
                    || mc.gameMode.getPlayerMode()!=GameType.SURVIVAL) {
                settled=0;
                return false;
            }
            return ++settled>=10;
        }
        var server=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        work=server.submit(()->inspect(server.getPlayerList().getPlayer(id),reopen));
        return false;
    }

    private static boolean inspect(ServerPlayer player,boolean reopen) {
        var server=player.serverLevel().getServer();
        var world=server.overworld();
        var nether=server.getLevel(Level.NETHER);
        var end=server.getLevel(Level.END);
        expect(SaveCheck.WORLD_LABEL.equals(server.getWorldData().getLevelName())
                && world.getSeed()==Long.getLong("tas.seedNumber",77113L)
                && world.getChunkSource().getGenerator().getBiomeSource() instanceof RegionalBiomeSource
                && nether!=null && end!=null,"wrong deposits fixture");
        if (reopen) return verify(player,true);
        switch (step) {
            case 0 -> {
                expect(WorldPressure.generationStage(world)==0,"expected a new world");
                home=player.position();
                // Only survival/adventure first visits credit the world ledger.
                player.setInvulnerable(true);
                player.teleportTo(nether,8.5,130,8.5,0,0);
            }
            case 1 -> {
                expect(player.serverLevel()==nether && WorldPressure.generationStage(world)==1,"Nether visit");
                player.teleportTo(end,0.5,100,0.5,0,0);
            }
            case 2 -> {
                expect(player.serverLevel()==end,"End visit");
                player.teleportTo(world,home.x,home.y,home.z,0,0);
                promote(world,0,3,3);
            }
            case 3 -> { if (!observe(player,world,SKYHEART,false)) return false; }
            case 4 -> { if (!observe(player,end,ASTRAL,false)) return false; }
            case 5 -> promote(world,3,6,4);
            case 6 -> { if (!observe(player,world,SKYHEART,true)) return false; }
            case 7 -> { if (!observe(player,end,ASTRAL,true)) return false; }
            case 8 -> { if (!observe(player,world,ANCIENT,false)) return false; }
            case 9 -> { if (!observe(player,nether,INFERNO,false)) return false; }
            case 10 -> promote(world,6,10,5);
            case 11 -> { if (!observe(player,world,ANCIENT,true)) return false; }
            case 12 -> { if (!observe(player,nether,INFERNO,true)) return false; }
            case 13 -> { if (!verify(player,false)) return false; }
            case 14 -> {
                player.teleportTo(world,home.x,home.y,home.z,0,0);
                player.setInvulnerable(false);
            }
            default -> throw new IllegalStateException("invalid deposits step "+step);
        }
        step++;
        probes=generated=structures=0;
        return false;
    }

    private static void promote(ServerLevel level,int from,int to,int stage) {
        for (int i=from;i<to;i++)
            expect(WorldPressure.record(level,"boss",KEY+i,3),"already credited "+i);
        expect(WorldPressure.generationStage(level)==stage,"expected stage "+stage);
    }

    private static Block host(Seam seam) {
        return switch (seam) {
            case SKYHEART -> Blocks.STONE;
            case ASTRAL -> Blocks.END_STONE;
            case ANCIENT -> Blocks.DEEPSLATE;
            case INFERNO -> Blocks.NETHERRACK;
        };
    }

    private static boolean observe(ServerPlayer player,ServerLevel level,Seam seam,boolean open) {
        var source=level.getChunkSource();
        int stage=WorldPressure.generationStage(level);
        expect(stage==seam.stage()-(open?0:1),"unexpected pressure "+stage);
        expect(probes<24000 && generated<8 && structures<24,"no deposit "+seam+" stage="+stage
                +" probes="+probes+" chunks="+generated+" structures="+structures);
        for (int i=0;i<512;i++) {
            probes++;
            int x=(open?1:-1)*(96+noise.nextInt(768)),z=noise.nextInt(1536)-768;
            var at=seam.anchor(level.getSeed(),x,z);
            if (at==null || source.getChunkNow(x,z)!=null) continue;
            if (seam==SKYHEART && !level.getUncachedNoiseBiome(at.getX()>>2,at.getY()>>2,
                    at.getZ()>>2).is(BiomeTags.IS_MOUNTAIN)) continue;
            var column=source.getGenerator().getBaseColumn(at.getX(),at.getZ(),level,source.randomState());
            // Overworld surface rules convert raw stone to deepslate after the noise pass.
            var material=seam==ANCIENT ? Blocks.STONE : host(seam);
            if (!column.getBlock(at.getY()).is(material) || !column.getBlock(at.getY()+6).is(material)) continue;
            var starts=level.getChunk(x,z,ChunkStatus.STRUCTURE_REFERENCES);
            if (starts.hasAnyStructureReferences() || starts.getAllStarts().values().stream().anyMatch(s->s.isValid())) {
                structures++;
                return false;
            }
            generated++;
            var chunk=level.getChunk(x,z);
            int count=count(chunk,seam);
            System.out.println("TAS_DEPOSITS candidate="+seam+" at="+at.toShortString()+" host="+chunk.getBlockState(at)
                    +" references="+chunk.hasAnyStructureReferences()+" entities="+chunk.getBlockEntitiesPos().size()
                    +" blocks="+count+" structuresSkipped="+structures);
            if (!open) {
                expect(count==0,"early ore "+seam);
                if (!chunk.getBlockState(at).is(Ore55Check.dormant(seam))) return false;
                count=count(chunk,seam,Ore55Check.dormant(seam));
            } else if (!chunk.getBlockState(at).is(seam.block())) return false;
            if (seam==SKYHEART)
                expect(chunk.getNoiseBiome(at.getX()>>2,at.getY()>>2,at.getZ()>>2).is(BiomeTags.IS_MOUNTAIN),
                        "not a mountain at "+at);
            String key=KEY+seam+open;
            chunk.setInhabitedTime(62000);
            chunk.setUnsaved(true);
            player.getPersistentData().putLong(key,at.asLong());
            player.getPersistentData().putInt(key+"_count",count);
            System.out.println("TAS_DEPOSITS seed="+level.getSeed()+" seam="+seam+" stage="+stage+" at="
                    +at.toShortString()+" blocks="+count+" probes="+probes+" chunks="+generated);
            return true;
        }
        return false;
    }

    private static int count(LevelChunk chunk,Seam seam) {
        return count(chunk,seam,seam.block());
    }

    private static int count(LevelChunk chunk,Seam seam,Block block) {
        var pos=chunk.getPos();
        int count=0;
        for (var p:BlockPos.betweenClosed(pos.getMinBlockX(),seam.minY(),pos.getMinBlockZ(),
                pos.getMaxBlockX(),seam.maxY(),pos.getMaxBlockZ()))
            if (chunk.getBlockState(p).is(block)) count++;
        return count;
    }

    private static boolean verify(ServerPlayer player,boolean reopen) {
        var server=player.serverLevel().getServer();
        var data=player.getPersistentData();
        expect(WorldPressure.generationStage(server.overworld())==5 && WorldPressure.bossCount(server.overworld())==10,
                "missing stage VI pressure");
        for (var seam:Seam.values()) {
            var level=server.getLevel(switch (seam) {
                case ASTRAL -> Level.END;
                case INFERNO -> Level.NETHER;
                default -> Level.OVERWORLD;
            });
            for (boolean open:new boolean[]{false,true}) {
                String key=KEY+seam+open;
                expect(data.contains(key) && data.contains(key+"_count"),"missing "+key);
                var at=BlockPos.of(data.getLong(key));
                var chunk=level.getChunkAt(at);
                // First natural reload queues a reveal after the FULL transition.
                if (!open && chunk.getBlockState(at).is(Ore55Check.dormant(seam)) && ++retries<160) return false;
                int total=count(chunk,seam);
                expect(chunk.getInhabitedTime()>=62000 && total==data.getInt(key+"_count") && total>0
                        && chunk.getBlockState(at).is(seam.block()),"changed "+key+" "+at);
                System.out.println("TAS_DEPOSITS reopen="+reopen+" seam="+seam+" open="+open+" at="
                        +at.toShortString()+" blocks="+total);
            }
        }
        return true;
    }
}
