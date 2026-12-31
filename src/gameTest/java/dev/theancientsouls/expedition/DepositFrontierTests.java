package dev.theancientsouls.expedition;

import dev.theancientsouls.expedition.deposits.ExpeditionDeposits.Seam;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** The GameTestServer Overworld is superflat. Sample both noise dimensions here, mountains
 * and deepslate in the separate Ranges save check. Only decorate columns after noise checks. */
@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class DepositFrontierTests {
    private record Observation(ServerLevel level,BlockPos pos,int count) {
        void verify(GameTestHelper t,Seam seam) {
            var chunk=level.getChunkAt(pos);
            t.assertTrue(count==total(chunk,seam) && chunk.getBlockState(pos).is(seam.block())==(count!=0),
                    "deposit changed after promotion "+seam+" "+pos);
        }
    }

    @GameTest(template="empty",batch="deposit_frontier",timeoutTicks=160)
    public static void outerIslandsAndNether(GameTestHelper t) {
        var world=t.getLevel();
        var previous=WorldPressure.data(world);
        int stage=WorldPressure.generationStage(world);
        var random=RandomSource.create(77113);
        try (var ignored=new DelveBattlePressure(world)) {
            var data=WorldPressure.data(world);
            data.visit(Level.NETHER);
            data.visit(Level.END);
            var end=world.getServer().getLevel(Level.END);
            var nether=world.getServer().getLevel(Level.NETHER);
            bosses(world,0,3);
            var oldEnd=observe(t,end,Seam.ASTRAL,false,random);
            bosses(world,3,6);
            var newEnd=observe(t,end,Seam.ASTRAL,true,random);
            var oldNether=observe(t,nether,Seam.INFERNO,false,random);
            bosses(world,6,10);
            var newNether=observe(t,nether,Seam.INFERNO,true,random);
            oldEnd.verify(t,Seam.ASTRAL);
            newEnd.verify(t,Seam.ASTRAL);
            oldNether.verify(t,Seam.INFERNO);
            newNether.verify(t,Seam.INFERNO);
        }
        t.assertTrue(previous==WorldPressure.data(world) && stage==WorldPressure.generationStage(world),
                "test pressure leaked");
        t.succeed();
    }

    private static void bosses(ServerLevel level,int from,int to) {
        for (int id=from;id<to;id++) WorldPressure.data(level).record("boss","deposit_"+id,3);
        WorldPressure.refresh(level);
    }

    private static int total(LevelChunk chunk,Seam seam) {
        int count=0;
        var pos=chunk.getPos();
        for (var at:BlockPos.betweenClosed(pos.getMinBlockX(),seam.minY(),pos.getMinBlockZ(),
                pos.getMaxBlockX(),seam.maxY(),pos.getMaxBlockZ()))
            if (chunk.getBlockState(at).is(seam.block())) count++;
        return count;
    }

    private static Observation observe(GameTestHelper t,ServerLevel level,Seam seam,boolean unlocked,RandomSource random) {
        int stage=WorldPressure.generationStage(level);
        t.assertTrue(stage==seam.stage()-(unlocked?0:1),"unexpected test pressure "+stage);
        var source=level.getChunkSource();
        var host=seam==Seam.ASTRAL ? Blocks.END_STONE : Blocks.NETHERRACK;
        int generated=0;
        for (int n=0;n<1200 && generated<5;n++) {
            int x=(unlocked ? 1 : -1)*(96+random.nextInt(512)),z=random.nextInt(1024)-512;
            var at=seam.anchor(level.getSeed(),x,z);
            if (at==null || source.getChunkNow(x,z)!=null) continue;
            var column=source.getGenerator().getBaseColumn(at.getX(),at.getZ(),level,source.randomState());
            if (!column.getBlock(at.getY()).is(host) || !column.getBlock(at.getY()+3).is(host)) continue;
            generated++;
            var chunk=level.getChunk(x,z);
            int count=total(chunk,seam);
            if (!unlocked) {
                t.assertTrue(count==0,"premature "+seam);
                if (!chunk.getBlockState(at).is(host) || chunk.hasAnyStructureReferences()
                        || !chunk.getBlockEntitiesPos().isEmpty()) continue;
            } else if (!chunk.getBlockState(at).is(seam.block())) continue;
            System.out.println("TAS_DEPOSIT_FRONTIER "+seam+" stage="+stage+" at="+at.toShortString()
                    +" count="+count+" decorated="+generated);
            return new Observation(level,at,count);
        }
        throw new IllegalStateException("no natural "+seam+" stage="+stage+" chunks="+generated);
    }
}
