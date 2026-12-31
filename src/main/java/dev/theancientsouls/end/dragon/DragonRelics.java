package dev.theancientsouls.end.dragon;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.expedition.BossRewards;
import dev.theancientsouls.expedition.SealDrop;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ElytraItem;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

@EventBusSubscriber(modid=MOD_ID)
public final class DragonRelics {
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(MOD_ID);
    public static final DeferredItem<Item> SCALE=ITEMS.registerSimpleItem("dragon_oath_scale",new Item.Properties().fireResistant());
    public static final DeferredItem<ElytraItem> WINGS=ITEMS.register("oath_wings",()->new ElytraItem(
            new Item.Properties().durability(864).fireResistant()) {
        @Override public boolean isValidRepairItem(ItemStack wings,ItemStack material) {
            return material.is(SCALE.get()) || super.isValidRepairItem(wings,material);
        }
    });
    public static final ResourceKey<Enchantment> SKYBOUND=ResourceKey.create(Registries.ENCHANTMENT,
            ResourceLocation.fromNamespaceAndPath(MOD_ID,"skybound"));
    private static final String READY=MOD_ID+":skybound_ready";
    private DragonRelics() {}

    static void register(IEventBus bus) {
        ITEMS.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent e)->{
            if (e.getTabKey()==CreativeModeTabs.INGREDIENTS) e.accept(SCALE.get());
            if (e.getTabKey()==CreativeModeTabs.TOOLS_AND_UTILITIES) e.accept(WINGS.get());
        });
        BossRewards.register("ender_dragon",DragonRelics::reward);
    }

    // ThreatLedger reaches this callback only after the death animation has completed.
    private static void reward(Mob mob,int before) {
        if (!(mob instanceof EnderDragon dragon) || !(mob.level() instanceof ServerLevel level)
                || dragon.dragonDeathTime!=200) return;
        SealDrop.place(level,mob,null,new ItemStack(SCALE.get(),3+mob.getRandom().nextInt(3)));
        if (mob.getRandom().nextInt(100)<35) level.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolder(SKYBOUND).ifPresent(key->SealDrop.place(level,mob,null,
                        EnchantedBookItem.createForEnchantment(new EnchantmentInstance(key,1))));
    }

    @SubscribeEvent(priority=EventPriority.HIGH)
    public static void guard(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || event.getAmount()<=0) return;
        var chest=player.getItemBySlot(EquipmentSlot.CHEST);
        if (chest.is(WINGS.get()) && ElytraItem.isFlyEnabled(chest) && player.isFallFlying()
                && event.getSource().is(DamageTypeTags.IS_PROJECTILE)) event.setAmount(event.getAmount()*.75f);
        if (!event.getSource().is(DamageTypeTags.IS_FALL)) return;
        var boots=player.getItemBySlot(EquipmentSlot.FEET);
        if (boots.isEmpty() || Equipment.broken(boots)) return;
        var key=player.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolder(SKYBOUND);
        if (key.isEmpty() || boots.getEnchantmentLevel(key.get())==0) return;
        var data=PlayerState.permanent(player);
        long now=player.serverLevel().getServer().overworld().getGameTime();
        if (data.getLong(READY)>now) return;
        data.putLong(READY,now+200);
        event.setAmount(event.getAmount()*.5f);
    }

    @SubscribeEvent public static void hint(ItemTooltipEvent e) {
        var stack=e.getItemStack();
        if (stack.is(WINGS.get())) e.getToolTip().add(Component.translatable("tooltip."+MOD_ID+".oath_wings"));
        if (stack.getTagEnchantments().keySet().stream().anyMatch(key->key.is(SKYBOUND))
                || stack.getOrDefault(DataComponents.STORED_ENCHANTMENTS,ItemEnchantments.EMPTY)
                .keySet().stream().anyMatch(key->key.is(SKYBOUND)))
            e.getToolTip().add(Component.translatable("tooltip."+MOD_ID+".skybound"));
    }
}
