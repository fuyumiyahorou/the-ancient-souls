package dev.theancientsouls.equipment;

import dev.theancientsouls.enchant.Enchanting;
import dev.theancientsouls.workshop.Workshop;
import dev.theancientsouls.workshop.WorkshopRules;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.enchanting.GetEnchantmentLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingEquipmentChangeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/** Independent of durability. The parts are authoritative, and are never modified by reconciliation. */
@EventBusSubscriber(modid=Equipment.MOD)
public final class EquippedRunes {
    private EquippedRunes() {}
    private record View(WorkshopRules rules, Set<Holder<Enchantment>> owned, ItemEnchantments effective) {}
    // The immutable parts component is replaced by wear and swaps. No player or world is retained.
    private static final ThreadLocal<Map<ItemContainerContents,View>> VIEWS=ThreadLocal.withInitial(WeakHashMap::new);

    private static View view(ItemStack stack) {
        var parts=stack.get(Equipment.PARTS.get());
        if (parts==null) return null;
        var cache=VIEWS.get();
        var rules=Workshop.current();
        var current=cache.get(parts);
        if (current==null || current.rules!=rules) {
            var keys=new HashSet<Holder<Enchantment>>();
            for (var part : parts.nonEmptyItems()) keys.addAll(part.getTagEnchantments().keySet());
            var effective=ItemEnchantments.EMPTY;
            if (!keys.isEmpty()) {
                var stored=Equipment.parts(stack);
                if (stored.isEmpty()) return null;
                var copy=stack.copy();
                Enchanting.applyWear(copy,stored,false);
                effective=copy.getTagEnchantments();
            }
            current=new View(rules,keys,effective);
            cache.put(parts,current);
        }
        return current;
    }

    /** Queries can precede the next equipment-change tick. Adjust only owned entries whose
     * stored level is stale, preserving other mods' hooks on unaffected enchantments. */
    static void filter(GetEnchantmentLevelEvent event) {
        var stack=event.getStack();
        if (!Equipment.isEquipment(stack)) return;
        var view=view(stack);
        if (view==null) return;
        var raw=stack.getTagEnchantments();
        for (var key : view.owned) {
            if (!event.isTargetting(key)) continue;
            int level=view.effective.getLevel(key);
            if (level!=raw.getLevel(key)) event.getEnchantments().set(key,level);
        }
    }

    /** Item-only trait hooks have no registry parameter. A recently restored rune may not
     * have returned to the parent stack yet, so find its holder on the saved part as well. */
    public static int level(ItemStack stack, net.minecraft.resources.ResourceKey<Enchantment> id) {
        for (var rune : stack.getTagEnchantments().keySet())
            if (rune.is(id)) return stack.getEnchantmentLevel(rune);
        if (Equipment.isEquipment(stack) && !Equipment.broken(stack)) {
            var view=view(stack);
            if (view!=null) for (var rune : view.effective.keySet())
                if (rune.is(id)) return stack.getEnchantmentLevel(rune);
        }
        return 0;
    }

    private static void refresh(ItemStack stack) {
        if (!Equipment.isEquipment(stack) || Equipment.broken(stack)) return;
        var view=view(stack);
        if (view==null) return;
        var raw=stack.getTagEnchantments();
        ItemEnchantments.Mutable updated=null;
        for (var key : view.owned) {
            int level=view.effective.getLevel(key);
            if (level==raw.getLevel(key)) continue;
            if (updated==null) updated=new ItemEnchantments.Mutable(raw);
            updated.set(key,level);
        }
        if (updated!=null) stack.set(DataComponents.ENCHANTMENTS,updated.toImmutable());
    }

    public static void refresh(LivingEntity wearer) {
        for (var slot : EquipmentSlot.values()) refresh(wearer.getItemBySlot(slot));
    }

    @SubscribeEvent public static void changed(LivingEquipmentChangeEvent e) { refresh(e.getTo()); }
    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent e) { refresh(e.getEntity()); }
    @SubscribeEvent public static void respawn(PlayerEvent.PlayerRespawnEvent e) { refresh(e.getEntity()); }
    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent e) { refresh(e.getEntity()); }
    @SubscribeEvent public static void stopped(ServerStoppedEvent e) { VIEWS.remove(); }
}
