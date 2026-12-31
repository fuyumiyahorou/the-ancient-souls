package dev.theancientsouls.myth.west.beasts;

import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.myth.west.beasts.WesternBeasts.Kind;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid=MOD_ID)
public final class WesternRelics {
    private WesternRelics() {}
    private static final String NEXT=MOD_ID+":west_rune";
    private static final Kind[] KINDS=Kind.values();

    @SubscribeEvent public static void ward(LivingIncomingDamageEvent e) {
        if (!(e.getEntity() instanceof Player p) || p.level().isClientSide || !p.isAlive() || p.isSpectator()
                || e.getAmount()<=0 || e.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)
                || !(e.getSource().getEntity() instanceof Enemy foe)) return;
        for (var k:KINDS) if (Accessories.wearsNeck(p,k.charm.getId())) {
            boolean protects=switch (k) {
                case CHIMERA -> p.isOnFire();
                case HYDRA -> p.hasEffect(MobEffects.POISON);
                case LEVIATHAN -> p.isUnderWater();
                case CYCLOPS -> e.getSource().is(DamageTypeTags.IS_PROJECTILE);
                case MEDUSA -> p.hasEffect(MobEffects.MOVEMENT_SLOWDOWN);
                case MINOTAUR -> p.isSprinting();
                case KRAKEN -> p.getAirSupply()<p.getMaxAirSupply()/2;
                case CERBERUS -> p.level().dimension()==net.minecraft.world.level.Level.NETHER;
            };
            if (protects) e.setAmount(e.getAmount()*.82f);
            return;
        }
    }

    /** Called only for Combat's accepted primary hit. The passed stack can be the off hand. */
    public static void strike(ServerPlayer p,LivingEntity victim,ItemStack weapon) {
        if (!(victim instanceof Enemy) || victim.level()!=p.level() || !p.isAlive() || p.isCreative()
                || p.isSpectator() || p.isAlliedTo(victim) || victim.isAlliedTo(p)
                || weapon.isEmpty() || !weapon.isEnchanted() || Equipment.broken(weapon)) return;
        var data=PlayerState.permanent(p);
        long now=p.serverLevel().getServer().overworld().getGameTime();
        if (now<data.getLong(NEXT)) return;
        var registry=p.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        for (var k:KINDS) {
            var rune=registry.getHolder(k.rune);
            if (rune.isEmpty() || weapon.getEnchantmentLevel(rune.get())<=0) continue;
            data.putLong(NEXT,now+80);
            switch (k) {
                case CHIMERA -> {
                    victim.igniteForSeconds(2);
                    victim.addEffect(new MobEffectInstance(MobEffects.WEAKNESS,40,0),p);
                }
                case HYDRA -> victim.addEffect(new MobEffectInstance(MobEffects.POISON,70,0),p);
                case LEVIATHAN -> {
                    p.setAirSupply(Math.min(p.getAirSupply()+60,p.getMaxAirSupply()));
                    p.addEffect(new MobEffectInstance(MobEffects.DOLPHINS_GRACE,50,0),p);
                }
                case CYCLOPS -> victim.addEffect(new MobEffectInstance(MobEffects.WEAKNESS,50,1),p);
                case MEDUSA -> victim.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,35,3),p);
                case MINOTAUR -> p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,50,1),p);
                case KRAKEN -> p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE,35,0),p);
                case CERBERUS -> {
                    victim.igniteForSeconds(4);
                    p.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE,60,0),p);
                }
            }
            return;
        }
    }

    @SubscribeEvent public static void hint(ItemTooltipEvent event) {
        var stack=event.getItemStack();
        if (!stack.isEnchanted() && !stack.has(DataComponents.STORED_ENCHANTMENTS)) return;
        var stored=stack.getOrDefault(DataComponents.STORED_ENCHANTMENTS,ItemEnchantments.EMPTY);
        for (var k:KINDS) if (stored.keySet().stream().anyMatch(key->key.is(k.rune))
                || stack.getTagEnchantments().keySet().stream().anyMatch(key->key.is(k.rune)))
            event.getToolTip().add(Component.translatable("tooltip."+MOD_ID+"."+k.rune.location().getPath()));
    }
}
