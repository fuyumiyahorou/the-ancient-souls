package dev.theancientsouls.expedition;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WitherSkullBlock;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class WitherRitualTests {
    @GameTest(template="empty",batch="wither_ritual",timeoutTicks=350)
    public static void fullRitualUsesCenterAndPreservesSkulls(GameTestHelper t) {
        var end=t.getLevel().getServer().getLevel(Level.END);
        var inside=new BlockPos(1023,211,4);
        t.assertTrue(WitherArts.allowRitual(t.getLevel(),BlockPos.ZERO),"ordinary ritual blocked");
        t.assertTrue(!WitherArts.allowRitual(end,BlockPos.ZERO),"main island open");
        t.startSequence().thenWaitUntil(()->{
            for (var at:new BlockPos[]{inside,inside.east()}) {
                var pos=new ChunkPos(at);
                end.getChunkSource().addRegionTicket(TicketType.POST_TELEPORT,pos,0,-1);
                end.getChunkAt(at);
                t.assertTrue(end.areEntitiesLoaded(pos.toLong()),"loading end ritual");
            }
        }).thenExecute(()->{
            ritual(t,end,inside,false);
            ritual(t,end,inside.east(),true);
        }).thenSucceed();
    }

    private static void ritual(GameTestHelper t,ServerLevel level,BlockPos center,boolean allowed) {
        var box=new AABB(center).inflate(4);
        var positions=java.util.List.of(center,center.above(),center.west().above(),center.east().above(),
                center.above(2),center.west().above(2),center.east().above(2));
        for (var pos:positions) t.assertTrue(level.getBlockState(pos).is(Blocks.AIR),"occupied test site");
        t.assertTrue(level.getEntitiesOfClass(WitherBoss.class,box).isEmpty(),"occupied ritual");
        try {
            for (var pos:positions) level.setBlock(pos,(pos.getY()==center.getY()+2
                    ? Blocks.WITHER_SKELETON_SKULL : Blocks.SOUL_SAND).defaultBlockState(),2);
            WitherSkullBlock.checkSpawn(level,(allowed ? center.west() : center.east()).above(2));
            var bosses=level.getEntitiesOfClass(WitherBoss.class,box);
            t.assertTrue(bosses.size()==(allowed ? 1 : 0),"wrong ritual result "+center);
            if (allowed) t.assertTrue(BossIdentities.isVoidWither(bosses.getFirst()),"incorrect form");
            for (var pos:positions) {
                var original=pos.getY()==center.getY()+2 ? Blocks.WITHER_SKELETON_SKULL : Blocks.SOUL_SAND;
                t.assertTrue(level.getBlockState(pos).is(allowed ? Blocks.AIR : original),"ritual consumption "+pos);
            }
        } finally {
            level.getEntitiesOfClass(WitherBoss.class,box).forEach(WitherBoss::discard);
            for (var pos:positions) level.setBlock(pos,Blocks.AIR.defaultBlockState(),2);
        }
    }
}
