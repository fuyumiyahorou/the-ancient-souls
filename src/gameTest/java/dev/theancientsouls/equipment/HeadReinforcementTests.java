package dev.theancientsouls.equipment;

import dev.theancientsouls.TheAncientSouls;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class HeadReinforcementTests {
    private static ItemStack upgrade(ItemStack blade, int levels) {
        for (int i = 0; i < levels; i++) blade = Honing.preview(blade, Honing.Improvement.REINFORCE).result();
        return blade;
    }

    private static ItemStack assemble(ItemStack blade) {
        return Equipment.assemble(blade, new ItemStack(Items.STICK), new ItemStack(Items.STRING));
    }

    private static double damage(String material, int rank) {
        return assemble(upgrade(Equipment.head("sword", material), rank)).getAttributeModifiers().modifiers().stream()
                .filter(mod -> mod.attribute().equals(Attributes.ATTACK_DAMAGE))
                .mapToDouble(mod -> mod.modifier().amount()).sum();
    }

    @GameTest(template = "empty", batch = "head_reinforcement")
    public static void reinforcedIronCrossesSteel(GameTestHelper test) {
        double iron = damage("iron", 5);
        test.assertTrue(Math.abs(iron / damage("iron", 0) - 1.3) < .0001 && iron > damage("steel", 0)
                && iron < damage("ember_steel", 0) && damage("steel", 5) > iron, "incorrect tier crossover");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "head_reinforcement")
    public static void wornHeadTransfersAndRepairs(GameTestHelper test) {
        var access = test.getLevel().registryAccess();
        var sharp = access.registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SHARPNESS);
        var blade = Equipment.head("axe", "iron");
        blade.setDamageValue(180);
        blade.enchant(sharp, 1);
        var promoted = upgrade(blade, 3);
        var axe = assemble(promoted);
        var saved = ItemStack.parse(access, axe.save(access)).orElseThrow();
        var parts = Equipment.parts(saved);
        test.assertTrue(blade.getMaxDamage() == 360 && blade.getDamageValue() == 180 && Honing.rank(blade) == 0
                && promoted.getMaxDamage() == 425 && promoted.getDamageValue() == 213 && saved.getMaxDamage() == 426
                && saved.getDamageValue() == 213 && ItemStack.matches(parts.getFirst(), promoted)
                && Honing.rank(parts.get(1)) == 0 && saved.getEnchantments().getLevel(sharp) == 1, "lost blade state");
        var ingots = new ItemStack(Items.IRON_INGOT, 2);
        for (var item : java.util.List.of(assemble(blade), saved)) {
            var quote = AnvilRepairs.options(item, ingots).getFirst();
            test.assertTrue(quote.units() == 1 && quote.result().getDamageValue() == 0
                    && Honing.rank(Equipment.parts(quote.result()).getFirst()) == Honing.rank(Equipment.parts(item).getFirst()),
                    "half wear repair cost changed");
        }
        // Old +3 data stored only the rank, with wear still measured against the original maximum.
        var old = promoted.copy();
        old.set(DataComponents.MAX_DAMAGE, 250);
        old.setDamageValue(125);
        test.assertTrue(ItemStack.matches(assemble(old), axe), "legacy rank not restored");
        old.setDamageValue(250);
        test.assertTrue(Equipment.broken(assemble(old)), "legacy broken blade revived");
        test.succeed();
    }
}
