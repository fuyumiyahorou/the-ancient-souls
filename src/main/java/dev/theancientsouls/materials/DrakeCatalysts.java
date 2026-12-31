package dev.theancientsouls.materials;

import dev.theancientsouls.ecology.RedcragDrake;
import dev.theancientsouls.infernal.wild.WildGuardian;
import dev.theancientsouls.myth.drakes.ElementalDrake;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;

/** ThreatLedger owns the hunt, loot rules and one-time settlement. Only wild species qualify here. */
public final class DrakeCatalysts {
    private DrakeCatalysts() {}

    public static ItemStack reward(Mob mob) {
        if (mob.isBaby()) return ItemStack.EMPTY;
        if (mob instanceof RedcragDrake drake)
            return new ItemStack(Materials.FLAME_GLAND.get(), (drake.denWatcher() ? 5 : 3) + drake.getRandom().nextInt(3));
        if (mob instanceof ElementalDrake drake) {
            var material = switch (drake.element()) {
                case 0 -> Materials.FLAME_GLAND;
                case 1 -> Materials.FROST_MARROW;
                case 2 -> Materials.STORM_SAC;
                default -> throw new IllegalStateException("Unknown drake element " + drake.element());
            };
            return new ItemStack(material.get(), drake.elder() ? 8 + drake.getRandom().nextInt(5)
                    : 3 + drake.getRandom().nextInt(3));
        }
        if (mob instanceof WildGuardian guardian) {
            var material = switch (guardian.kind) {
                case LAVA -> Materials.FLAME_GLAND;
                case BONE, BASIN -> Materials.UMBRAL_MARROW;
            };
            return new ItemStack(material.get(), 3 + guardian.getRandom().nextInt(3));
        }
        return ItemStack.EMPTY;
    }
}
