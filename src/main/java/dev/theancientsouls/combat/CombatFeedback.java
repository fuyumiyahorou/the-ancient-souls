package dev.theancientsouls.combat;

import dev.theancientsouls.equipment.EquippedRunes;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Cues originate from successful server actions. Nearby players hear the same result. */
@EventBusSubscriber(modid=MOD_ID)
public final class CombatFeedback {
    private CombatFeedback() {}

    private static void play(ServerPlayer p,Vec3 at,SoundEvent sound,float volume,float pitch,
                             ParticleOptions particle,int count) {
        var level=p.serverLevel();
        level.playSound(null,at.x,at.y,at.z,sound,p.getSoundSource(),volume,pitch);
        level.sendParticles(particle,at.x,at.y,at.z,count,.16,.13,.16,.045);
    }

    static void block(ServerPlayer p,boolean precise) {
        var at=p.getEyePosition().add(p.getLookAngle().scale(.7)).add(0,-.25,0);
        if (precise) play(p,at,SoundEvents.AMETHYST_BLOCK_CHIME,.95f,1.35f,ParticleTypes.TOTEM_OF_UNDYING,7);
        // Vanilla already broadcasts SHIELD_BLOCK, including guarded swords.
        else p.serverLevel().sendParticles(ParticleTypes.CRIT,at.x,at.y,at.z,3,.14,.13,.14,.03);
    }

    static void dodge(ServerPlayer p) {
        play(p,p.position().add(0,.12,0),SoundEvents.BREEZE_JUMP,.4f,1.55f,ParticleTypes.CLOUD,5);
    }

    static void hit(ServerPlayer p,LivingEntity target,Stroke stroke,boolean heavy) {
        var at=target.getBoundingBox().getCenter();
        if (heavy) play(p,at,SoundEvents.PLAYER_ATTACK_STRONG,.8f,.65f,ParticleTypes.CRIT,10);
        else if (stroke.finisher()) play(p,at,SoundEvents.PLAYER_ATTACK_SWEEP,.48f,1.35f,ParticleTypes.CRIT,5);
    }

    @SubscribeEvent
    public static void breach(LivingDamageEvent.Post event) {
        if (!(event.getSource().getDirectEntity() instanceof ServerPlayer p) || event.getNewDamage()<=0
                || event.getReduction(DamageContainer.Reduction.ARMOR)<=0) return;
        var item=event.getSource().getWeaponItem();
        if (item!=null && EquippedRunes.level(item,Enchantments.BREACH)>0)
            play(p,event.getEntity().getBoundingBox().getCenter(),SoundEvents.ITEM_BREAK,.55f,.8f,ParticleTypes.ELECTRIC_SPARK,6);
    }
}
