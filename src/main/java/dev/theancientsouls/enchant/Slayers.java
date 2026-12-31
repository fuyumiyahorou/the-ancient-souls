package dev.theancientsouls.enchant;

import dev.theancientsouls.affinity.Affinity;
import dev.theancientsouls.combat.Combat;
import dev.theancientsouls.souls.Specialties;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** The two vanilla entries keep their IDs but no longer add vanilla damage.
 * Use the attack source's item, including off-hand attacks and arrows already in flight. */
@EventBusSubscriber(modid=MOD_ID)
public final class Slayers {
    private Slayers() {}
    private static final String ROCKET_ID=MOD_ID+":slayer", ROCKET_LEVEL=MOD_ID+":slayer_level";
    private record Effect(Affinity target, float perLevel) {}
    private static final Map<String,Effect> EFFECTS=effects();

    private static Map<String,Effect> effects() {
        var ids=new HashMap<String,Effect>();
        for (var affinity:Affinity.values()) {
            String suffix=affinity.name().toLowerCase(Locale.ROOT)+"_slayer";
            String root=switch (affinity) {
                case CURSE -> "minecraft:smite";
                case NATURE -> "minecraft:bane_of_arthropods";
                default -> MOD_ID+":"+suffix;
            };
            ids.put(root,new Effect(affinity,2.5f));
            ids.put(MOD_ID+":advanced_"+suffix,new Effect(affinity,3.125f));
            ids.put(MOD_ID+":pinnacle_"+suffix,new Effect(affinity,3.75f));
        }
        return Map.copyOf(ids);
    }

    static boolean isSlayer(String id) { return EFFECTS.containsKey(id); }

    private record Strike(String id,int level) {
        float bonus(LivingEntity victim) {
            var effect=EFFECTS.get(id);
            return effect!=null && level>0 && level<=255 && effect.target.matches(victim)
                    ? effect.perLevel*level : 0;
        }
    }

    @Nullable
    private static Strike strike(@Nullable ItemStack weapon,LivingEntity attackerOrVictim) {
        if (weapon==null || weapon.isEmpty()) return null;
        var lookup=attackerOrVictim.registryAccess().registryOrThrow(Registries.ENCHANTMENT).asLookup();
        Strike result=null;
        for (var entry:weapon.getAllEnchantments(lookup).entrySet()) {
            var key=entry.getKey();
            String id=key.getRegisteredName();
            if (!isSlayer(id)) continue;
            // A malformed or command-created stack may contain conflicting slayers.
            // Never sum them or pick a different one depending on the target.
            if (result!=null || !key.value().isSupportedItem(weapon)) return null;
            result=new Strike(id,entry.getIntValue());
        }
        return result;
    }

    public static float bonus(@Nullable ItemStack weapon,LivingEntity target) {
        var strike=strike(weapon,target);
        return strike==null ? 0 : strike.bonus(target);
    }

    // Rockets, unlike arrows, store no weapon. Capture only the effective enchantment at launch.
    public static void launched(FireworkRocketEntity rocket,LivingEntity shooter,ItemStack crossbow) {
        var strike=strike(crossbow,shooter);
        if (strike==null) return;
        var tag=rocket.getPersistentData();
        tag.putString(ROCKET_ID,strike.id);
        tag.putInt(ROCKET_LEVEL,strike.level);
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void incoming(LivingIncomingDamageEvent event) {
        var target=event.getEntity();
        if (target.level().isClientSide || event.getAmount()<=0) return;
        var source=event.getSource();
        var direct=source.getDirectEntity();
        if (target==source.getEntity() || direct instanceof net.minecraft.world.entity.projectile.Projectile shot
                && Specialties.restricted(shot)) return;
        float extra;
        if (direct instanceof FireworkRocketEntity rocket && source.is(DamageTypes.FIREWORKS)) {
            var tag=rocket.getPersistentData();
            if (!tag.contains(ROCKET_ID)) return;
            extra=new Strike(tag.getString(ROCKET_ID),tag.getInt(ROCKET_LEVEL)).bonus(target);
        } else if (direct instanceof AbstractArrow && (source.is(DamageTypes.ARROW) || source.is(DamageTypes.TRIDENT))
                || direct instanceof LivingEntity && (source.is(DamageTypes.PLAYER_ATTACK)
                || source.is(DamageTypes.MOB_ATTACK) || source.is(DamageTypes.MOB_ATTACK_NO_AGGRO))) {
            extra=bonus(direct instanceof LivingEntity attacker ? Combat.effectWeapon(attacker) : source.getWeaponItem(),target);
        } else return;
        if (extra>0) event.setAmount(event.getAmount()+extra);
    }
}
