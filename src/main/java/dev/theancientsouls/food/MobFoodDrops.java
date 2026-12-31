package dev.theancientsouls.food;

import dev.theancientsouls.expedition.Hunters;
import it.unimi.dsi.fastutil.objects.ReferenceArraySet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** One independent food roll after the ordinary loot, cooking and encounter rules have run. */
@EventBusSubscriber(modid = MOD_ID)
public final class MobFoodDrops {
    public static final ResourceLocation SEQUENCE = ResourceLocation.fromNamespaceAndPath(MOD_ID, "mob_food_drops");
    private static final EquipmentSlot[] SLOTS = EquipmentSlot.values();
    private static final Map<Mob, Set<ItemStack>> CARRIED = new WeakHashMap<>();

    private MobFoodDrops() {}

    private static boolean eligible(Mob mob) {
        // The nightweaver is the one vanilla-backed species with its own edible drop (spider eye).
        return MOD_ID.equals(EntityType.getKey(mob.getType()).getNamespace())
                || mob.getType() == EntityType.SPIDER && mob.hasCustomName()
                && "nightweaver".equals(mob.getPersistentData().getString(Hunters.HUNTER));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void rememberEquipment(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof Mob mob) || !(mob.level() instanceof ServerLevel) || !eligible(mob)) return;
        // Mob drops the original stack and clears its slot before LivingDropsEvent. Match by
        // identity so a carried fish cannot exempt an identical fish rolled by the loot table.
        // A cancelled or converted death need not produce a drops event, hence weak keys.
        CARRIED.remove(mob);
        for (var slot : SLOTS) {
            var stack = mob.getItemBySlot(slot);
            if (stack.has(DataComponents.FOOD))
                CARRIED.computeIfAbsent(mob, ignored -> new ReferenceArraySet<>()).add(stack);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void drops(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof Mob mob) || !(mob.level() instanceof ServerLevel level) || !eligible(mob)) return;
        var carried = CARRIED.remove(mob);
        if (event.isCanceled()) return;
        boolean rejected = false;
        for (var it = event.getDrops().iterator(); it.hasNext();) {
            var stack = it.next().getItem();
            if (!stack.has(DataComponents.FOOD) || carried != null && carried.contains(stack)) continue;
            if (!rejected) {
                if (level.getRandomSequence(SEQUENCE).nextInt(5) < 2) return;
                rejected = true;
            }
            it.remove();
        }
    }
}
