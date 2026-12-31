package dev.theancientsouls.equipment;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class BlastArmorTests {
    private static ItemStack armor(String id) {
        return Equipment.assemble(Fittings.core(id), new ItemStack(Items.STICK), new ItemStack(Items.STRING));
    }

    private static void check(GameTestHelper test, ArmorStand stand, double blast, double regular) {
        stand.tick();
        double actual = stand.getAttributeValue(Attributes.EXPLOSION_KNOCKBACK_RESISTANCE);
        double normal = stand.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE);
        test.assertTrue(Math.abs(actual - blast) < .0001 && Math.abs(normal - regular) < .0001,
                "blast/normal " + actual + "/" + normal + ", expected " + blast + "/" + regular);
    }

    @GameTest(template = "empty", batch = "blast_plates")
    public static void plateWearAndRemoval(GameTestHelper test) {
        var stand = new ArmorStand(test.getLevel(), 0, 100, 0);
        var chest = armor("rock_shell_chestplate");
        stand.setItemSlot(EquipmentSlot.MAINHAND, chest.copy());
        check(test, stand, 0, 0);
        stand.setItemSlot(EquipmentSlot.CHEST, chest);
        check(test, stand, .125, .1);
        stand.setItemSlot(EquipmentSlot.HEAD, armor("rock_shell_helmet"));
        check(test, stand, .25, .2);
        chest.setDamageValue(chest.getMaxDamage() - 1);
        check(test, stand, .125, .1);
        var repaired = AnvilRepairs.options(chest, new ItemStack(KitArmor.shell(), 2)).getFirst().result();
        stand.setItemSlot(EquipmentSlot.CHEST, repaired);
        check(test, stand, .25, .2);
        stand.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
        stand.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
        check(test, stand, 0, 0);
        test.succeed();
    }

    @GameTest(template = "empty", batch = "blast_plates")
    public static void blastProtectionAddsOnce(GameTestHelper test) {
        var stand = new ArmorStand(test.getLevel(), 0, 100, 0);
        var rune = test.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolderOrThrow(Enchantments.BLAST_PROTECTION);
        var chest = armor("diamond_chestplate");
        chest.enchant(rune, 2);
        stand.setItemSlot(EquipmentSlot.CHEST, chest);
        check(test, stand, .05 + .30, 0);
        var helm = armor("netherite_helmet");
        helm.enchant(rune, 4);
        stand.setItemSlot(EquipmentSlot.HEAD, helm);
        check(test, stand, 1, .1);
        stand.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
        stand.setItemSlot(EquipmentSlot.CHEST, armor("bronze_chestplate"));
        check(test, stand, 0, 0);
        test.succeed();
    }
}
