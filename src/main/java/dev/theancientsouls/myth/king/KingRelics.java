package dev.theancientsouls.myth.king;

import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.combat.Combat;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.expedition.SealDrop;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid=MOD_ID)
public final class KingRelics {
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(MOD_ID);
    private static final ResourceLocation CHARM=ResourceLocation.fromNamespaceAndPath(MOD_ID,"triune_pendant");
    private static final ResourceLocation RUNE=ResourceLocation.fromNamespaceAndPath(MOD_ID,"threefold_edge");
    private static final String LAST=MOD_ID+":triune_last",COUNT=MOD_ID+":triune_count";
    static final DeferredItem<Item> SCALE=ITEMS.registerSimpleItem("triune_scale",new Item.Properties().fireResistant());
    static final DeferredItem<Item> PENDANT=ITEMS.registerItem(CHARM.getPath(),p->Accessories.neckCharm(p,CHARM.getPath()));
    private KingRelics() {}
    static void register(IEventBus bus) {
        ITEMS.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent e)->{
            if (e.getTabKey()==CreativeModeTabs.INGREDIENTS) e.accept(SCALE.get());
            if (e.getTabKey()==CreativeModeTabs.TOOLS_AND_UTILITIES) e.accept(PENDANT.get());
        });
    }
    static void reward(Mob mob,int stage) {
        if (mob instanceof DragonKing && mob.level() instanceof ServerLevel level)
            SealDrop.place(level,mob,null,new ItemStack(SCALE.get(),3+mob.getRandom().nextInt(3)));
    }
    @SubscribeEvent public static void ward(LivingIncomingDamageEvent e) {
        var source=e.getSource();
        if (e.getEntity() instanceof ServerPlayer p && (source.is(DamageTypeTags.IS_FIRE)
                || source.is(DamageTypes.LIGHTNING_BOLT) || source.is(DamageTypes.FREEZE)
                || source.getEntity() instanceof DragonKing) && Accessories.wearsNeck(p,CHARM))
            e.setAmount(e.getAmount()*.72f);
    }
    @SubscribeEvent public static void pulse(LivingDamageEvent.Post e) {
        if (e.getNewDamage()<=0 || !e.getSource().is(DamageTypes.PLAYER_ATTACK)
                || !(e.getSource().getDirectEntity() instanceof ServerPlayer p)) return;
        var item=Combat.effectWeapon(p);
        if (item.isEmpty() || Equipment.broken(item) || p.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolder(RUNE).filter(key->item.getEnchantmentLevel(key)>0).isEmpty()) return;
        var data=p.getPersistentData();
        long now=p.level().getGameTime(),age=now-data.getLong(LAST);
        if (data.contains(LAST) && age==0) return;
        int count=age>=0 && age<=80?data.getInt(COUNT)+1:1;
        data.putLong(LAST,now);
        data.putInt(COUNT,count%3);
        if (count>=3) {
            p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE,36,0));
            p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,36,0));
        }
    }
    @SubscribeEvent public static void hint(ItemTooltipEvent event) {
        var stack=event.getItemStack();
        if (event.getEntity()==null || !stack.isEnchanted() && !stack.has(DataComponents.STORED_ENCHANTMENTS)) return;
        event.getEntity().registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolder(RUNE).filter(key->stack.getEnchantmentLevel(key)>0 || stack.getOrDefault(
                        DataComponents.STORED_ENCHANTMENTS,ItemEnchantments.EMPTY).getLevel(key)>0)
                .ifPresent(key->event.getToolTip().add(Component.translatable("tooltip."+MOD_ID+".threefold_edge")));
    }
}
