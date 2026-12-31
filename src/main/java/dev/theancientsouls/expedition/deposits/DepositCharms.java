package dev.theancientsouls.expedition.deposits;

import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.core.PlayerState;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingFallEvent;
import net.neoforged.neoforge.registries.DeferredItem;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.expedition.deposits.ExpeditionDeposits.*;

@EventBusSubscriber(modid=MOD_ID)
public final class DepositCharms {
    private DepositCharms() {}

    private static boolean trigger(ServerPlayer player,DeferredItem<Item> charm) {
        if (!player.isAlive() || player.isSpectator() || player.isCreative()) return false;
        var data=PlayerState.permanent(player);
        String key="ready_"+charm.getId().getPath();
        long now=player.serverLevel().getGameTime();
        if (data.getLong(key)>now || !Accessories.wearsNeck(player,charm.getId())) return false;
        data.putLong(key,now+400);
        return true;
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void cushion(LivingFallEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || e.getDistance()<8 || e.getDamageMultiplier()<=0
                || !trigger(p,SKYHEART_CHARM)) return;
        e.setDistance(e.getDistance()-6);
        p.serverLevel().sendParticles(ParticleTypes.CLOUD,p.getX(),p.getY(),p.getZ(),14,.6,.1,.6,.03);
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void ward(LivingDamageEvent.Pre e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || !(e.getNewDamage()>=6)
                || e.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)
                || !(e.getSource().getEntity() instanceof Enemy) || e.getSource().getEntity().isAlliedTo(p)
                || !trigger(p,ANCIENT_WARD)) return;
        e.setNewDamage(e.getNewDamage()-Math.min(4,e.getNewDamage()*.25f));
        p.serverLevel().sendParticles(ParticleTypes.WAX_ON,p.getX(),p.getY(.5),p.getZ(),14,.35,.55,.35,.03);
    }
}
