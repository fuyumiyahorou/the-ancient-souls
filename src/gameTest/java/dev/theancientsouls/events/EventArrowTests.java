package dev.theancientsouls.events;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.events.EventTestsFixture.Participant;
import dev.theancientsouls.expedition.Hunters;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.SpectralArrow;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class EventArrowTests {
    private EventArrowTests() {}

    @GameTest(template="empty",batch="event_arrow_traits",timeoutTicks=300)
    public static void materialAndAmmunitionSurviveRiftCounter(GameTestHelper t) {
        var end=t.getLevel().getServer().getLevel(Level.END);
        var chunk=EventTestsFixture.firingLane(t);
        t.startSequence().thenWaitUntil(()->{
            end.getChunkSource().addRegionTicket(TicketType.POST_TELEPORT,chunk,0,-1);
            end.getChunk(chunk.x,chunk.z);
            t.assertTrue(end.areEntitiesLoaded(chunk.toLong()),"waiting for End entity index");
        }).thenExecute(()->{
            try(var f=new EventTestsFixture(t,EventKind.DRIFT,chunk); var p=new Participant(f,"EventArcher")) {
                f.unlock();
                f.begin();
                PlayerState.setSkill(p,"agility",32);
                p.setPos(f.pos.west(6).getBottomCenter());
                for (boolean frost:new boolean[]{false,true})
                    for(boolean spectral:new boolean[]{false,true}) fire(f,p,frost,spectral);
            } finally { end.getChunkSource().removeRegionTicket(TicketType.POST_TELEPORT,chunk,0,-1); }
        }).thenSucceed();
    }

    private static ItemStack bow(boolean frost) {
        return Equipment.assemble(Fittings.core(frost ? "frost_iron_bow" : "bow"),
                new ItemStack(Items.STICK),new ItemStack(Items.STRING));
    }

    private static void fire(EventTestsFixture f,Participant p,boolean frost,boolean spectral) {
        var mob=(EnderMan)f.enemy();
        var t=f.t;
        var tag=" frost="+frost+" spectral="+spectral;
        AbstractArrow arrow=null;
        try {
            var source=bow(frost);
            t.assertTrue(source.getItem() instanceof BowItem && Equipment.deficit(p,source)==0,"bow prerequisites"+tag);
            p.setItemSlot(EquipmentSlot.MAINHAND,source);
            p.setItemSlot(EquipmentSlot.OFFHAND,new ItemStack(spectral ? Items.SPECTRAL_ARROW : Items.ARROW));
            float before=mob.getHealth();
            ((BowItem)source.getItem()).releaseUsing(source,f.world,p,source.getUseDuration(p)-18);
            var shots=f.world.getEntitiesOfClass(AbstractArrow.class,p.getBoundingBox().inflate(2),a->a.getOwner()==p);
            t.assertTrue(shots.size()==1 && p.getOffhandItem().isEmpty() && source.getDamageValue()>0,"bow did not fire"+tag);
            arrow=shots.getFirst();
            t.assertTrue((arrow instanceof SpectralArrow)==spectral && !arrow.isCritArrow()
                    && !mob.hasEffect(MobEffects.GLOWING) && !mob.hasEffect(MobEffects.MOVEMENT_SLOWDOWN)
                    && EventEncounters.shoot(arrow,mob),"wrong launch state"+tag);
            // Swap hands before flight. Both properties must come from the fired projectile.
            p.setItemSlot(EquipmentSlot.MAINHAND,bow(!frost));
            arrow.setPos(p.getX(),p.getEyeY(),p.getZ());
            arrow.setNoGravity(true);
            arrow.setDeltaMovement(3,0,0);
            var lane=p.getBoundingBox().minmax(mob.getBoundingBox()).inflate(.25);
            var possible=f.world.getEntities(p,lane,e->e.isPickable());
            t.assertTrue(possible.size()==1 && possible.getFirst()==mob,"unexpected firing lane "+possible);
            for(int i=0;i<4 && !arrow.isRemoved();i++) arrow.tick();
            var glow=mob.getEffect(MobEffects.GLOWING);
            var slow=mob.getEffect(MobEffects.MOVEMENT_SLOWDOWN);
            t.assertTrue(arrow.isRemoved() && Math.abs(before-mob.getHealth()-6)<.001
                    && mob.getPersistentData().getLong(Hunters.HUNTER+"_ready")==f.now()+100,
                    "arrow damage / cooldown"+tag+" hp="+before+"->"+mob.getHealth()+" arrow="+arrow.position()
                            +" removed="+arrow.isRemoved()+" damage="+arrow.getBaseDamage()+" mob="+mob+" lane="+possible
                            +" last="+p.getLastHurtMob()+" arrows="+mob.getArrowCount()+" hurt="+mob.hurtTime
                            +" "+mob.getPersistentData());
            t.assertTrue((frost ? slow!=null && slow.getAmplifier()==0 && slow.getDuration()==40 : slow==null)
                    && (spectral ? glow!=null && glow.getAmplifier()==0 && glow.getDuration()==200 : glow==null),
                    "ranged effects overwritten"+tag+" slow="+slow+" glow="+glow);
        } finally {
            if(arrow!=null) arrow.discard();
            mob.discard();
        }
    }
}
