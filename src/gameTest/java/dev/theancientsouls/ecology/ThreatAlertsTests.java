package dev.theancientsouls.ecology;

import dev.theancientsouls.TheAncientSouls;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import dev.theancientsouls.trauma.CareSession;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ThreatAlertsTests {
    private static final BlockPos ORIGIN=new BlockPos(3,6,10);

    private static ServerPlayer join(GameTestHelper t) {
        var p=CareSession.join(t);
        t.setBlock(ORIGIN.below(),Blocks.STONE);
        p.setPos(t.absolutePos(ORIGIN).getBottomCenter());
        return p;
    }

    private static Mob threat(GameTestHelper t,ServerPlayer p,int distance) {
        var pos=ORIGIN.east(distance);
        t.setBlock(pos.below(),Blocks.STONE);
        var mob=t.spawn(EntityType.ZOMBIE,pos);
        mob.setPos(t.absolutePos(pos).getBottomCenter());
        mob.setTarget(p);
        return mob;
    }

    @GameTest(template="den_site",skyAccess=true,batch="threat_alerts")
    public static void distantWallCaveAndApproach(GameTestHelper t) {
        var p=join(t);
        try {
            var mob=threat(t,p,18);
            t.assertTrue(!ThreatAlerts.spotted(mob,p) && ThreatAlerts.activeSource(p)==-1,"distant target");
            mob.setPos(t.absolutePos(ORIGIN.east(8)).getBottomCenter());
            var wall=ORIGIN.east(4);
            t.setBlock(wall,Blocks.STONE);
            t.setBlock(wall.above(),Blocks.STONE);
            ThreatAlerts.update(p);
            t.assertTrue(ThreatAlerts.activeSource(p)==-1,"reported through wall");
            t.setBlock(wall,Blocks.AIR);
            t.setBlock(wall.above(),Blocks.AIR);
            var roof=ORIGIN.above(4);
            for (var pos:BlockPos.betweenClosed(roof.offset(-1,0,-1),roof.offset(1,0,1)))
                t.setBlock(pos,Blocks.STONE);
            ThreatAlerts.update(p);
            t.assertTrue(ThreatAlerts.activeSource(p)==-1,"reported from underground");
            for (var pos:BlockPos.betweenClosed(roof.offset(-1,0,-1),roof.offset(1,0,1)))
                t.setBlock(pos,Blocks.AIR);
            ThreatAlerts.update(p);
            var bearing=(TranslatableContents)ThreatAlerts.bearing(p.position(),mob.position()).getContents();
            t.assertTrue(ThreatAlerts.activeSource(p)==mob.getId() && bearing.getKey().endsWith(".e"),
                    "visible approach missing or incorrect bearing");
            t.setBlock(wall.above(),Blocks.STONE);
            ThreatAlerts.update(p);
            t.assertTrue(ThreatAlerts.activeSource(p)==-1,"cover did not clear warning");
            t.assertTrue(mob.getTarget()==p,"notice changed mob target");
        } finally { CareSession.leave(p); }
        t.succeed();
    }

    @GameTest(template="den_site",skyAccess=true,batch="threat_alerts")
    public static void targetChangeAndGroupCooldown(GameTestHelper t) {
        var a=join(t);
        var b=join(t);
        try {
            var one=threat(t,a,7);
            var two=threat(t,a,8);
            t.assertTrue(!ThreatAlerts.spotted(one,b) && !ThreatAlerts.footsteps(one,b),
                    "non-target received a warning");
            t.assertTrue(ThreatAlerts.spotted(one,a) && !ThreatAlerts.spotted(two,a)
                    && !ThreatAlerts.exposure(a) && !ThreatAlerts.mining(a,one.blockPosition(),true),"pack burst");
            one.setTarget(b);
            ThreatAlerts.update(a);
            t.assertTrue(ThreatAlerts.activeSource(a)==-1 && ThreatAlerts.spotted(one,b)
                    && ThreatAlerts.activeSource(b)==one.getId(),"new target or independent player budget");
            t.assertTrue(!ThreatAlerts.spotted(two,a),"old owner's cooldown lost");
            one.setTarget(null);
            ThreatAlerts.update(b);
            t.assertTrue(ThreatAlerts.activeSource(b)==-1 && !ThreatAlerts.spotted(one,b),"stale target");
            t.assertTrue(two.getTarget()==a,"second hunter was weakened");
        } finally { CareSession.leave(a); CareSession.leave(b); }
        t.succeed();
    }

    @GameTest(template="den_site",skyAccess=true,batch="threat_alerts",timeoutTicks=170)
    public static void warningSpacingAndEscalation(GameTestHelper t) {
        var p=join(t);
        var mine=p.blockPosition().east();
        if (!ThreatAlerts.mining(p,mine,false) || ThreatAlerts.mining(p,mine,false)
                || !ThreatAlerts.mining(p,mine,true) || ThreatAlerts.mining(p,mine,true)
                || ThreatAlerts.exposure(p) || !ThreatAlerts.spotted(threat(t,p,7),p)) {
            CareSession.leave(p);
            t.fail("mining escalation and actual target priority");
            return;
        }
        // Move clear while the warning expires. No continuously loaded target is necessary.
        p.setPos(t.absolutePos(ORIGIN.above(6)).getBottomCenter());
        t.runAfterDelay(121,()->{
            try {
                p.setPos(t.absolutePos(ORIGIN).getBottomCenter());
                ThreatAlerts.update(p); // Embedded players do not receive a normal connection tick.
                t.assertTrue(ThreatAlerts.activeSource(p)==-1 && ThreatAlerts.spotted(threat(t,p,8),p),
                        "target warning did not expire and reopen");
            } finally { CareSession.leave(p); }
            t.succeed();
        });
    }
}
