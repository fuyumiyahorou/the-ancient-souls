package dev.theancientsouls.expedition;

import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.core.PlayerState;
import java.util.List;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingFallEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid = MOD_ID)
public final class ExpeditionCharms {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    public static final DeferredItem<Item> RIME = charm("rime_charm");
    public static final DeferredItem<Item> PYRE = charm("pyre_charm");
    public static final DeferredItem<Item> CHIME = charm("chime_charm");
    public static final DeferredItem<Item> SPIRE = charm("spire_charm");

    private ExpeditionCharms() {}

    private static DeferredItem<Item> charm(String name) {
        return ITEMS.registerItem(name, properties -> Accessories.neckCharm(properties, name));
    }

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent e) -> {
            if (e.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES)
                for (var charm : List.of(RIME, PYRE, CHIME, SPIRE)) e.accept(charm.get());
        });
    }

    // Per wearer and per effect. Moving a duplicate into the neck slot cannot reset the timer.
    private static boolean trigger(ServerPlayer p, DeferredItem<Item> charm, int seconds) {
        if (!p.isAlive() || p.isSpectator() || p.isCreative()) return false;
        var data = PlayerState.permanent(p);
        String key = "ready_" + charm.getId().getPath();
        long now = p.serverLevel().getGameTime();
        if (data.getLong(key) > now || !Accessories.wearsNeck(p, charm.getId())) return false;
        data.putLong(key, now + seconds * 20L);
        return true;
    }

    @SubscribeEvent
    public static void counter(LivingDamageEvent.Post e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || !(e.getNewDamage() > 0)
                || !(e.getSource().getEntity() instanceof Mob foe) || !(foe instanceof Enemy)
                || !foe.isAlive() || foe.isAlliedTo(p)) return;
        if (e.getSource().is(DamageTypeTags.IS_PROJECTILE)) {
            if (!trigger(p, SPIRE, 12)) return;
            foe.addEffect(new MobEffectInstance(MobEffects.GLOWING, 120), p);
            p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 80, 1));
        } else if (e.getSource().getDirectEntity() == foe && !e.getSource().is(DamageTypeTags.IS_EXPLOSION)
                && trigger(p, RIME, 8)) {
            foe.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60, 1), p);
            p.serverLevel().sendParticles(ParticleTypes.SNOWFLAKE, foe.getX(), foe.getY(.5), foe.getZ(),
                    12, .3, .4, .3, .03);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void rekindle(LivingDeathEvent e) {
        if (!(e.getEntity() instanceof Enemy) || !(e.getSource().getEntity() instanceof ServerPlayer p)
                || e.getEntity().isAlliedTo(p)) return;
        var vitals = PlayerState.vitals(p);
        float temperature = vitals.contains("temperature") ? vitals.getFloat("temperature") : 37f;
        if (!p.isOnFire() && p.getTicksFrozen() <= 0 && temperature >= 37f || !trigger(p, PYRE, 12)) return;
        p.clearFire();
        p.setTicksFrozen(0);
        if (temperature < 37f) vitals.putFloat("temperature", Math.min(37f, temperature + 1.5f));
        p.serverLevel().sendParticles(ParticleTypes.FLAME, p.getX(), p.getY(.5), p.getZ(), 12, .3, .4, .3, .03);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void land(LivingFallEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || e.getDistance() < 5 || e.getDamageMultiplier() <= 0
                || !trigger(p, CHIME, 10)) return;
        e.setDistance(e.getDistance() - 3);
        for (var mob : p.serverLevel().getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(4),
                m -> m instanceof Enemy && m.isAlive() && !m.isAlliedTo(p) && m.distanceToSqr(p) <= 16 && p.hasLineOfSight(m)))
            mob.knockback(.8, p.getX() - mob.getX(), p.getZ() - mob.getZ());
        p.serverLevel().sendParticles(ParticleTypes.CLOUD, p.getX(), p.getY(), p.getZ(), 18, 1, .1, 1, .04);
    }
}
