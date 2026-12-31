package dev.theancientsouls.ecology;

import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent;
import net.neoforged.neoforge.event.entity.living.LivingConversionEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid = MOD_ID)
public final class Elites {
    public static final String ELITE = MOD_ID + ":elite";
    private static final String KIND = MOD_ID + ":elite_kind";
    private static final String ROLLED = MOD_ID + ":elite_checked";
    private static final String BOTH = MOD_ID + ":elite_vampire_webber";
    private static final String REGEN_AT = MOD_ID + ":elite_regen_at";
    private static final int RECOVERY_DELAY = 100, RECOVERY_INTERVAL = 40;
    private static final String STARS = MOD_ID + ":stars";
    private static final String REWARD_CHECKED = MOD_ID + ":champion_reward_checked";
    private static final String BOSS = MOD_ID + ":boss";
    private static final ResourceLocation BONUS = ResourceLocation.fromNamespaceAndPath(MOD_ID, "elite");
    private static final Map<Mob, MobEffectInstance> CONVERSION_EFFECTS = new WeakHashMap<>();

    private Elites() {}

    public enum Kind { NORMAL, VAMPIRE, WEBBER, FRENZY, CHAMPION, SENTINEL, REGENERATOR }

    /** The same affixes shown by the name and aura. No roll, loot or recovery deadline. */
    public static int badges(Mob mob) {
        var data=mob.getPersistentData();
        if (!data.getBoolean(ELITE)) return 0;
        int bits=switch (data.getString(KIND)) {
            case "VAMPIRE" -> 1;
            case "WEBBER" -> 2;
            case "REGENERATOR" -> 4;
            case "FRENZY" -> 8;
            case "CHAMPION" -> 16;
            default -> 0;
        };
        if ((bits & 3)!=0 && data.getBoolean(BOTH)) bits|=3;
        if (data.contains(REGEN_AT)) bits|=4;
        return bits;
    }

    public static int stars(Mob mob) {
        return (badges(mob)&16)==0 ? 0 : Math.clamp(mob.getPersistentData().getInt(STARS),1,5);
    }

    /** The original table, independent of the active world's overrides. */
    public static Kind classify(int roll) {
        return EliteRules.DEFAULTS.classify(roll);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onSpawn(FinalizeSpawnEvent event) {
        roll(event.getEntity(), event.getSpawnType(), EliteConfig.current());
    }

    static void roll(Mob mob, MobSpawnType source, EliteRules rules) {
        if (!(mob instanceof Enemy) || !(mob.level() instanceof ServerLevel level) || mob.getType() == EntityType.ENDER_DRAGON
                || mob.getType() == EntityType.WITHER || mob.getType() == EntityType.WARDEN
                || mob.getType() == EntityType.ELDER_GUARDIAN) return;
        if (!EliteRules.supports(source) || decided(mob)) return;
        // A cold-climate sentinel uses the stray's own bow AI, independently of random affixes.
        if (source == MobSpawnType.NATURAL && mob.getType() == EntityType.STRAY
                && level.getBiome(mob.blockPosition()).value().getBaseTemperature() < 0.15F
                && mob.getRandom().nextInt(8) == 0) {
            apply(mob, Kind.SENTINEL);
            return;
        }
        if (!rules.sources().contains(source)) {
            // A disabled source is final too, even if another spawn hook runs after a pack change.
            apply(mob, Kind.NORMAL);
            return;
        }
        int roll = mob.getRandom().nextInt(1000);
        Kind kind = rules.primary(roll, mob.getRandom());
        apply(mob, kind, rules.secondary(kind, mob.getRandom()));
    }

    private static boolean decided(Mob mob) {
        var data = mob.getPersistentData();
        return mob instanceof RimeLurker || data.getBoolean(ROLLED) || data.getBoolean(ELITE) || data.getBoolean(BOSS) || mob.getTags().contains(BOSS)
                || data.contains(dev.theancientsouls.expedition.Hunters.HUNTER);
    }

    static void apply(Mob mob, Kind kind) {
        apply(mob, kind, Kind.NORMAL);
    }

    private static void apply(Mob mob, Kind kind, Kind other) {
        if (decided(mob)) return;
        var data = mob.getPersistentData();
        data.putBoolean(ROLLED, true);
        if (kind == Kind.NORMAL) return;
        // Keep the on-hit affix in KIND and the legacy pair in BOTH. A regeneration
        // deadline alone marks passive recovery, so it can never activate an extra on-hit effect.
        if (kind == Kind.REGENERATOR && other != Kind.NORMAL) {
            kind = other;
            other = Kind.REGENERATOR;
        }
        boolean both = other == Kind.VAMPIRE || other == Kind.WEBBER;
        if (kind == Kind.REGENERATOR || other == Kind.REGENERATOR)
            data.putLong(REGEN_AT, mob.level().getGameTime() + RECOVERY_DELAY);
        data.putBoolean(ELITE, true);
        data.putString(KIND, kind.name());
        if (both) data.putBoolean(BOTH, true);
        var species = mob.getName().copy();
        String key = "elite." + MOD_ID + "." + (both ? "vampire_webber" : kind.name().toLowerCase(java.util.Locale.ROOT));
        if (other == Kind.REGENERATOR) key += "_regenerator";
        var title = Component.translatable(key, species);
        ChatFormatting color = ChatFormatting.AQUA;
        double health = 0.5;
        switch (kind) {
            case VAMPIRE, WEBBER, REGENERATOR -> {}
            case FRENZY -> {
                color = ChatFormatting.LIGHT_PURPLE;
                health = 1.0;
                boost(mob, Attributes.MOVEMENT_SPEED, .35);
                boost(mob, Attributes.ATTACK_DAMAGE, .5);
                mob.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, -1, 0, true, false));
            }
            case CHAMPION -> {
                int stars = 1;
                while (stars < 5 && mob.getRandom().nextInt(4) == 0) stars++;
                data.putInt(STARS, stars);
                title = Component.translatable(key, "★".repeat(stars), species);
                color = ChatFormatting.GOLD;
                health = stars * 0.75;
                boost(mob, Attributes.MOVEMENT_SPEED, stars * 0.05);
                boost(mob, Attributes.ATTACK_DAMAGE, stars * 0.15);
                mob.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, -1, 0, true, false));
            }
            case SENTINEL -> {
                title = Component.translatable(key);
                health = 1.25;
                mob.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, -1, 0, true, false));
            }
            default -> { return; }
        }
        boost(mob, Attributes.MAX_HEALTH, health);
        mob.setHealth(mob.getMaxHealth());
        mob.setCustomName(title.withStyle(color));
    }

    private static void boost(Mob mob, Holder<Attribute> attribute, double fraction) {
        var instance = mob.getAttribute(attribute);
        if (instance != null) instance.addOrReplacePermanentModifier(
            new AttributeModifier(BONUS, fraction, AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
    }

    private static boolean keepsIdentity(EntityType<?> from, EntityType<?> to) {
        return from == EntityType.SKELETON && to == EntityType.STRAY
                || from == EntityType.HUSK && to == EntityType.ZOMBIE
                || from == EntityType.ZOMBIE && to == EntityType.DROWNED
                || (from == EntityType.PIGLIN || from == EntityType.PIGLIN_BRUTE) && to == EntityType.ZOMBIFIED_PIGLIN
                || from == EntityType.HOGLIN && to == EntityType.ZOGLIN;
    }

    // Mob.convertTo discards the old mob and clears its effects before Post.
    // Keep only an active elite effect. A cancelled conversion must not retain the mob.
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void beforeConversion(LivingConversionEvent.Pre event) {
        if (!(event.getEntity() instanceof Mob mob) || !(mob.level() instanceof ServerLevel)
                || !keepsIdentity(mob.getType(), event.getOutcome())) return;
        CONVERSION_EFFECTS.remove(mob);
        String kind = mob.getPersistentData().getString(KIND);
        var active = Kind.FRENZY.name().equals(kind) ? mob.getEffect(MobEffects.FIRE_RESISTANCE)
                : Kind.CHAMPION.name().equals(kind) ? mob.getEffect(MobEffects.DAMAGE_RESISTANCE) : null;
        if (active != null && active.isInfiniteDuration()) CONVERSION_EFFECTS.put(mob, new MobEffectInstance(active));
    }

    // Hostile conversions transfer the name and equipment,
    // but not the roll behind them. Keep vanilla species attributes and add only our bonuses.
    @SubscribeEvent
    public static void afterConversion(LivingConversionEvent.Post event) {
        if (!(event.getEntity() instanceof Mob original) || !(original.level() instanceof ServerLevel)
                || !(event.getOutcome() instanceof Mob converted)
                || !keepsIdentity(original.getType(), converted.getType())) return;
        var effect = CONVERSION_EFFECTS.remove(original);
        var data = original.getPersistentData();
        if (decided(converted) || !data.getBoolean(ROLLED)) return;
        var next = converted.getPersistentData();
        next.putBoolean(ROLLED, true);
        if (!data.getBoolean(ELITE)) return;
        for (var key : java.util.List.of(ELITE, KIND, BOTH, REGEN_AT, STARS, REWARD_CHECKED)) {
            var value = data.get(key);
            if (value != null) next.put(key, value.copy());
        }
        for (var attribute : java.util.List.of(Attributes.MAX_HEALTH, Attributes.MOVEMENT_SPEED, Attributes.ATTACK_DAMAGE)) {
            var before = original.getAttribute(attribute);
            var after = converted.getAttribute(attribute);
            if (before == null || after == null) continue;
            var bonus = before.getModifier(BONUS);
            if (bonus != null) after.addOrReplacePermanentModifier(bonus);
        }
        converted.setHealth(original.getHealth());
        if (effect != null) converted.addEffect(effect);
    }

    @SubscribeEvent
    public static void hit(LivingDamageEvent.Post event) {
        if (event.getNewDamage() <= 0) return;
        if (event.getEntity() instanceof Mob victim && victim.level() instanceof ServerLevel level
                && victim.getPersistentData().contains(REGEN_AT))
            victim.getPersistentData().putLong(REGEN_AT, level.getGameTime() + RECOVERY_DELAY);
        if (!(event.getSource().getEntity() instanceof Mob attacker)
                || !(attacker.level() instanceof ServerLevel) || !attacker.isAlive()
                || attacker == event.getEntity()
                || event.getSource().is(DamageTypes.THORNS)) return;
        var data = attacker.getPersistentData();
        String kind = data.getString(KIND);
        if (!kind.equals(Kind.VAMPIRE.name()) && !kind.equals(Kind.WEBBER.name())) return;
        boolean both = data.getBoolean(BOTH);
        if (both || kind.equals(Kind.VAMPIRE.name())) {
            attacker.heal(Math.min(4f, event.getNewDamage() * .3f));
        }
        if ((both || kind.equals(Kind.WEBBER.name())) && attacker.getRandom().nextInt(3) == 0) {
            EliteEffects.ensnare(attacker, event.getEntity());
        }
    }

    @SubscribeEvent
    public static void championDrop(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof Mob mob) || !(mob.level() instanceof ServerLevel level)
                || !(event.getSource().getEntity() instanceof Player)
                || !level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DOMOBLOOT)
                || !Kind.CHAMPION.name().equals(mob.getPersistentData().getString(KIND))) return;
        var data = mob.getPersistentData();
        if (data.getBoolean(REWARD_CHECKED)) return;
        // Record unsuccessful draws too. A replay must not be a second chance.
        data.putBoolean(REWARD_CHECKED, true);
        int stars = Math.min(5, data.getInt(STARS));
        if (mob.getRandom().nextInt(5) >= stars) return;
        var pool = java.util.List.of(Enchantments.UNBREAKING, Enchantments.SHARPNESS, Enchantments.PROTECTION,
                Enchantments.POWER, Enchantments.EFFICIENCY);
        var key = pool.get(mob.getRandom().nextInt(pool.size()));
        var rune = level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolder(key).orElse(null);
        if (rune == null) return;
        var book = Items.ENCHANTED_BOOK.getDefaultInstance();
        var entries = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        entries.set(rune, Math.min(stars, rune.value().getMaxLevel()));
        EnchantmentHelper.setEnchantments(book, entries.toImmutable());
        event.getDrops().add(new ItemEntity(level, mob.getX(), mob.getY(), mob.getZ(), book));
    }

    static void regenerate(Mob mob, long now) {
        if (!mob.isAlive() || mob.getHealth() >= mob.getMaxHealth()) return;
        var data = mob.getPersistentData();
        if (!data.contains(REGEN_AT)) return;
        long ready = data.getLong(REGEN_AT);
        if (ready > now) {
            if (ready - now > RECOVERY_DELAY) data.putLong(REGEN_AT, now + RECOVERY_DELAY);
            return;
        }
        // Consume the interval before healing. Unloaded time never accrues a burst of extra heals.
        data.putLong(REGEN_AT, now + RECOVERY_INTERVAL);
        mob.heal(1F);
    }

    @SubscribeEvent
    public static void aura(EntityTickEvent.Post event) {
        if (event.getEntity() instanceof Mob victim && victim.tickCount % 10 == 0
                && victim instanceof Enemy && victim.level() instanceof ServerLevel server)
            regenerate(victim, server.getGameTime());
        if (event.getEntity() instanceof Mob mob && mob.tickCount % 6 == 0 && mob.level() instanceof ServerLevel level
                && mob.hasCustomName() && Kind.FRENZY.name().equals(mob.getPersistentData().getString(KIND))) {
            double spread = mob.getBbWidth() * .36;
            level.sendParticles(EliteEffects.FLAME.get(), mob.getX(), mob.getY(.38), mob.getZ(),
                    4, spread, mob.getBbHeight() * .23, spread, .012);
        }
    }
}
