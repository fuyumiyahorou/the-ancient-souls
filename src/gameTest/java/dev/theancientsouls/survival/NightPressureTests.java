package dev.theancientsouls.survival;

import dev.theancientsouls.trauma.CareSession;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class NightPressureTests {
    private static final int FLAGS=Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE;
    private static final BlockPos FEET=new BlockPos(10,6,12);

    @GameTest(template="den_site",skyAccess=true,batch="night_pressure")
    public static void surfaceDarknessAndShelter(GameTestHelper t) {
        var level=t.getLevel();
        var pos=t.absolutePos(FEET);
        level.setBlock(pos.below(),Blocks.GRASS_BLOCK.defaultBlockState(),FLAGS);
        t.assertTrue(NightPressure.exposed(level,pos),"dark ground");
        level.setBlock(pos.above(3),Blocks.OAK_LEAVES.defaultBlockState(),FLAGS);
        t.assertTrue(NightPressure.exposed(level,pos),"canopy should not shelter");
        level.setBlock(pos.above(3),Blocks.AIR.defaultBlockState(),FLAGS);
        level.setBlock(pos.above(9),Blocks.STONE.defaultBlockState(),FLAGS);
        t.assertTrue(!NightPressure.exposed(level,pos),"underground should not count");
        level.setBlock(pos.above(9),Blocks.AIR.defaultBlockState(),FLAGS);
        for (var at:BlockPos.betweenClosed(pos.offset(-2,-1,-2),pos.offset(2,3,2)))
            if (at.getY()==pos.getY()-1 || at.getY()==pos.getY()+3
                    || Math.abs(pos.getX()-at.getX())==2 || Math.abs(pos.getZ()-at.getZ())==2)
                level.setBlock(at,Blocks.STONE.defaultBlockState(),FLAGS);
        t.assertTrue(!NightPressure.exposed(level,pos),"closed camp");
        level.setBlock(pos.east(2),Blocks.AIR.defaultBlockState(),FLAGS);
        t.assertTrue(NightPressure.exposed(level,pos),"wall opening");
        for (var source:java.util.List.of(Blocks.TORCH,Blocks.CAMPFIRE,Blocks.SOUL_CAMPFIRE)) {
            level.setBlock(pos.west(),source.defaultBlockState(),FLAGS);
            t.assertTrue(!NightPressure.exposed(level,pos),"light "+source);
        }
        t.succeed();
    }

    @GameTest(template="den_site",skyAccess=true,batch="night_pressure")
    public static void firstNightAndSleep(GameTestHelper t) {
        var level=t.getLevel();
        long time=level.getDayTime();
        var rule=level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING);
        boolean old=rule.get();
        var p=CareSession.join(t);
        var q=CareSession.join(t);
        try {
            rule.set(true,level.getServer());
            level.setDayTime(13000);
            var pos=t.absolutePos(FEET);
            var other=pos.east(5);
            level.setBlock(pos.below(),Blocks.STONE.defaultBlockState(),FLAGS);
            level.setBlock(other.below(),Blocks.STONE.defaultBlockState(),FLAGS);
            p.setPos(pos.getBottomCenter());
            q.setPos(other.getBottomCenter());
            q.setShiftKeyDown(true);
            p.tickCount=599;
            NightPressure.sample(p);
            t.assertTrue(NightPressure.exposure(p)==0,"spawn grace");
            p.tickCount=q.tickCount=600;
            for (int i=0;i<10;i++) {
                NightPressure.sample(p);
                NightPressure.sample(q);
                if (i==3) t.assertTrue(NightPressure.exposure(p)==12,"four-second warning");
            }
            t.assertTrue(NightPressure.exposure(p)==30 && NightPressure.exposure(q)==10,"sneak and separate scores");
            level.setBlock(pos.west().below(),Blocks.GRASS_BLOCK.defaultBlockState(),FLAGS);
            level.setBlock(pos.west(),Blocks.TORCH.defaultBlockState(),FLAGS);
            NightPressure.sample(p);
            t.assertTrue(NightPressure.exposure(p)==0,"light reset");
            var state=Blocks.BLUE_BED.defaultBlockState();
            var head=other.relative(state.getValue(BedBlock.FACING));
            level.setBlock(head.below(),Blocks.STONE.defaultBlockState(),FLAGS);
            level.setBlock(other,state.setValue(BedBlock.PART,BedPart.FOOT),FLAGS);
            level.setBlock(head,state.setValue(BedBlock.PART,BedPart.HEAD),FLAGS);
            q.setShiftKeyDown(false);
            q.startSleeping(head);
            NightPressure.sample(q);
            t.assertTrue(q.isSleeping() && NightPressure.exposure(q)==0,"sleep");
            q.stopSleepInBed(true,true);
            rule.set(false,level.getServer());
            t.assertTrue(!NightPressure.enabled(level),"disabled spawning");
            rule.set(true,level.getServer());
            level.setDayTime(23000);
            t.assertTrue(!NightPressure.enabled(level),"dawn");
        } finally {
            if (q.isSleeping()) q.stopSleepInBed(true,true);
            CareSession.leave(q);
            CareSession.leave(p);
            rule.set(old,level.getServer());
            level.setDayTime(time);
            level.updateSkyBrightness();
        }
        t.succeed();
    }

    @GameTest(template="den_site",skyAccess=true,batch="night_motion")
    public static void spiderInvestigatesOldPosition(GameTestHelper t) {
        var level=t.getLevel();
        long time=level.getDayTime();
        var heard=t.absolutePos(new BlockPos(5,6,5));
        var start=heard.east(20);
        var away=heard.south(21);
        var p=CareSession.join(t);
        var spider=EntityType.SPIDER.create(level);
        boolean scheduled=false;
        Runnable cleanup=()->{
            spider.discard();
            CareSession.leave(p);
            level.setDayTime(time);
            level.updateSkyBrightness();
        };
        try {
            level.setDayTime(18000);
            level.updateSkyBrightness();
            for (var at:BlockPos.betweenClosed(heard.offset(-2,-1,-3),start.offset(2,-1,3)))
                level.setBlock(at,Blocks.GRASS_BLOCK.defaultBlockState(),FLAGS);
            level.setBlock(away.below(),Blocks.GRASS_BLOCK.defaultBlockState(),FLAGS);
            p.setPos(heard.getBottomCenter());
            spider.setPos(start.getBottomCenter());
            spider.setOnGround(true);
            spider.getRandom().setSeed(97);
            EventHooks.finalizeMobSpawn(spider,level,level.getCurrentDifficultyAt(start),MobSpawnType.NATURAL,null);
            t.assertTrue(level.addFreshEntity(spider) && spider.getSpawnType()==MobSpawnType.NATURAL
                    && spider.getTarget()==null && !spider.isNoAi(),"natural spider not ready");
            var trace=new NightPressure.Trace();
            NightPressure.investigate(level,p,spider,trace);
            t.assertTrue(trace.searches==1 && spider.getNavigation().getTargetPos().equals(heard),"no initial route");
            // The player stays in survival, outside vanilla spider sight and off the line of approach.
            p.setPos(away.getBottomCenter());
            int before=spider.tickCount;
            t.runAfterDelay(24,()->{
                try {
                    var distance=spider.position().distanceTo(heard.getBottomCenter());
                    t.assertTrue(spider.isAlive() && spider.tickCount-before>=20,"spider did not tick in the world");
                    t.assertTrue(distance<=17 && Math.abs(spider.getZ()-heard.getCenter().z)<2,
                            "spider did not close at least three blocks on the old position: "+distance);
                    t.assertTrue(spider.getTarget()==null && heard.equals(spider.getNavigation().getTargetPos())
                            && p.blockPosition().equals(away),"route followed the player or was replaced");
                    System.out.println("TAS_NIGHT_MOTION ticks="+(spider.tickCount-before)+" initial=20 remaining="
                            +distance+" locked=false");
                } finally {
                    cleanup.run();
                }
                t.succeed();
            });
            scheduled=true;
        } finally {
            if (!scheduled) cleanup.run();
        }
    }

    @GameTest(template="den_site",skyAccess=true,batch="night_pressure")
    public static void pathWithoutForcedAttack(GameTestHelper t) {
        var level=t.getLevel();
        var pos=t.absolutePos(FEET);
        var start=pos.east(10);
        var p=CareSession.join(t);
        var spider=EntityType.SPIDER.create(level);
        try {
            for (var at:BlockPos.betweenClosed(pos.offset(-2,-1,-3),start.offset(2,-1,3)))
                level.setBlock(at,Blocks.GRASS_BLOCK.defaultBlockState(),FLAGS);
            p.setPos(pos.getBottomCenter());
            spider.setPos(start.getBottomCenter());
            spider.setOnGround(true);
            EventHooks.finalizeMobSpawn(spider,level,level.getCurrentDifficultyAt(start),MobSpawnType.NATURAL,null);
            var search=new NightPressure.Trace();
            NightPressure.investigate(level,p,spider,search);
            p.setPos(pos.south(2).getBottomCenter());
            var path=spider.getNavigation().getPath();
            t.assertTrue(search.searches==1 && path!=null && path.canReach() && path.getTarget().equals(pos)
                    && spider.getTarget()==null,"must investigate old location without targeting");
            search.stop();
            t.assertTrue(spider.getNavigation().isDone() && spider.getTarget()==null,"safe location cancels investigation");
        } finally {
            spider.discard();
            CareSession.leave(p);
        }
        t.succeed();
    }
}
