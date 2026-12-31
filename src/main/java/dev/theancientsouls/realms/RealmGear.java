package dev.theancientsouls.realms;

import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.combat.Combat;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentEvents;
import dev.theancientsouls.traits.Linings;
import dev.theancientsouls.trauma.Trauma;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid = MOD_ID)
public final class RealmGear {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    private static final List<DeferredItem<Item>> MATERIALS = List.of(
            ITEMS.registerSimpleItem("tide_pearl"),
            ITEMS.registerSimpleItem("brand_core", new Item.Properties().fireResistant()),
            ITEMS.registerSimpleItem("veil_fin"));
    public static final DeferredItem<Item> ANCHOR = ITEMS.registerItem("veil_anchor",
            p -> Accessories.neckCharm(p, "veil_anchor"));
    private static final ResourceLocation SHAFT = ResourceLocation.fromNamespaceAndPath(MOD_ID, "brand_long_shaft");
    private static final List<EquipmentSlot> ARMOR = List.of(EquipmentSlot.CHEST, EquipmentSlot.LEGS,
            EquipmentSlot.HEAD, EquipmentSlot.FEET);

    private RealmGear() {}

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() == CreativeModeTabs.INGREDIENTS) MATERIALS.forEach(item -> event.accept(item.get()));
            if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) event.accept(ANCHOR.get());
        });
    }

    public static ItemStack material(int kind, int count) {
        if (kind < 1 || kind > MATERIALS.size() || count < 1 || count > 64) return ItemStack.EMPTY;
        return MATERIALS.get(kind - 1).toStack(count);
    }

    private static boolean current(ItemStack armor) {
        if (!(armor.getItem() instanceof ArmorItem) || !Equipment.isEquipment(armor) || Equipment.broken(armor)) return false;
        var parts = EquipmentEvents.installedParts(armor);
        if (parts.getSlots() != 3) return false;
        var lining = parts.getStackInSlot(2);
        return lining.is(Linings.CURRENT.get()) && !Equipment.inactive(lining);
    }

    @SubscribeEvent
    public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        if (p.level().dimension() == Level.END) RealmGearAnchor.tick(p);
        if (p.tickCount % 10 != 0 || !p.isSwimming() || !p.isUnderWater() || !p.isAlive()
                || p.isCreative() || p.isSpectator() || Trauma.legDisabled(p)
                || p.getAirSupply() > p.getMaxAirSupply() - 50 || p.hasEffect(MobEffects.DOLPHINS_GRACE)) return;
        var state = PlayerState.permanent(p);
        long now = p.serverLevel().getGameTime();
        if (state.getLong("realm_current") > now) return;
        for (var slot : ARMOR) {
            var armor = p.getItemBySlot(slot);
            if (!current(armor) || ((ArmorItem)armor.getItem()).getEquipmentSlot() != slot) continue;
            if (!Combat.spend(p, 12)) return;
            state.putLong("realm_current", now + 240);
            p.setAirSupply(p.getAirSupply() + 50);
            p.addEffect(new MobEffectInstance(MobEffects.DOLPHINS_GRACE, 80));
            p.serverLevel().sendParticles(ParticleTypes.BUBBLE, p.getX(), p.getY(.5), p.getZ(), 16, .35, .25, .35, .05);
            return;
        }
    }

    private static boolean brand(ItemStack stack) {
        return SHAFT.equals(BuiltInRegistries.ITEM.getKey(stack.getItem())) && !Equipment.inactive(stack);
    }

    private static boolean fitted(ItemStack stack) {
        return Equipment.isSpear(stack) && !Equipment.broken(stack)
                && brand(EquipmentEvents.installedParts(stack).getStackInSlot(1));
    }

    @SubscribeEvent
    public static void quench(LivingDamageEvent.Post event) {
        if (!(event.getNewDamage() > 0) || !event.getSource().is(DamageTypes.PLAYER_ATTACK)
                || !(event.getSource().getDirectEntity() instanceof ServerPlayer p)
                || !p.isShiftKeyDown() || p.isSpectator() || p.isCreative() || !p.isAlive()
                || !(event.getEntity() instanceof Enemy) || event.getEntity().isAlliedTo(p)
                || !p.isInLava() && !event.getEntity().fireImmune()
                || p.hasEffect(MobEffects.FIRE_RESISTANCE) || !fitted(Combat.effectWeapon(p))) return;
        var state = PlayerState.permanent(p);
        long now = p.serverLevel().getGameTime();
        if (state.getLong("realm_quench") > now || !Combat.spend(p, 14)) return;
        state.putLong("realm_quench", now + 320);
        p.clearFire();
        p.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 100));
        p.serverLevel().sendParticles(ParticleTypes.WHITE_SMOKE, p.getX(), p.getY(.5), p.getZ(), 14, .4, .35, .4, .04);
    }

    @SubscribeEvent
    public static void tooltip(ItemTooltipEvent event) {
        var stack = event.getItemStack();
        String key;
        if (current(stack) || stack.is(Linings.CURRENT.get()) && !Equipment.inactive(stack)) key = "current";
        else if (fitted(stack) || brand(stack)) key = "quench";
        else return;
        event.getToolTip().add(Component.translatable("realms." + MOD_ID + "." + key, Component.keybind("key.sneak")).withStyle(ChatFormatting.AQUA));
    }
}
