package dev.theancientsouls.equipment;

import dev.theancientsouls.bosses.Bosses;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.traits.MaterialTraits;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Durability belongs to the individual handle or binding, regardless of the current head. */
final class FittingWear {
    private FittingWear() {}

    static List<ItemStack> prepare(List<ItemStack> parts) {
        var copies = parts.stream().map(part -> part.copyWithCount(1)).toList();
        Honing.migrateDurability(copies.getFirst());
        if (copies.size() == 4) Honing.migrateDurability(copies.get(3));
        initialize(copies.get(1));
        initialize(copies.get(2));
        return copies;
    }

    static void initialize(ItemStack part) {
        if (part.isEmpty() || part.has(DataComponents.MAX_DAMAGE)) return;
        part.set(DataComponents.MAX_STACK_SIZE, 1);
        part.set(DataComponents.MAX_DAMAGE, durability(part));
        part.setDamageValue(0);
    }

    static int durability(ItemStack part) {
        if (dev.theancientsouls.traits.Linings.isLining(part)) return part.getItem().getDefaultInstance().getMaxDamage();
        if (part.getItem() instanceof WeaponGrip grip) return grip.uses;
        if (Equipment.isGuard(part)) return ((Equipment.Part)part.getItem()).material.uses();
        if (part.is(Materials.HARD_HORN.get())) return 560;
        if (part.is(Materials.SINEW.get())) return 400;
        if (part.is(Items.BONE)) return 480;
        if (part.is(Items.BAMBOO)) return 180;
        if (part.is(Items.STICK)) return 240;
        if (part.is(Materials.HARDWOOD.get())) return 360;
        if (part.is(Materials.EBONY.get())) return 520;
        if (part.is(Items.LEATHER)) return 320;
        if (part.is(Items.STRING)) return 160;
        if (Bosses.isLining(part)) return 640;
        if (part.is(Materials.REDCRAG_SCALE.get()) || part.is(Materials.AETHER_CRYSTAL.get())) return 480;
        return 100; // Plant fiber
    }

    static boolean detached(ItemStack stack) {
        return stack.isDamageableItem() && (Equipment.isHandle(stack) || Equipment.isBinding(stack) || Equipment.isGuard(stack));
    }

    static Item supply(ItemStack part) {
        if (part.getItem() instanceof WeaponGrip grip) return grip.supply();
        if (Equipment.isGuard(part)) return Honing.partSupply((Equipment.Part)part.getItem());
        if (part.is(Materials.AETHER_CRYSTAL.get()) || part.is(Materials.SINEW.get())) return part.getItem();
        return Equipment.isLining(part) ? Items.LEATHER : part.getItem();
    }

    static boolean canRepair(ItemStack part, ItemStack material) {
        // Detached pieces, rune carriers and named keepsakes can share a raw ingredient's item ID.
        return ItemStack.isSameItemSameComponents(material, supply(part).getDefaultInstance());
    }

    /** One practice point per use even if Unbreaking saves the hit. Resilience only protects its own part. */
    static int wear(List<ItemStack> parts, int amount, ServerLevel level, LivingEntity holder) {
        // Capture before wear: the last remaining use still counts, as it did for leather.
        int protection = MaterialTraits.coreProtection(parts.getFirst(), parts.get(1), parts.get(2), holder);
        for (int i = 1; i < parts.size(); i++) {
            ItemStack part = parts.get(i);
            if (!part.isDamageableItem() || Equipment.inactive(part)) continue;
            HoningProgress growth = holder instanceof ServerPlayer player ? Honing.practice(part, player) : Honing.read(part);
            if (amount <= 0 || growth.preservationPercent() > 0 && level != null
                    && level.random.nextInt(100) < growth.preservationPercent()) continue;
            part.setDamageValue((int) Math.min(part.getMaxDamage(), (long) part.getDamageValue() + amount));
        }
        return protection;
    }
}
