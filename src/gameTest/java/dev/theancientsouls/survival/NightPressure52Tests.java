package dev.theancientsouls.survival;

import dev.theancientsouls.trauma.CareSession;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class NightPressure52Tests {
    @GameTest(template="den_site",skyAccess=true,batch="night52")
    public static void openRoofAndGroundBoat(GameTestHelper t) {
        var level=t.getLevel();
        var feet=t.absolutePos(new BlockPos(12,6,12));
        for (var b:BlockPos.betweenClosed(feet.offset(-3,-1,-3),feet.offset(3,-1,3)))
            level.setBlock(b,Blocks.STONE.defaultBlockState(),2);
        for (int high:new int[]{4,5,6}) {
            level.setBlock(feet.above(high),Blocks.STONE.defaultBlockState(),2);
            t.assertTrue(NightPressure.exposed(level,feet),"floating stone at "+high);
            level.setBlock(feet.above(high),Blocks.AIR.defaultBlockState(),2);
        }
        for (var b:BlockPos.betweenClosed(feet.offset(-2,6,-2),feet.offset(2,6,2)))
            level.setBlock(b,Blocks.STONE.defaultBlockState(),2);
        t.assertTrue(!NightPressure.exposed(level,feet),"continuous roof");
        var p=CareSession.join(t);
        var boat=EntityType.BOAT.create(level);
        try {
            boat.setPos(feet.getBottomCenter());
            boat.setOnGround(true);
            p.setPos(feet.getBottomCenter());
            t.assertTrue(p.startRiding(boat,true) && !NightPressure.ridingAway(p),"dry boat cleared noise");
            level.setBlock(feet.below(),Blocks.WATER.defaultBlockState(),2);
            t.assertTrue(NightPressure.ridingAway(p),"boat on water");
        } finally {
            p.stopRiding();
            boat.discard();
            CareSession.leave(p);
        }
        t.succeed();
    }

    @GameTest(template="den_site",skyAccess=true,batch="night52")
    public static void sharedRestAndSecondPath(GameTestHelper t) {
        var level=t.getLevel();
        var old=level.getDayTime();
        var rule=level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING);
        boolean prev=rule.get();
        var p=CareSession.join(t);
        var q=CareSession.join(t);
        var start=t.absolutePos(new BlockPos(5,6,10));
        var close=start.east(6);
        var far=start.east(15);
        var trapped=EntityType.ZOMBIE.create(level);
        var free=EntityType.SPIDER.create(level);
        try {
            rule.set(true,level.getServer());
            level.setDayTime(18000);
            level.updateSkyBrightness();
            for (var b:BlockPos.betweenClosed(start.offset(-2,-1,-6),far.offset(2,-1,6)))
                level.setBlock(b,Blocks.STONE.defaultBlockState(),2);
            for (var b:BlockPos.betweenClosed(close.offset(-2,0,-2),close.offset(2,3,2)))
                if (Math.abs(b.getX()-close.getX())==2 || Math.abs(b.getZ()-close.getZ())==2)
                    level.setBlock(b,Blocks.STONE.defaultBlockState(),2);
            p.setPos(start.getBottomCenter());
            q.setPos(start.south().getBottomCenter());
            p.tickCount=q.tickCount=600;
            trapped.setPos(close.getBottomCenter());
            free.setPos(far.getBottomCenter());
            for (var mob:List.of(trapped,free)) {
                EventHooks.finalizeMobSpawn(mob,level,level.getCurrentDifficultyAt(mob.blockPosition()),MobSpawnType.NATURAL,null);
                mob.setOnGround(true);
            }
            trapped.setCanBreakDoors(false);
            var trace=new NightPressure.Trace();
            t.assertTrue(NightPressure.tryLocals(level,p,trace,List.of(trapped)) && trace.searches==0,
                    "trapped route should fail without recruiting");
            t.assertTrue(NightPressure.tryLocals(level,p,trace,List.of(free,trapped)) && trace.searches==1
                    && trace.investigator.get()==free,"second natural hunter not tried");
            for (int i=0;i<45;i++) NightPressure.sample(q);
            t.assertTrue(NightPressure.exposure(q)==0,"score accumulated through shared rest");
            q.getPersistentData().putLong(MOD_ID+":night_rest",level.getGameTime());
            for (int i=1;i<=10;i++) {
                NightPressure.sample(q);
                t.assertTrue(NightPressure.exposure(q)==i*3,"warning lead "+i);
            }
        } finally {
            trapped.discard();
            free.discard();
            CareSession.leave(p);
            CareSession.leave(q);
            level.setDayTime(old);
            level.updateSkyBrightness();
            rule.set(prev,level.getServer());
        }
        t.succeed();
    }

    @GameTest(template="den_site",skyAccess=true,batch="night52")
    public static void reconnectAndDeathGrace(GameTestHelper t) {
        var level=t.getLevel();
        long old=level.getDayTime();
        var rule=level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING);
        boolean prev=rule.get();
        var at=t.absolutePos(new BlockPos(10,6,12));
        level.setBlock(at.below(),Blocks.STONE.defaultBlockState(),2);
        var p=CareSession.join(t);
        try {
            rule.set(true,level.getServer());
            level.setDayTime(18000);
            p.setPos(at.getBottomCenter());
            p.tickCount=600;
            NightPressure.sample(p);
            t.assertTrue(NightPressure.exposure(p)==3,"first sample");
            var profile=p.getGameProfile();
            CareSession.leave(p);
            p=CareSession.join(t,profile);
            p.setPos(at.getBottomCenter());
            p.tickCount=1;
            NightPressure.sample(p);
            t.assertTrue(NightPressure.exposure(p)==6,"reconnect replenished grace");
            var fresh=new net.minecraft.server.level.ServerPlayer(level.getServer(),level,profile,p.clientInformation());
            NightPressure.clonePlayer(new PlayerEvent.Clone(fresh,p,true));
            t.assertTrue(fresh.getPersistentData().getInt(MOD_ID+":night_age")==0 && NightPressure.exposure(p)==0,
                    "real death grace");
        } finally {
            CareSession.leave(p);
            level.setDayTime(old);
            rule.set(prev,level.getServer());
        }
        t.succeed();
    }
}
