package dev.theancientsouls.traits;

import dev.theancientsouls.equipment.Honing;
import dev.theancientsouls.souls.Specialties;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.EnderMan;
import dev.theancientsouls.events.EventEncounters;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Arrow construction copies the weapon before durability loss. Never inspect the shooter's hands. */
@EventBusSubscriber(modid = MOD_ID)
public final class RangedTraits {
    static final int STEEL_PERCENT = 15, FROST_SECONDS = 2, EMBER_SECONDS = 5, RED_SECONDS = 8;
    private static final String SHOT = MOD_ID + ":shot_material";

    private RangedTraits() {}

    static int bonus(MaterialTraits.Trait trait) {
        return switch (trait) {
            case STEEL_SHOT -> STEEL_PERCENT;
            case DARK_STEEL_SHOT -> 30;
            case DARK_GOLD_SHOT -> 45;
            default -> 0;
        };
    }

    public static int damagePercent(ItemStack weapon) {
        var core = MaterialTraits.rangedCore(weapon);
        return core.isEmpty() ? 100 : damagePercent(core, MaterialTraits.trait(core));
    }

    // Both bonuses are relative to the original projectile base. Vanilla applies Power at impact.
    private static int damagePercent(ItemStack core, MaterialTraits.Trait trait) {
        return 100 + bonus(trait) + Honing.power(core);
    }

    // Specialties.aim records the skill deficit before this callback, including zero-tick transfers.
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void launched(EntityJoinLevelEvent event) {
        if (event.loadedFromDisk() || event.getLevel().isClientSide()
                || !(event.getEntity() instanceof AbstractArrow arrow) || arrow.tickCount != 0
                || !(arrow.getOwner() instanceof LivingEntity) || Specialties.restricted(arrow)) return;
        if (arrow.getPersistentData().contains(SHOT)) return;
        var core = MaterialTraits.rangedCore(arrow.getWeaponItem());
        if (core.isEmpty()) return;
        var trait = MaterialTraits.trait(core);
        int percent = damagePercent(core, trait);
        if (percent != 100) arrow.setBaseDamage(arrow.getBaseDamage() * (percent / 100.0));
        // Persist even the launch-only effects. A zero-tick arrow can be re-added after a transfer.
        switch (trait) {
            case STEEL_SHOT, DARK_STEEL_SHOT, DARK_GOLD_SHOT -> {
                arrow.getPersistentData().putString(SHOT, switch (trait) {
                    case DARK_STEEL_SHOT -> "dark_steel";
                    case DARK_GOLD_SHOT -> "dark_gold";
                    default -> "steel";
                });
            }
            case FROST_SHOT -> arrow.getPersistentData().putString(SHOT, "frost_iron");
            case WHITE_SHOT -> arrow.getPersistentData().putString(SHOT, "white_gold");
            case VIOLET_SHOT -> arrow.getPersistentData().putString(SHOT, "violet_steel");
            case VIOLET_GOLD_SHOT -> arrow.getPersistentData().putString(SHOT, "violet_gold");
            case EMBER_SHOT, RED_SHOT -> {
                // Vanilla ignition keeps the longer remaining time (Flame has already run).
                // Water, successful impact and failed-hit rollback stay with AbstractArrow.
                boolean gold = trait == MaterialTraits.Trait.RED_SHOT;
                arrow.igniteForSeconds(gold ? RED_SECONDS : EMBER_SECONDS);
                arrow.getPersistentData().putString(SHOT, gold ? "red_gold" : "ember_steel");
            }
            case NONE -> {
                if (percent != 100) arrow.getPersistentData().putString(SHOT, "trained");
            }
            default -> {}
        }
    }

    @SubscribeEvent
    public static void landed(LivingDamageEvent.Post event) {
        if (event.getNewDamage() <= 0 || event.getEntity().level().isClientSide()
                || !event.getSource().is(DamageTypes.ARROW)
                || !(event.getSource().getDirectEntity() instanceof AbstractArrow arrow)
                || Specialties.restricted(arrow)) return;
        // A piercing shot can affect multiple targets. Vanilla merges durations without adding them.
        var target = event.getEntity();
        var source = event.getSource().getEntity();
        String material = arrow.getPersistentData().getString(SHOT);
        switch (material) {
            case "frost_iron", "white_gold" -> {
                int seconds = material.equals("white_gold") ? MaterialTraits.GOLD_EFFECT_SECONDS : FROST_SECONDS;
                target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, seconds * 20), source);
            }
            case "violet_steel", "violet_gold" -> {
                // Respect the current shooter after deflection. Orphan arrows cannot establish allegiance.
                if (source instanceof LivingEntity shooter && shooter == arrow.getOwner())
                    MaterialTraits.shock(shooter, target, material.equals("violet_gold")
                            ? MaterialTraits.GOLD_EFFECT_SECONDS : MaterialTraits.SHOCK_SECONDS);
            }
            case "red_gold" -> {
                // Vanilla always ignites a struck entity for five seconds, regardless of arrow lifetime.
                if (arrow.isOnFire() && !target.fireImmune() && (target.getType() != EntityType.ENDERMAN
                        || target instanceof EnderMan walker && EventEncounters.shoot(arrow,walker)))
                    target.igniteForSeconds(RED_SECONDS);
            }
            default -> {}
        }
    }
}
