package dev.theancientsouls.end.army;

import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.combat.Combat;
import dev.theancientsouls.equipment.Equipment;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid=MOD_ID)
public final class LegionRelics {
    private LegionRelics() {}
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(MOD_ID);
    private static final ResourceLocation EDGE=ResourceLocation.fromNamespaceAndPath(MOD_ID,"parallax_edge");
    private static final ResourceLocation CHARM=ResourceLocation.fromNamespaceAndPath(MOD_ID,"parallax_pendant");
    private static final String READY=MOD_ID+":parallax_ready";
    private static final String[] EFFECTS={"parallax_edge","crimson_feast","hollow_blow","lunar_pursuit"};
    public static final DeferredItem<Item> SHARD=ITEMS.registerSimpleItem("parallax_shard",new Item.Properties().fireResistant());
    public static final DeferredItem<Item> PENDANT=ITEMS.registerItem(CHARM.getPath(),p->Accessories.neckCharm(p,CHARM.getPath()));

    static void register(IEventBus bus) {
        ITEMS.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent event)->{
            if (event.getTabKey()==CreativeModeTabs.INGREDIENTS) event.accept(SHARD.get());
            if (event.getTabKey()==CreativeModeTabs.TOOLS_AND_UTILITIES) event.accept(PENDANT.get());
        });
    }

    static void reward(Mob king,int stage) {
        if (!EndLegion.officer(king)) return;
        king.spawnAtLocation(new ItemStack(SHARD.get(),2+king.getRandom().nextInt(2)));
        if (king.getRandom().nextFloat()<.4f) king.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolder(EDGE).ifPresent(key->king.spawnAtLocation(
                        EnchantedBookItem.createForEnchantment(new EnchantmentInstance(key,1))));
    }

    @SubscribeEvent public static void hints(ItemTooltipEvent event) {
        var stack=event.getItemStack();
        if (event.getEntity()==null || !stack.isEnchanted() && !stack.is(net.minecraft.world.item.Items.ENCHANTED_BOOK)) return;
        var runes=event.getEntity().registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        for (var name:EFFECTS) runes.getHolder(ResourceLocation.fromNamespaceAndPath(MOD_ID,name))
                .filter(key->stack.getEnchantmentLevel(key)>0 || stack.getOrDefault(
                        net.minecraft.core.component.DataComponents.STORED_ENCHANTMENTS,
                        net.minecraft.world.item.enchantment.ItemEnchantments.EMPTY).getLevel(key)>0)
                .ifPresent(key->event.getToolTip().add(net.minecraft.network.chat.Component.translatable("tooltip."+MOD_ID+"."+name)));
    }

    @SubscribeEvent public static void incoming(LivingIncomingDamageEvent event) {
        if (event.getAmount()<=0) return;
        var source=event.getSource();
        if (event.getEntity() instanceof ServerPlayer player && BladeDance.ranged(source)
                && Accessories.wearsNeck(player,CHARM)) {
            long now=player.level().getGameTime();
            var data=player.getPersistentData();
            if (data.getLong(READY)<=now) {
                data.putLong(READY,now+240);
                event.setAmount(event.getAmount()*.5f);
                player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,55,0));
            }
        }
        if (source.is(DamageTypes.PLAYER_ATTACK) && source.getDirectEntity() instanceof ServerPlayer attacker) {
            var foe=event.getEntity();
            var delta=attacker.position().subtract(foe.position()).multiply(1,0,1).normalize();
            var item=Combat.effectWeapon(attacker);
            if (!item.isEmpty() && !Equipment.broken(item) && delta.dot(foe.getLookAngle())<=0
                    && foe.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                    .getHolder(EDGE).filter(key->item.getEnchantmentLevel(key)>0).isPresent())
                event.setAmount(event.getAmount()*1.25f);
        }
    }
}
