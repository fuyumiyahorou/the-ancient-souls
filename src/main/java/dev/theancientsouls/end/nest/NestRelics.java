package dev.theancientsouls.end.nest;

import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.EquippedRunes;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.level.GameRules;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingKnockBackEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid=MOD_ID)
public final class NestRelics {
    public static final ResourceKey<Enchantment> ANCHOR=ResourceKey.create(Registries.ENCHANTMENT,VoidNests.id("void_anchor"));
    private static final String RECOVERY="hollow_pendant_ready";

    private NestRelics() {}

    private static boolean meat(ItemEntity item) {
        var id=BuiltInRegistries.ITEM.getKey(item.getItem().getItem());
        return id.equals(VoidNests.id("drake_meat")) || id.equals(VoidNests.id("cooked_drake_meat"));
    }

    static void drop(VoidDragon dragon,LivingDropsEvent event,boolean cleared) {
        // Vanilla has already rolled the meat. Apply the same one-shot claim as the nest trophies.
        boolean eligible=cleared && !event.isCanceled() && dragon.level().getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT);
        if (!eligible || dragon.ancient()) event.getDrops().removeIf(NestRelics::meat);
        if (!eligible) return;
        if (!dragon.ancient()) {
            event.getDrops().stream().filter(NestRelics::meat).forEach(item->settleAtNest(dragon,item));
            reward(dragon,event,VoidNests.SCALE.toStack(2+dragon.getRandom().nextInt(2)));
            return;
        }
        reward(dragon,event,VoidNests.FANG.toStack());
        dragon.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolder(ANCHOR)
                .ifPresent(key->reward(dragon,event,EnchantedBookItem.createForEnchantment(new EnchantmentInstance(key,1))));
    }

    private static void reward(VoidDragon dragon,LivingDropsEvent event,ItemStack stack) {
        var home=dragon.home();
        var item=new ItemEntity(dragon.level(),home.getX()+.5,home.getY()+.65,home.getZ()+.5,stack);
        settleAtNest(dragon,item);
        item.setDefaultPickUpDelay();
        event.getDrops().add(item);
    }

    private static void settleAtNest(VoidDragon dragon,ItemEntity item) {
        // Flight paths can leave the cliff edge. The spoils settle inside the nest.
        var home=dragon.home();
        item.setPos(home.getX()+.5,home.getY()+.65,home.getZ()+.5);
        item.setDeltaMovement(0,0,0);
        item.setNoGravity(true);
    }

    @SubscribeEvent public static void settle(LivingKnockBackEvent event) {
        var actor=event.getEntity();
        if (!actor.level().isClientSide() && actor.onGround() && event.getStrength()>0
                && EquippedRunes.level(actor.getItemBySlot(EquipmentSlot.FEET),ANCHOR)>0)
            event.setStrength(event.getStrength()*.5f);
    }

    @SubscribeEvent public static void free(PlayerTickEvent.Pre event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !p.isAlive() || p.isSpectator()
                || !p.hasEffect(MobEffects.LEVITATION) || !Accessories.wearsNeck(p,VoidNests.PENDANT.getId())) return;
        long now=p.serverLevel().getServer().overworld().getGameTime();
        var state=PlayerState.permanent(p);
        if (state.getLong(RECOVERY)>now || !p.removeEffect(MobEffects.LEVITATION)) return;
        state.putLong(RECOVERY,now+400);
        p.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING,80));
    }

    @SubscribeEvent public static void tooltip(ItemTooltipEvent event) {
        var runes=event.getItemStack().getTagEnchantments();
        for (var rune:runes.keySet())
            if (rune.is(ANCHOR)) event.getToolTip().add(Component.translatable("tooltip."+MOD_ID+".void_anchor")
                    .withStyle(ChatFormatting.DARK_AQUA));
    }
}
