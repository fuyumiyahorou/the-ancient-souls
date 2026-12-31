package dev.theancientsouls.delve;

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
import net.minecraft.world.item.enchantment.Enchantments;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid = MOD_ID)
public final class DelveGear {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    private static final List<DeferredItem<Item>> RELICS = List.of(
            ITEMS.registerSimpleItem("ring_basalt"),
            ITEMS.registerSimpleItem("censer_heart", new Item.Properties().fireResistant()),
            ITEMS.registerSimpleItem("folded_star"));
    public static final DeferredItem<Item> CHARM = ITEMS.registerItem("folded_star_charm",
            p -> Accessories.neckCharm(p, "folded_star_charm"));
    private static final ResourceLocation GRIP = ResourceLocation.fromNamespaceAndPath(MOD_ID, "censer_short_grip");
    private static final List<EquipmentSlot> ARMOR = List.of(EquipmentSlot.CHEST, EquipmentSlot.LEGS,
            EquipmentSlot.HEAD, EquipmentSlot.FEET);

    private DelveGear() {}

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() == CreativeModeTabs.INGREDIENTS) RELICS.forEach(item -> event.accept(item.get()));
            if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) event.accept(CHARM.get());
        });
    }

    /** Rank is the defeated guardian's identity, independent of current world pressure. */
    public static ItemStack material(int rank, int count) {
        if (rank < 1 || rank > RELICS.size() || count <= 0 || count > 64) return ItemStack.EMPTY;
        return RELICS.get(rank - 1).toStack(count);
    }

    private static boolean ready(ServerPlayer p, String key, int stamina, int seconds) {
        if (!p.isAlive() || p.isSpectator() || p.isCreative()) return false;
        var state = PlayerState.permanent(p);
        long now = p.serverLevel().getGameTime();
        if (state.getLong(key) > now || stamina > 0 && !Combat.spend(p, stamina)) return false;
        state.putLong(key, now + 20L * seconds);
        return true;
    }

    private static boolean lined(ItemStack armor) {
        if (!(armor.getItem() instanceof ArmorItem) || !Equipment.isEquipment(armor) || Equipment.broken(armor)) return false;
        var parts = EquipmentEvents.installedParts(armor);
        if (parts.getSlots() != 3) return false;
        var lining = parts.getStackInSlot(2);
        return lining.is(Linings.BASTION.get()) && !Equipment.inactive(lining);
    }

    /** A single paid brace against a hard enemy blow after normal mitigation, regardless of piece count. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void brace(LivingDamageEvent.Pre event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !p.isShiftKeyDown() || event.getNewDamage() < 4
                || !(event.getSource().getDirectEntity() instanceof Enemy)
                || !(event.getSource().is(DamageTypes.MOB_ATTACK) || event.getSource().is(DamageTypes.MOB_ATTACK_NO_AGGRO)))
            return;
        for (var slot : ARMOR) {
            var armor = p.getItemBySlot(slot);
            if (!lined(armor) || ((ArmorItem)armor.getItem()).getEquipmentSlot() != slot) continue;
            if (ready(p, "delve_brace", 15, 8)) {
                event.setNewDamage(event.getNewDamage() * (2f / 3));
                p.serverLevel().sendParticles(ParticleTypes.CRIT, p.getX(), p.getY(.5), p.getZ(), 12, .5, .5, .5, .1);
            }
            return;
        }
    }

    private static boolean censer(ItemStack stack) {
        return GRIP.equals(BuiltInRegistries.ITEM.getKey(stack.getItem())) && !Equipment.inactive(stack);
    }

    private static boolean fitted(ItemStack weapon) {
        return Equipment.isDagger(weapon) && !Equipment.broken(weapon)
                && censer(EquipmentEvents.installedParts(weapon).getStackInSlot(1));
    }

    // Check before the blade itself applies cold. Ordinary, non-sneaking attacks remain free.
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void kindle(LivingDamageEvent.Post event) {
        if (!(event.getNewDamage() > 0) || !event.getSource().is(DamageTypes.PLAYER_ATTACK)
                || !(event.getSource().getDirectEntity() instanceof ServerPlayer p) || !p.isShiftKeyDown()) return;
        var target = event.getEntity();
        if (!(target instanceof Enemy) || !target.isAlive() || target.isAlliedTo(p)
                || !target.hasEffect(MobEffects.MOVEMENT_SLOWDOWN) || target.fireImmune()
                || target.hasEffect(MobEffects.FIRE_RESISTANCE) || target.isInWaterOrRain()
                || target.getRemainingFireTicks() >= 160) return;
        var weapon = Combat.effectWeapon(p);
        if (!fitted(weapon)) return;
        if (dev.theancientsouls.equipment.EquippedRunes.level(weapon,Enchantments.FIRE_ASPECT)>=2) return;
        if (!ready(p, "delve_kindle", 8, 6)) return;
        target.igniteForSeconds(8);
        p.serverLevel().sendParticles(ParticleTypes.FLAME, target.getX(), target.getY(.5), target.getZ(), 12, .3, .4, .3, .05);
    }

    @SubscribeEvent
    public static void vault(LivingEvent.LivingJumpEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !p.isShiftKeyDown() || !p.onGround()
                || p.isPassenger() || p.isInWaterOrBubble() || p.isInLava() || p.isFallFlying() || p.getAbilities().flying
                || Trauma.legDisabled(p) || !Accessories.wearsNeck(p, CHARM.getId())
                || !ready(p, "delve_vault", 0, 20)) return;
        var motion = p.getDeltaMovement();
        p.setDeltaMovement(motion.x, Math.max(.85, motion.y), motion.z);
        p.hurtMarked = true;
        p.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 60));
        p.serverLevel().sendParticles(ParticleTypes.END_ROD, p.getX(), p.getY(), p.getZ(), 15, .3, .1, .3, .05);
    }

    @SubscribeEvent
    public static void tooltip(ItemTooltipEvent event) {
        var stack = event.getItemStack();
        String key;
        if (lined(stack) || stack.is(Linings.BASTION.get()) && !Equipment.inactive(stack)) key = "brace";
        else if (fitted(stack) || censer(stack)) key = "kindle";
        else return;
        event.getToolTip().add(Component.translatable("delve." + MOD_ID + "." + key, Component.keybind("key.sneak")).withStyle(ChatFormatting.AQUA));
    }
}
