package dev.theancientsouls.events;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import dev.theancientsouls.events.EventTestsFixture.Participant;
import dev.theancientsouls.trauma.Trauma;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.monster.MagmaCube;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.phys.Vec3;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class EventRetreatTests {
    private EventRetreatTests() {}

    @GameTest(template="empty",batch="event_camp_distance")
    public static void sphericalCampfireBoundary(GameTestHelper t) {
        try(var f=new EventTestsFixture(t,EventKind.HUNT); var p=new Participant(f,"EventCamp")) {
            f.unlock();
            f.begin();
            var mob=f.enemy();
            try {
                for (var diff:new BlockPos[]{new BlockPos(2,0,2),new BlockPos(0,2,0),new BlockPos(2,2,1),
                        new BlockPos(3,0,0),new BlockPos(3,0,1),new BlockPos(0,4,0),new BlockPos(-2,-2,-2)}) {
                    var fire=f.pos.offset(diff);
                    boolean inside=diff.distSqr(BlockPos.ZERO)<=9;
                    f.block(fire,Blocks.CAMPFIRE);
                    t.assertTrue(EventEncounters.retreat(mob,p)==inside,"campfire radius "+diff);
                    f.world.setBlock(fire,Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT,false),2);
                    t.assertTrue(!EventEncounters.retreat(mob,p),"cold campfire "+diff);
                    f.block(fire,Blocks.AIR);
                }
            } finally { mob.discard(); }
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="event_drift_momentum")
    public static void safeLedgePullRejectsJumpIceMomentumAndVoid(GameTestHelper t) {
        try(var f=new EventTestsFixture(t,EventKind.DRIFT); var p=new Participant(f,"EventEdge")) {
            f.unlock();
            f.begin();
            var pull=new Vec3(.2,0,0);
            p.setOnGround(true);
            p.setDeltaMovement(Vec3.ZERO);
            t.assertTrue(EventEncounters.safePull(f.world,p,pull),"solid flat runway");
            f.block(f.pos.east().below(),Blocks.BLUE_ICE);
            t.assertTrue(!EventEncounters.safePull(f.world,p,pull),"blue ice momentum");
            f.block(f.pos.east().below(),Blocks.STONE);
            p.setOnGround(false);
            p.setDeltaMovement(0,.42,0);
            t.assertTrue(!EventEncounters.safePull(f.world,p,pull),"jump");
            p.setDeltaMovement(Vec3.ZERO);
            t.assertTrue(!EventEncounters.safePull(f.world,p,pull),"apex");
            p.setOnGround(true);
            p.setDeltaMovement(.31,0,0);
            t.assertTrue(!EventEncounters.safePull(f.world,p,pull),"existing outward momentum beside void");
            p.setDeltaMovement(Vec3.ZERO);
            t.assertTrue(EventEncounters.safePull(f.world,p,pull),"stationary refusal after movement");
            f.block(f.pos.east().below(),Blocks.AIR);
            t.assertTrue(!EventEncounters.safePull(f.world,p,pull),"gap accepted");
            f.block(f.pos.east().below(),Blocks.STONE);
            t.assertTrue(EventEncounters.safePull(f.world,p,pull),"floor restoration");
        }
        t.succeed();
    }

    private static float health(Participant p) {
        float hp=0;
        for(int i=0;i<Trauma.count();i++) hp+=Trauma.hp(p,i);
        return hp;
    }

    @GameTest(template="empty",batch="event_tide_contact",timeoutTicks=300)
    public static void magmaContactAcrossCircle(GameTestHelper t) {
        try(var f=new EventTestsFixture(t,EventKind.TIDE); var p=new Participant(f,"EventContact")) {
            f.unlock();
            var w=f.begin();
            // Remove the vanilla 60-tick login shield before both samples.
            for(int i=0;i<61;i++) p.tick();
            var mob=(MagmaCube)f.enemy();
            try {
                var edge=f.pos.east(w.radius());
                f.world.getChunkAt(edge);
                f.block(edge.below(),Blocks.STONE);
                f.block(edge.east().below(),Blocks.STONE);
                mob.setPos(edge.getX()+.8,edge.getY(),edge.getZ()+.5);
                p.setPos(edge.getX()+1.2,edge.getY(),edge.getZ()+.5);
                p.invulnerableTime=0;
                float before=health(p);
                t.assertTrue(w.contains(mob.blockPosition()) && !w.contains(p.blockPosition())
                        && mob.getBoundingBox().intersects(p.getBoundingBox()) && mob.hasLineOfSight(p)
                        && EventEncounters.retreat(mob,p),"invalid contact across boundary");
                mob.playerTouch(p);
                t.assertTrue(health(p)==before && p.invulnerableTime==0,"magma touch damaged escaped player");
                p.setPos(edge.getX()+.4,edge.getY(),edge.getZ()+.5);
                t.assertTrue(w.contains(p.blockPosition()) && !EventEncounters.retreat(mob,p)
                        && mob.getBoundingBox().intersects(p.getBoundingBox()),"in-bounds control");
                mob.playerTouch(p);
                t.assertTrue(health(p)<before,"in-bounds touch caused no real wound");
            } finally { mob.discard(); }
        }
        t.succeed();
    }
}
