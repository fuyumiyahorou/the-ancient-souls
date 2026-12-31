package dev.theancientsouls.ecology;

import dev.theancientsouls.trauma.CareSession;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class ShallowMining52Tests {
    @GameTest(template="den_site",skyAccess=true,batch="mine52",timeoutTicks=110)
    public static void mineBorderAndFreshLight(GameTestHelper t) {
        var level=t.getLevel();
        var at=t.absolutePos(new BlockPos(12,6,12));
        for (var b:BlockPos.betweenClosed(at.offset(-5,-1,-5),at.offset(5,5,5))) {
            if (b.getY()==at.getY()-1 || b.getY()==at.getY()+5
                    || Math.abs(b.getX()-at.getX())==5 || Math.abs(b.getZ()-at.getZ())==5)
                level.setBlock(b,Blocks.STONE.defaultBlockState(),2);
        }
        // Motion-blocking height is one above the highest solid block.
        level.setBlock(at.west().above(5),Blocks.AIR.defaultBlockState(),2);
        level.setBlock(at.west().above(4),Blocks.STONE.defaultBlockState(),2);
        var high=at.east().above(47);
        var deep=at.east(2).above(48);
        var oldHigh=level.getBlockState(high);
        var oldDeep=level.getBlockState(deep);
        var rule=level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING);
        var old=rule.get();
        rule.set(true,level.getServer());
        var p=CareSession.join(t);
        var q=CareSession.join(t);
        p.setPos(at.south(3).getBottomCenter());
        q.setPos(at.north(3).getBottomCenter());
        t.runAfterDelay(10,()->{
            try {
                level.setBlock(high,Blocks.STONE.defaultBlockState(),2);
                level.setBlock(deep,Blocks.STONE.defaultBlockState(),2);
                t.assertTrue(ShallowMining.shallow(level,at) && !ShallowMining.shallow(level,at.west())
                        && ShallowMining.shallow(level,at.east()) && !ShallowMining.shallow(level,at.east(2)),"depth boundary");
                t.assertTrue(!ShallowMining.mine(level,at.east(2),q),"unrelated deep roll lost");
                t.assertTrue(ShallowMining.dark(level,at),"lit fixture");
                level.setBlock(at.north(),Blocks.TORCH.defaultBlockState(),2);
                t.assertTrue(!ShallowMining.dark(level,at),"same-tick lighting");
                level.setBlock(at.north(),Blocks.AIR.defaultBlockState(),2);
            } catch (Throwable error) {
                level.setBlock(high,oldHigh,2);
                level.setBlock(deep,oldDeep,2);
                rule.set(old,level.getServer());
                CareSession.leave(p);
                CareSession.leave(q);
                throw error;
            }
        });
        t.runAfterDelay(20,()->ShallowMining.mine(level,at,p));
        t.runAfterDelay(25,()->ShallowMining.mine(level,at.east(),p));
        t.runAfterDelay(65,()->{
            try {
                ShallowMining.mine(level,at,p);
                long now=level.getGameTime();
                t.assertTrue(ShallowMining.mine(level,at.west(),p) && ShallowMining.mine(level,at.east(2),q),
                        "5/49 seam bypass");
                t.assertTrue(!ShallowMining.resting(level,at.east(30),q,false,now),"remote deep roll blocked");
                t.assertTrue(ShallowMining.resting(level,at.east(2),q,false,now+1799)
                        && !ShallowMining.resting(level,at.east(2),q,false,now+1800),"rest expiration");
            } finally {
                level.setBlock(high,oldHigh,2);
                level.setBlock(deep,oldDeep,2);
                rule.set(old,level.getServer());
                CareSession.leave(p);
                CareSession.leave(q);
            }
            t.succeed();
        });
    }
}
