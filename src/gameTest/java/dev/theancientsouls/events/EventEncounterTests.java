package dev.theancientsouls.events;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import dev.theancientsouls.events.EventTestsFixture.Participant;
import dev.theancientsouls.expedition.Hunters;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class EventEncounterTests {
    private EventEncounterTests() {}

    private static void shelter(EventTestsFixture f,Mob mob) {
        var wall=f.pos.north(3);
        var cache=wall.east();
        var farm=wall.west().below();
        f.block(wall,Blocks.GLASS);
        f.block(cache,Blocks.BARREL);
        f.block(farm,Blocks.FARMLAND);
        f.block(farm.above(),Blocks.WHEAT);
        var barrel=(BarrelBlockEntity)f.world.getBlockEntity(cache);
        var stock=new ItemStack(Items.GOLD_INGOT,17);
        barrel.setItem(2,stock.copy());
        f.t.assertTrue(!EventHooks.canEntityGrief(f.world,mob),"event enemy griefing enabled");
        Blocks.FARMLAND.fallOn(f.world,f.world.getBlockState(farm),farm,mob,2);
        var at=wall.getCenter();
        f.world.explode(mob,at.x,at.y,at.z,1.2f,true,Level.ExplosionInteraction.BLOCK);
        f.t.assertTrue(f.world.getBlockState(wall).is(Blocks.GLASS) && f.world.getBlockState(farm).is(Blocks.FARMLAND)
                && f.world.getBlockState(farm.above()).is(Blocks.WHEAT)
                && f.world.getBlockEntity(cache)==barrel && ItemStack.matches(barrel.getItem(2),stock)
                && f.world.getBlockState(wall.above()).isAir(),"camp damage "+f.kind);
        barrel.clearContent();
    }

    private static void mountain(EventTestsFixture f,Participant p,Mob mob) {
        mob.setTarget(p);
        f.t.assertTrue(mob.getTarget()==p,"no pursuit");
        f.block(f.pos.west(2),Blocks.CAMPFIRE);
        EventEncounters.tick(new EntityTickEvent.Pre(mob));
        mob.setTarget(p);
        f.t.assertTrue(EventEncounters.retreat(mob,p) && mob.getTarget()==null,"campfire reacquisition");
        f.block(f.pos.west(2),Blocks.AIR);
        p.setPos(f.pos.atY(95).getBottomCenter());
        f.t.assertTrue(EventEncounters.retreat(mob,p),"lowland pursuit");
        Participant.moveToSite(p,f);
        f.t.assertTrue(!EventEncounters.retreat(mob,p),"camp immunity persisted");
    }

    private static void tide(EventTestsFixture f,Participant p) {
        f.t.assertTrue(EventEncounters.heat(p)==8,"missing exposed heat");
        f.block(f.pos.above(3),Blocks.STONE);
        f.t.assertTrue(EventEncounters.heat(p)==0,"roof ignored");
        f.block(f.pos.above(3),Blocks.AIR);
        p.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE,100));
        f.t.assertTrue(EventEncounters.heat(p)==0,"fire resistance ignored");
        p.removeEffect(MobEffects.FIRE_RESISTANCE);
        f.t.assertTrue(EventEncounters.heat(p)==8,"protection remained");
    }

    private static void drift(EventTestsFixture f,Participant p,EnderMan mob) {
        f.t.assertTrue(EventEncounters.safePull(f.world,p,new Vec3(.2,0,0))
                && !EventEncounters.safePull(f.world,p,new Vec3(0,0,1)),"pull accepted void or refused floor");
        var arrow=new Arrow(f.world,p,new ItemStack(Items.ARROW),null);
        arrow.setDeltaMovement(3,0,0);
        f.t.assertTrue(!EventEncounters.shoot(arrow,mob) && !arrow.isRemoved(),"close arrow bypass");
        p.setPos(f.pos.west(6).getBottomCenter());
        f.block(f.pos.above(),Blocks.STONE);
        f.block(f.pos.above(2),Blocks.STONE);
        f.t.assertTrue(!p.hasLineOfSight(mob) && !EventEncounters.shoot(arrow,mob),"obstructed arrow");
        f.block(f.pos.above(),Blocks.AIR);
        f.block(f.pos.above(2),Blocks.AIR);
        arrow.setNoGravity(true);
        arrow.setPos(p.getX(),p.getEyeY(),p.getZ());
        var lane=p.getBoundingBox().minmax(mob.getBoundingBox()).inflate(.25);
        f.t.assertTrue(f.world.addFreshEntity(arrow) && p.hasLineOfSight(mob)
                && f.world.getEntitiesOfClass(EnderMan.class,lane).contains(mob),
                "missing firing lane or untracked target "+lane);
        float before=mob.getHealth();
        var possible=f.world.getEntities(p,lane,e->e.isPickable());
        f.t.assertTrue(possible.size()==1 && possible.getFirst()==mob,"unexpected firing lane "+possible);
        try {
            for (int i=0;i<4 && !arrow.isRemoved();i++) arrow.tick();
            f.t.assertTrue(arrow.isRemoved() && mob.getHealth()<before
                    && mob.getPersistentData().getLong(Hunters.HUNTER+"_ready")>f.now(),
                    "flight missed or did not interrupt: arrow="+arrow.position()+" removed="+arrow.isRemoved()
                            +" owner="+(arrow.getOwner()==p)+" hp="+before+"->"+mob.getHealth()+" dist="+p.distanceTo(mob)
                            +" now="+f.now()+" line="+p.hasLineOfSight(mob)+" target="+mob+" lane="+possible
                            +" last="+p.getLastHurtMob()+" arrows="+mob.getArrowCount()+" hurt="+mob.hurtTime+" "+mob.getPersistentData());
        } finally { arrow.discard(); }
        Participant.moveToSite(p,f);
    }

    private static void encounter(GameTestHelper t, EventKind kind) {
        try(var f=new EventTestsFixture(t,kind,EventTestsFixture.firingLane(t)); var p=new Participant(f,"EventChallenger")) {
            f.unlock();
            if (kind==EventKind.DRIFT) {
                f.block(f.pos.north(3),Blocks.END_GATEWAY);
                t.assertTrue(!WorldEvents.start(f.world,f.pos,kind),"event beside gateway");
                f.block(f.pos.north(3),Blocks.AIR);
            }
            t.assertTrue(WorldEvents.start(f.world,f.pos,kind),"no warning "+kind);
            var pre=f.spawn(MobSpawnType.NATURAL);
            t.assertTrue(EventEncounters.id(pre)==0 && EventEncounters.heat(p)==0,"pre-warning hazard");
            f.activate();
            EventEncounters.tick(new EntityTickEvent.Pre(pre));
            t.assertTrue(EventEncounters.id(pre)==0,"old mob adopted");
            pre.discard();
            var summoned=f.spawn(MobSpawnType.COMMAND);
            t.assertTrue(EventEncounters.id(summoned)==0,"summoned event mob");
            summoned.discard();
            var mob=f.enemy();
            try {
                t.assertTrue(!EventEncounters.retreat(mob,p),"no pursuit in bounds "+kind);
                switch(kind) {
                    case HUNT -> mountain(f,p,mob);
                    case TIDE -> tide(f,p);
                    case DRIFT -> drift(f,p,(EnderMan)mob);
                }
                mob.setTarget(p);
                p.setPos(f.pos.east(98).getBottomCenter());
                EventEncounters.tick(new EntityTickEvent.Pre(mob));
                t.assertTrue(EventEncounters.retreat(mob,p) && mob.getTarget()==null && EventEncounters.heat(p)==0,
                        "retreat failed "+kind);
                shelter(f,mob);
                Participant.moveToSite(p,f);
                var reward=WorldEvents.rules().reward(kind);
                mob.invulnerableTime=0;
                t.assertTrue(mob.hurt(f.world.damageSources().playerAttack(p),1000) && mob.isDeadOrDying(),
                        "kill failed "+kind);
                t.assertTrue(f.data().claimed.contains(p.getUUID())
                        && p.getInventory().countItem(reward.getItem())==reward.getCount(),"solo reward "+kind);
                WorldEvents.stop(f.world);
                t.assertTrue(EventEncounters.heat(p)==0 && WorldEvents.snapshot(p).isEmpty(),"stale environment");
            } finally { mob.discard(); }
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="event_mountain")
    public static void nightPursuitAndCamp(GameTestHelper t) { encounter(t,EventKind.HUNT); }

    @GameTest(template="empty",batch="event_tide",timeoutTicks=300)
    public static void shelterAndHeat(GameTestHelper t) { encounter(t,EventKind.TIDE); }

    @GameTest(template="empty",batch="event_drift",timeoutTicks=300)
    public static void rangedCounterAndLedges(GameTestHelper t) {
        // Collision queries need a visible entity section, not only a generated terrain chunk.
        var end=t.getLevel().getServer().getLevel(Level.END);
        var chunk=EventTestsFixture.firingLane(t);
        t.startSequence().thenWaitUntil(()->{
            end.getChunkSource().addRegionTicket(TicketType.POST_TELEPORT,chunk,0,-1);
            end.getChunk(chunk.x,chunk.z);
            t.assertTrue(end.areEntitiesLoaded(chunk.toLong()),"waiting for End collision index");
        }).thenExecute(()->{
            try { encounter(t,EventKind.DRIFT); }
            finally { end.getChunkSource().removeRegionTicket(TicketType.POST_TELEPORT,chunk,0,-1); }
        });
    }
}
