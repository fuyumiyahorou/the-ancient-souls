package dev.theancientsouls.golden.gear;

import dev.theancientsouls.equipment.ArmorSets;
import dev.theancientsouls.equipment.LocalArmor;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.enchantment.Enchantment;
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
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid=MOD_ID)
public final class RoyalGear {
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(MOD_ID);
    public static final DeferredItem<Item> INGOT=ITEMS.registerSimpleItem("royal_ingot",new Item.Properties().fireResistant());
    public static final ResourceKey<Enchantment> CLEAVE=ResourceKey.create(Registries.ENCHANTMENT,
            ResourceLocation.fromNamespaceAndPath(MOD_ID,"royal_cleave"));
    private static final ResourceLocation SOVEREIGN=ResourceLocation.fromNamespaceAndPath(MOD_ID,"golden_sovereign");
    private static final String PAID=MOD_ID+":royal_reward";
    private static final List<EquipmentSlot> ARMOR=List.of(EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET);
    private RoyalGear() {}

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent event)->{
            if (event.getTabKey()==CreativeModeTabs.INGREDIENTS) event.accept(INGOT.get());
        });
    }

    static ItemStack book(ServerLevel level) {
        var runes=new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        runes.set(level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(CLEAVE),1);
        var book=new ItemStack(Items.ENCHANTED_BOOK);
        book.set(DataComponents.STORED_ENCHANTMENTS,runes.toImmutable());
        return book;
    }

    /** Called only by the server's verified hunt settlement. No second death or loot listener. */
    public static void reward(LivingEntity defeated) {
        if (!(defeated.level() instanceof ServerLevel level) || !defeated.isDeadOrDying()
                || !SOVEREIGN.equals(BuiltInRegistries.ENTITY_TYPE.getKey(defeated.getType()))
                || defeated.getPersistentData().getBoolean(PAID)) return;
        defeated.getPersistentData().putBoolean(PAID,true);
        defeated.spawnAtLocation(new ItemStack(INGOT.get(),7+defeated.getRandom().nextInt(3)));
        if (defeated.getRandom().nextInt(100)<35) defeated.spawnAtLocation(book(level));
    }

    public static int percent(int tier) { return tier==4 ? 12 : tier==2 ? 6 : 0; }

    public static float tyranny(Player player) {
        int rate=percent(ArmorSets.inspect(player).tier("royal"));
        if (rate==0) return 0;
        float defense=0;
        // Only local armour contributions qualify. Entity attributes also include potions and temporary buffs.
        for (var slot:ARMOR) {
            var worn=LocalArmor.describe(player,player.getItemBySlot(slot),slot);
            defense+=(worn.plate()+worn.lining())*(worn.efficiency()/100f)+worn.toughness();
        }
        return defense*rate/100f;
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void attack(LivingIncomingDamageEvent event) {
        var source=event.getSource();
        if (event.getAmount()<=0 || !(source.getDirectEntity() instanceof LivingEntity attacker)
                || attacker.level().isClientSide || attacker==event.getEntity()
                || !(source.is(DamageTypes.PLAYER_ATTACK) || source.is(DamageTypes.MOB_ATTACK)
                || source.is(DamageTypes.MOB_ATTACK_NO_AGGRO))) return;
        float bonus=attacker instanceof Player player ? tyranny(player) : 0;
        var weapon=dev.theancientsouls.combat.Combat.effectWeapon(attacker);
        if (weapon!=null && !weapon.isEmpty()) {
            var cleave=attacker.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(CLEAVE);
            if (cleave.value().isSupportedItem(weapon) && weapon.getEnchantmentLevel(cleave)>0)
                bonus+=Math.min(5,event.getEntity().getArmorValue()/4);
        }
        if (bonus>0) event.setAmount(event.getAmount()+bonus);
    }

    @SubscribeEvent public static void tooltip(ItemTooltipEvent event) {
        var runes=net.minecraft.world.item.enchantment.EnchantmentHelper.getEnchantmentsForCrafting(event.getItemStack());
        for (var enchant:runes.keySet()) if (enchant.is(CLEAVE)) {
            if (event.getToolTip().contains(Enchantment.getFullname(enchant,runes.getLevel(enchant))))
                event.getToolTip().add(Component.translatable("tooltip."+MOD_ID+".royal_cleave").withStyle(ChatFormatting.GOLD));
        }
    }
}
