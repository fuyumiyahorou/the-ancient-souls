package dev.theancientsouls.equipment;

import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.accessories.Accessories;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

@EventBusSubscriber(modid = Equipment.MOD)
public final class Honing {
    private static final String DATA = Equipment.MOD + ":honing";
    private Honing() {}

    static HoningProgress read(ItemStack head) {
        var tag = head.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getCompound(DATA);
        return new HoningProgress(tag.getInt("practice"), tag.getInt("keen"),
            tag.getInt("resilient"), tag.getInt("reinforcement"), tag.getInt("specialty"));
    }

    private static void store(ItemStack head, HoningProgress progress) {
        CompoundTag data = new CompoundTag();
        data.putInt("practice", progress.practice());
        data.putInt("keen", progress.keen());
        data.putInt("resilient", progress.resilient());
        data.putInt("reinforcement", progress.reinforcement());
        if (progress.specialty()>0) data.putInt("specialty",progress.specialty());
        CustomData.update(DataComponents.CUSTOM_DATA, head, tag -> tag.put(DATA, data));
    }

    public enum Improvement { REINFORCE, KEEN, RESILIENT, SPECIALIZE }

    public static int specialty(ItemStack part) { return read(part).specialty(); }
    public static int choices(ItemStack part) {
        var growth=read(part);
        return growth.keen()+growth.resilient()+growth.specialty();
    }
    public static double practiceFraction(ItemStack part) {
        var growth=read(part);
        return growth.target()==0 ? 1 : (double)growth.practice()/growth.target();
    }
    public static Component progress(ItemStack part) {
        var g=read(part);
        return g.target()==0 ? msg("full") : msg("practice",g.practice(),g.target());
    }

    public static Component previewGain(ItemStack part, Improvement choice) {
        return HoningText.gain(part,choice,false);
    }

    public record Upgrade(ItemStack result, Item material, int cost) {}

    public static boolean accepts(ItemStack part) {
        return part.getCount()==1 && (Equipment.isHead(part) || FittingWear.detached(part));
    }

    public static int rank(ItemStack part) { return read(part).reinforcement(); }
    private static boolean blade(ItemStack part) {
        return part.getItem() instanceof Equipment.Part && !Equipment.isGuard(part);
    }

    public static int power(ItemStack part) {
        return power(part, read(part));
    }

    private static int power(ItemStack part, HoningProgress growth) {
        if (Specialization.of(part) == Specialization.SHOT) return growth.arrowDamagePercent();
        return blade(part) ? growth.headPowerPercent() : growth.powerPercent();
    }

    private static void improve(ItemStack part, HoningProgress next) {
        store(part, next);
        if (blade(part)) improveHead(part, next);
        // Existing bow limbs retain their saved maximum and wear. New ranks affect arrows only.
        else if (Specialization.of(part) != Specialization.SHOT) Fittings.improveDurability(part, next);
    }

    /** Convert only recognized old capacities. Preserve data-pack overrides and never heal a broken part. */
    static void migrateDurability(ItemStack stack) {
        if (!(stack.getItem() instanceof Equipment.SizedPart part) || part.original == part.current) return;
        int previous = stack.getMaxDamage();
        if (previous <= 0) return;
        var progress = read(stack);
        int bonus = Specialization.of(stack) == Specialization.SHOT ? 0 :
                blade(stack) ? progress.headDurabilityPercent() : progress.powerPercent();
        int oldLimit = Math.round(part.original * (100 + bonus) / 100f);
        if (previous != oldLimit && previous != part.original) return;
        int next = Math.round(part.current * (100 + bonus) / 100f);
        if (next == previous) return;
        int damage = stack.getDamageValue();
        int scaled = (int)Math.ceilDiv((long)damage * next, previous);
        stack.set(DataComponents.MAX_DAMAGE, next);
        stack.setDamageValue(damage >= previous ? next : Math.min(next - 1, scaled));
    }

    /** Before head reinforcement affected durability, even +5 heads saved the original limit.
     * Refresh copies on assembly so the head and its enclosing item change scale together. */
    static void restoreHead(ItemStack part) {
        if (blade(part) && part.has(DataComponents.CUSTOM_DATA) &&
                part.getMaxDamage() == ((Equipment.Part)part.getItem()).material.uses()) improveHead(part, read(part));
    }

    private static void improveHead(ItemStack part, HoningProgress growth) {
        if (growth.reinforcement() == 0) return;
        int base = ((Equipment.Part)part.getItem()).material.uses();
        int next = Math.round(base * (100 + growth.headDurabilityPercent()) / 100f);
        int previous = part.getMaxDamage();
        if (previous <= 0 || previous == next) return;
        int wear = part.getDamageValue();
        int scaled = Math.round((float) wear * next / previous);
        // Rounding a half-worn head through several odd maxima must not cost an extra ingot.
        if (wear <= Math.ceilDiv(previous, 2)) scaled = Math.min(scaled, Math.ceilDiv(next, 2));
        part.set(DataComponents.MAX_DAMAGE, next);
        part.setDamageValue(wear >= previous ? next : Math.min(next - 1, scaled));
    }
    public static int protection(ItemStack part) { return read(part).preservationPercent(); }

    /** Price and apply only to a detached copy. Actual inventory settlement belongs to the caller. */
    public static Upgrade preview(ItemStack part, Improvement choice) {
        if (!accepts(part) || Equipment.inactive(part)) return null;
        var before=read(part);
        boolean reinforce=choice==Improvement.REINFORCE;
        if (reinforce ? before.cost()==0 : !before.ready()) return null;
        var payment=reinforce ? supply(part) : Items.AIR;
        if (reinforce && payment==Items.AIR) return null;
        var next=reinforce ? before.reinforce(before.cost()) :
                choice==Improvement.SPECIALIZE ? before.specialize() : before.hone(choice==Improvement.RESILIENT);
        var result=part.copy();
        if (choice==Improvement.SPECIALIZE) store(result,next);
        else improve(result,next);
        return new Upgrade(result,payment,reinforce ? before.cost() : 0);
    }

    @SubscribeEvent
    public static void launch(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent event) {
        if (event.loadedFromDisk() || event.getLevel().isClientSide()
                || !(event.getEntity() instanceof net.minecraft.world.entity.projectile.AbstractArrow arrow)
                || arrow.tickCount!=0 || arrow.getWeaponItem()==null
                || dev.theancientsouls.souls.Specialties.restricted(arrow)) return;
        float scale=Specialization.velocity(arrow.getWeaponItem());
        if (scale<=1 || arrow.getPersistentData().getBoolean(DATA+"_shot")) return;
        arrow.getPersistentData().putBoolean(DATA+"_shot",true);
        arrow.setDeltaMovement(arrow.getDeltaMovement().scale(scale));
    }

    static HoningProgress practice(ItemStack head, ServerPlayer user) {
        HoningProgress before = read(head);
        HoningProgress after = before.gain();
        if (after == before) return after;
        store(head, after);
        if (after.ready()) user.displayClientMessage(FittingWear.detached(head)
            ? msg("ready", head.getHoverName()) : msg("table_ready",head.getHoverName()), true);
        return after;
    }

    static Item supply(ItemStack head) {
        if (FittingWear.detached(head)) return FittingWear.supply(head);
        if (!(head.getItem() instanceof Equipment.Part part)) return Fittings.supply(head);
        return partSupply(part);
    }

    static Item partSupply(Equipment.Part part) {
        return materialSupply(part.material.name());
    }

    /** Shared by heads, guards and the fitted cores of the same material. */
    static Item materialSupply(String material) {
        return switch (material) {
            case "wooden" -> Items.STICK;
            case "hardwood" -> Materials.HARDWOOD.get();
            case "ebony" -> Materials.EBONY.get();
            case "stone" -> Materials.STONE_BLANK.get();
            case "flint" -> Items.FLINT;
            case "copper" -> Items.COPPER_INGOT;
            case "iron" -> Items.IRON_INGOT;
            case "gold" -> Items.GOLD_INGOT;
            case "diamond" -> Items.DIAMOND;
            case "netherite" -> Items.NETHERITE_INGOT;
            case "bronze" -> Materials.BRONZE_INGOT.get();
            case "steel" -> Materials.STEEL_INGOT.get();
            case "frost_iron" -> Materials.FROST_IRON_INGOT.get();
            case "ember_steel" -> Materials.EMBER_STEEL_INGOT.get();
            case "violet_steel" -> Materials.VIOLET_STEEL_INGOT.get();
            case "dark_steel" -> Materials.DARK_STEEL_INGOT.get();
            case "white_gold" -> Materials.WHITE_GOLD_INGOT.get();
            case "red_gold" -> Materials.RED_GOLD_INGOT.get();
            case "violet_gold" -> Materials.VIOLET_GOLD_INGOT.get();
            case "dark_gold" -> Materials.DARK_GOLD_INGOT.get();
            case "royal" -> dev.theancientsouls.golden.gear.RoyalGear.INGOT.get();
            case "regal" -> dev.theancientsouls.illager.rewards.IllagerRewards.INGOT.get();
            case "sepulchral" -> dev.theancientsouls.curse.king.KingRelics.INGOT.get();
            default -> Items.AIR;
        };
    }

    private static MutableComponent msg(String id, Object... args) {
        return Component.translatable("honing.the_ancient_souls." + id, args);
    }

    private static Component label(ItemStack head, String id, Object... args) {
        return Fittings.isCore(head) || FittingWear.detached(head)
            ? Component.translatable("fitting.the_ancient_souls." + id, args) : msg(id, args);
    }

    @SubscribeEvent
    public static void tooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        boolean tool = Equipment.isEquipment(stack);
        if (tool) {
            var parts = Equipment.parts(stack);
            if (parts.isEmpty()) return;
            if (Fittings.fitted(stack)) {
                event.getToolTip().add(Component.translatable("tooltip.the_ancient_souls.parts",
                    parts.getFirst().getHoverName(), parts.get(1).getHoverName(), parts.get(2).getHoverName())
                    .withStyle(ChatFormatting.GRAY));
                event.getToolTip().add(Component.translatable("tooltip.the_ancient_souls.gear_swap",
                    Component.keybind("key.sneak"),Component.keybind("key.use"))
                    .withStyle(ChatFormatting.DARK_GRAY));
            }
            stack = parts.getFirst();
        }
        boolean fitting = FittingWear.detached(stack);
        if (!Equipment.isHead(stack) && !fitting) return;
        var growth = read(stack);
        var lines = event.getToolTip();
        if (!fitting) lines.add((growth.target() == 0 ? msg("mastered", growth.reinforcement()) :
            msg("progress", growth.reinforcement(), growth.practice(), growth.target())).withStyle(ChatFormatting.AQUA));
        if (growth.keen() + growth.resilient() > 0)
            lines.add(label(stack, "bonuses", growth.keen(), growth.resilient(),
                    HoningText.name(stack,Improvement.KEEN,false)));
        if (growth.specialty()>0) lines.add(msg("specialized",growth.specialty(),
                Specialization.of(stack).description(growth.specialty())).withStyle(ChatFormatting.AQUA));
        int power = power(stack, growth);
        if (power > 0 || growth.preservationPercent() > 0)
            lines.add(HoningText.benefits(stack,power,growth.preservationPercent()));
        if (Equipment.inactive(stack)) return;
        if (growth.ready()) {
            lines.add(msg("table_hint",Component.keybind("key.use"),HoningText.name(stack,Improvement.KEEN,false),
                    HoningText.name(stack,Improvement.SPECIALIZE,false)).withStyle(ChatFormatting.GREEN));
            lines.add(label(stack, "choose",Component.keybind("key.sneak"),Component.keybind("key.use")));
        }
        if (growth.cost() > 0) {
            lines.add(msg(fitting ? "reinforce_fitting" : "reinforce",supply(stack).getDescription(),growth.cost()));
            lines.add(msg("quick",Component.keybind("key.sneak"),Component.keybind("key.use")).withStyle(ChatFormatting.GRAY));
        }
    }

    /** Suggest a page only. Opening the table must never transfer a held stack or spend a choice. */
    public static Improvement suggestion(ItemStack stack, ItemStack offhand) {
        if (stack.getCount()!=1 || !Equipment.isEquipment(stack) && !accepts(stack)) return null;
        var parts=Equipment.parts(stack);
        var part=parts.isEmpty() ? stack : parts.getFirst();
        if (!accepts(part)) return null;
        if (!offhand.isEmpty() && ItemStack.isSameItemSameComponents(offhand,supply(part).getDefaultInstance()))
            return Improvement.REINFORCE;
        if (!offhand.isEmpty() && parts.isEmpty()) return null; // Preserve manual assembly with a second head.
        return read(part).ready() || parts.stream().anyMatch(s -> read(s).ready()) ? Improvement.KEEN : null;
    }

    @SubscribeEvent
    public static void work(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || !event.getEntity().isShiftKeyDown()
                || event.getEntity().isSpectator() || event.getUseBlock() == net.neoforged.neoforge.common.util.TriState.FALSE) return;
        ItemStack stack = event.getItemStack();
        if (Accessories.capacity(stack) > 0 && stack.getCount() == 1
                && event.getLevel().getBlockState(event.getPos()).is(Materials.ASSEMBLY_TABLE.get())) {
            var player = event.getEntity();
            var supply = player.getOffhandItem();
            if (supply.isEmpty() || supply.getCount() > supply.getMaxStackSize()) return;
            var upgraded = Accessories.upgrade(stack, supply);
            if (upgraded.isEmpty()) return;
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide));
            if (event.getLevel().isClientSide) return;
            player.setItemInHand(InteractionHand.MAIN_HAND, upgraded);
            supply.consume(1, player);
            player.getInventory().setChanged();
            player.level().playSound(null, event.getPos(), SoundEvents.SMITHING_TABLE_USE, SoundSource.BLOCKS, 0.8f, 1f);
            return;
        }
        boolean fitting = FittingWear.detached(stack);
        boolean detachedHead = Equipment.isHead(stack);
        if (!(Equipment.isEquipment(stack) || detachedHead || fitting)
                || !event.getLevel().getBlockState(event.getPos()).is(Materials.ASSEMBLY_TABLE.get())) return;
        ItemStack material = event.getEntity().getOffhandItem();
        if (material.isEmpty()) {
            if (suggestion(stack, material) == null) return;
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide));
            if (event.getEntity() instanceof ServerPlayer player)
                dev.theancientsouls.materials.AssemblyTableBlock.open(player, event.getPos());
            return;
        }
        // Leave ordinary right clicks to the table, even with a finished weapon in hand.
        var parts = Equipment.parts(stack);
        if (stack.getCount() != 1 || !fitting && !detachedHead
                && (parts.isEmpty() || !Equipment.isHead(parts.getFirst()))) return;
        ItemStack head = fitting || detachedHead ? stack.copy() : parts.getFirst();
        Item needed = supply(head);
        if (needed == Items.AIR || !ItemStack.isSameItemSameComponents(material, needed.getDefaultInstance())) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide));
        if (!(event.getEntity() instanceof ServerPlayer player) || player.isSpectator()) return;
        if (Equipment.inactive(head) || Equipment.broken(stack)) {
            player.displayClientMessage(msg("broken"), true);
            return;
        }

        HoningProgress progress = read(head);
        int cost = progress.cost();
        if (cost == 0) {
            player.displayClientMessage(msg("max"), true);
            return;
        }
        if (material.getCount() > material.getMaxStackSize()) return;
        if (material.getCount() < cost) {
            player.displayClientMessage(msg("required", needed.getDescription(), cost), true);
            return;
        }
        HoningProgress improved = progress.reinforce(material.getCount());
        // Work on copies until the equipment and its existing enchantments pass reassembly.
        improve(head, improved);
        ItemStack result = fitting || detachedHead ? head : Equipment.withParts(stack, parts);
        if (result.isEmpty()) {
            player.displayClientMessage(msg("rebuild_failed"),true);
            return;
        }
        player.setItemInHand(InteractionHand.MAIN_HAND, result);
        material.consume(cost, player);
        player.getInventory().setChanged();
        player.displayClientMessage(msg("forged",head.getHoverName(),improved.reinforcement()),true);
        player.level().playSound(null, event.getPos(), SoundEvents.SMITHING_TABLE_USE, SoundSource.BLOCKS, 0.8f, 1f);
    }
}
