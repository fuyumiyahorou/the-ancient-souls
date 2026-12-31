package dev.theancientsouls.materials;

import dev.theancientsouls.TheAncientSouls;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.goat.Goat;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameRules;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;

/** Add at most one of each material to vanilla livestock loot. Custom species own their loot tables. */
@EventBusSubscriber(modid = TheAncientSouls.MOD_ID)
public final class AnimalHarvest {
    private AnimalHarvest() {}

    private static int sinewChance(EntityType<?> type) {
        if (type == EntityType.HOGLIN) return 50;
        if (type == EntityType.COW || type == EntityType.MOOSHROOM || type == EntityType.GOAT) return 40;
        if (type == EntityType.SHEEP || type == EntityType.PIG) return 25;
        return 0;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void harvest(LivingDropsEvent event) {
        if (event.isCanceled() || !(event.getEntity() instanceof Animal animal) || animal.isBaby()
                || !(animal.level() instanceof ServerLevel level)
                || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT)) return;
        int chance = sinewChance(animal.getType());
        if (chance == 0) return;
        // Meat-bearing animals have guaranteed base drops. Respect a suppressed table.
        // Vanilla goats are different: a legitimate adult kill normally drops no items.
        if (animal.getType() != EntityType.GOAT && event.getDrops().isEmpty()) return;
        int bonus = 0;
        if (event.getSource().getEntity() instanceof Player hunter && !hunter.isCreative() && !hunter.isSpectator()) {
            var looting = level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.LOOTING);
            bonus = 10 * Math.min(3, EnchantmentHelper.getEnchantmentLevel(looting, hunter));
        }
        roll(event, animal, Materials.SINEW.get(), chance + bonus);
        if (animal instanceof Goat goat) {
            int horns = (goat.hasLeftHorn() ? 1 : 0) + (goat.hasRightHorn() ? 1 : 0);
            // A goat horn already awarded by a pack can be crafted into this material.
            if (horns > 0 && event.getDrops().stream().noneMatch(drop -> drop.getItem().is(Items.GOAT_HORN)))
                roll(event, goat, Materials.HARD_HORN.get(), 25 * horns + bonus);
        }
    }

    private static void roll(LivingDropsEvent event, Animal animal, Item item, int percent) {
        if (event.getDrops().stream().noneMatch(drop -> drop.getItem().is(item)) && animal.getRandom().nextInt(100) < percent) {
            var drop = new ItemEntity(animal.level(), animal.getX(), animal.getY(), animal.getZ(), item.getDefaultInstance());
            drop.setDefaultPickUpDelay();
            event.getDrops().add(drop);
        }
    }
}
