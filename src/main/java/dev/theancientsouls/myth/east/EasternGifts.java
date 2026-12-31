package dev.theancientsouls.myth.east;

import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.combat.Combat;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.myth.east.EasternMyths.Kind;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.myth.east.EasternMyths.Kind.*;

@EventBusSubscriber(modid=MOD_ID)
public final class EasternGifts {
    private static final String PAID=MOD_ID+":eastern_reward";
    private EasternGifts() {}

    /** Called only after valid participation and the server's single settlement claim. */
    static void award(EasternBeast mob) {
        if (!mob.isDeadOrDying() || !EasternTerritory.current(mob) || mob.getPersistentData().getBoolean(PAID)) return;
        mob.getPersistentData().putBoolean(PAID,true);
        var kind=mob.kind;
        mob.spawnAtLocation(kind.trophy.get());
        if (mob.getRandom().nextInt(5)==0) mob.spawnAtLocation(kind.pendant.get());
        if (mob.getRandom().nextFloat()<.4f) mob.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolder(kind.rune).ifPresent(holder->mob.spawnAtLocation(
                        EnchantedBookItem.createForEnchantment(new EnchantmentInstance(holder,1))));
    }

    @SubscribeEvent public static void ward(LivingIncomingDamageEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || !(e.getAmount()>0)) return;
        var source=e.getSource();
        if (source.is(DamageTypeTags.IS_FIRE) && Accessories.wearsNeck(p,PHOENIX.neck)) e.setAmount(e.getAmount()*.63f);
        else if (source.is(DamageTypeTags.IS_PROJECTILE) && Accessories.wearsNeck(p,XUANWU.neck)) e.setAmount(e.getAmount()*.7f);
        else if (p.isInWater() && Accessories.wearsNeck(p,JIAO.neck)) e.setAmount(e.getAmount()*.8f);
        else if (p.getY()<0 && source.getEntity()!=null && Accessories.wearsNeck(p,ZHU.neck)) e.setAmount(e.getAmount()*.83f);
    }

    @SubscribeEvent public static void blow(LivingIncomingDamageEvent e) {
        if (!(e.getSource().getDirectEntity() instanceof ServerPlayer p) || !e.getSource().is(DamageTypes.PLAYER_ATTACK)
                || !(e.getAmount()>0) || e.getEntity()==p) return;
        float bonus=p.isSprinting() && Accessories.wearsNeck(p,TIGER.neck)?2:0;
        var held=Combat.effectWeapon(p);
        if (!held.isEmpty() && !Equipment.broken(held)) {
            var runes=p.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
            var other=e.getEntity();
            if (p.isInWater() && runes.getHolder(JIAO.rune).filter(k->held.getEnchantmentLevel(k)>0).isPresent())
                bonus+=4;
            if (other.isOnFire() && runes.getHolder(PHOENIX.rune).filter(k->held.getEnchantmentLevel(k)>0).isPresent())
                bonus+=3;
            if (other.getArmorValue()>=12 && runes.getHolder(XUANWU.rune).filter(k->held.getEnchantmentLevel(k)>0).isPresent())
                bonus+=3;
        }
        if (bonus>0) e.setAmount(e.getAmount()+bonus);
    }

    @SubscribeEvent public static void impact(LivingDamageEvent.Post e) {
        if (!(e.getNewDamage()>0) || !e.getSource().is(DamageTypes.PLAYER_ATTACK)
                || !(e.getSource().getDirectEntity() instanceof ServerPlayer p)) return;
        var held=Combat.effectWeapon(p);
        if (held.isEmpty() || Equipment.broken(held)) return;
        var runes=p.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        if (runes.getHolder(TIGER.rune).filter(k->held.getEnchantmentLevel(k)>0).isPresent()
                && e.getEntity().getHealth()<e.getEntity().getMaxHealth()*.5f)
            p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,65,1));
        if (runes.getHolder(ZHU.rune).filter(k->held.getEnchantmentLevel(k)>0).isPresent())
            e.getEntity().addEffect(new MobEffectInstance(MobEffects.GLOWING,120,0),p);
    }

    @SubscribeEvent public static void tooltip(ItemTooltipEvent e) {
        var stack=e.getItemStack();
        var enchants=EnchantmentHelper.getEnchantmentsForCrafting(stack);
        for (var holder:enchants.keySet()) for (var k:Kind.values()) {
            if (holder.is(k.rune) && e.getToolTip().contains(Enchantment.getFullname(holder,enchants.getLevel(holder))))
                e.getToolTip().add(Component.translatable("tooltip."+MOD_ID+"."+k.rune.getPath()).withStyle(ChatFormatting.GOLD));
        }
    }
}
