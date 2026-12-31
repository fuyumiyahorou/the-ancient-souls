package dev.theancientsouls.illager.army;

import dev.theancientsouls.affinity.Affinity;
import dev.theancientsouls.illager.army.IllagerArmy.Unit;
import dev.theancientsouls.illager.raid.VillageSieges;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.monster.Vex;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ShieldItem;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityMobGriefingEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.illager.army.IllagerArmy.*;

@EventBusSubscriber(modid=MOD_ID)
public final class ArmyTactics {
    private static final String SUMMON=MOD_ID+":siege_caster";
    private ArmyTactics() {}

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void join(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel)) return;
        if (event.getEntity() instanceof Wolf wolf && unit(wolf)==Unit.HOUND)
            Affinity.markFaction(wolf,Affinity.ILLAGER);
        if (event.getEntity() instanceof Vex vex && vex.getOwner()!=null
                && VillageSieges.member(vex.getOwner()) && unit(vex.getOwner())==Unit.EVOKER) {
            vex.addTag(SUMMON);
            vex.getPersistentData().putUUID(SUMMON,vex.getOwner().getUUID());
        }
    }

    // Vanilla does not restore a vex's owner. Suspend during cross-chunk load ordering, never ticket the caster.
    @SubscribeEvent public static void summons(EntityTickEvent.Pre event) {
        if (!(event.getEntity() instanceof Vex vex) || !(vex.level() instanceof ServerLevel level)
                || !vex.getTags().contains(SUMMON)) return;
        var tag=vex.getPersistentData();
        if (!tag.hasUUID(SUMMON)) { vex.discard(); return; }
        var caster=level.getEntity(tag.getUUID(SUMMON));
        if (caster==null) {
            int absent=tag.getInt("ArmyAbsent")+1;
            tag.putInt("ArmyAbsent",absent);
            vex.setNoAi(true);
            if (absent>=100) vex.discard();
        } else if (!(caster instanceof Mob owner) || !owner.isAlive() || VillageSieges.retreating(owner)
                || !VillageSieges.member(owner) || unit(owner)!=Unit.EVOKER) vex.discard();
        else {
            if (tag.contains("ArmyAbsent")) { tag.remove("ArmyAbsent"); vex.setNoAi(false); }
            if (vex.getOwner()!=owner) vex.setOwner(owner);
        }
    }

    @SubscribeEvent public static void pet(PlayerInteractEvent.EntityInteract event) {
        if (event.getTarget() instanceof Wolf wolf && unit(wolf)==Unit.HOUND) event.setCanceled(true);
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void grief(EntityMobGriefingEvent event) {
        if (event.getEntity().getTags().contains(MEMBER)) event.setCanGrief(false);
    }

    private static boolean prey(LivingEntity target) {
        return target instanceof Player player && !player.isSpectator() && !player.isCreative()
                || target instanceof AbstractVillager || target instanceof IronGolem;
    }

    @SubscribeEvent public static void target(LivingChangeTargetEvent event) {
        var target=event.getNewAboutToBeSetTarget();
        if (target==null || !(event.getEntity() instanceof Mob mob)) return;
        if (mob.getTags().contains(MEMBER) && (Affinity.ILLAGER.matches(target) || mob instanceof Wolf && !prey(target)))
            event.setNewAboutToBeSetTarget(null);
    }

    @SubscribeEvent(priority=EventPriority.HIGH)
    public static void defend(LivingIncomingDamageEvent event) {
        if (!event.getEntity().getTags().contains(MEMBER) || !(event.getEntity() instanceof Mob mob)) return;
        if (event.getSource().getEntity() instanceof LivingEntity source && Affinity.ILLAGER.matches(source)) {
            event.setCanceled(true);
            return;
        }
        if (unit(mob)!=Unit.SHIELD || mob.isNoAi() || !(mob.getOffhandItem().getItem() instanceof ShieldItem)
                || event.getSource().is(DamageTypeTags.BYPASSES_SHIELD)) return;
        var source=event.getSource().getSourcePosition();
        if (source!=null && source.subtract(mob.position()).normalize().dot(mob.getLookAngle())>.35) {
            event.setAmount(event.getAmount()*.35f);
            mob.playSound(SoundEvents.SHIELD_BLOCK,.8f,1);
        }
    }

    @SubscribeEvent public static void tick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof Mob mob) || !(mob.level() instanceof ServerLevel level)
                || !mob.getTags().contains(MEMBER) || mob.isNoAi() || !mob.isAlive()) return;
        int clock=mob.tickCount+mob.getId();
        if (mob instanceof Wolf wolf && clock%20==0) {
            if (wolf.getTarget()==null) {
                double range=16*16;
                LivingEntity best=null;
                for (var foe:level.getEntitiesOfClass(LivingEntity.class,wolf.getBoundingBox().inflate(16),ArmyTactics::prey)) {
                    double d=wolf.distanceToSqr(foe);
                    if (d<range && wolf.canAttack(foe) && wolf.hasLineOfSight(foe)) {
                        best=foe;
                        range=d;
                    }
                }
                if (best!=null) wolf.setTarget(best);
            }
            var foe=wolf.getTarget();
            if (foe!=null && wolf.onGround() && wolf.hasLineOfSight(foe) && wolf.distanceToSqr(foe)<30
                    && wolf.distanceToSqr(foe)>6 && clock%60==0) {
                var leap=foe.position().subtract(wolf.position()).normalize().scale(.55);
                wolf.push(leap.x,.32,leap.z);
            }
        }
        if (clock%120!=0 || unit(mob)!=Unit.HEXER) return;
        var foe=mob.getTarget();
        if (foe!=null && foe.isAlive() && mob.distanceToSqr(foe)<=196 && mob.hasLineOfSight(foe)) {
            level.sendParticles(ParticleTypes.WITCH,foe.getX(),foe.getEyeY(),foe.getZ(),16,.45,.45,.45,.03);
            mob.playSound(SoundEvents.EVOKER_CAST_SPELL,.8f,1.3f);
            foe.addEffect(new MobEffectInstance(MobEffects.WEAKNESS,65,0),mob);
        }
    }
}
