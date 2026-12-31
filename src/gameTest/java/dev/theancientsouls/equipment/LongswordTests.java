package dev.theancientsouls.equipment;

import dev.theancientsouls.TheAncientSouls;
import java.util.List;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class LongswordTests {
    @GameTest(template = "empty")
    public static void loadBearingGrip(GameTestHelper test) {
        var level = test.getLevel();
        var sharp = level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SHARPNESS);
        var blade = Equipment.head("sword", "ember_steel");
        blade.enchant(sharp, 2);
        blade.setDamageValue(blade.getMaxDamage() - 5);
        var sword = EquipmentTemplate.SWORD.assemble(List.of(blade, new ItemStack(Items.STICK),
            Equipment.guard("iron"), new ItemStack(Items.STRING)));
        int required = Equipment.level(sword);
        var parts = Equipment.parts(sword);
        for (int i : List.of(2, 3)) parts.get(i).setDamageValue(parts.get(i).getMaxDamage());
        parts.get(1).setDamageValue(parts.get(1).getMaxDamage() - 1);
        var equipped = Equipment.withParts(sword, parts);
        var attacker = EntityType.VINDICATOR.create(level);
        attacker.setItemSlot(EquipmentSlot.MAINHAND, equipped);
        var victim = EntityType.COW.create(level);
        test.assertTrue(!Equipment.broken(equipped) && attacker.doHurtTarget(victim) && victim.isOnFire(),
            "guard or binding suppressed final strike");
        test.assertTrue(Equipment.broken(equipped) && equipped.getEnchantments().isEmpty()
            && equipped.getAttributeModifiers().modifiers().isEmpty() && Equipment.level(equipped) == required,
            "grip failure did not suspend the weapon or changed the skill requirement");
        var second = EntityType.COW.create(level);
        test.assertTrue(!attacker.doHurtTarget(second) && !second.isOnFire(), "snapped grip still attacked");
        var loaded = ItemStack.parse(level.registryAccess(), equipped.save(level.registryAccess())).orElseThrow();
        var patch = FieldRepair.preview(loaded, Equipment.FIELD_PATCH.toStack());
        test.assertTrue(patch != null && patch.index() == 1 && !Equipment.broken(patch.result())
            && patch.result().getEnchantments().getLevel(sharp) == 2
            && patch.result().getDamageValue() == blade.getDamageValue() + 1, "grip repair lost rune or repaired blade");
        parts = Equipment.parts(loaded);
        parts.getFirst().setDamageValue(parts.getFirst().getMaxDamage());
        var both = Equipment.withParts(loaded, parts);
        var first = FieldRepair.preview(both, Equipment.FIELD_PATCH.toStack());
        test.assertTrue(first.index() == 0 && Equipment.broken(first.result()), "one patch restored two broken cores");
        var legacy = Equipment.assemble(blade, parts.get(1), parts.get(2));
        test.assertTrue(!Equipment.broken(legacy) && Equipment.parts(legacy).size() == 3, "legacy sword reinterpreted");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void mobSwordWear(GameTestHelper test) {
        var level = test.getLevel();
        var mob = EntityType.ZOMBIE.create(level);
        mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        GearPolicy.outfit(new EntityJoinLevelEvent(mob, level, false));
        var sword = mob.getMainHandItem();
        var parts = Equipment.parts(sword);
        test.assertTrue(GearPolicy.generated(sword) && parts.size() == 4
            && Equipment.isGuard(parts.get(3)) && PartGrades.key(parts.getFirst()).equals(PartGrades.key(parts.get(3))),
            "new mob still issued a legacy sword");
        var victim = EntityType.COW.create(level);
        test.assertTrue(mob.doHurtTarget(victim) && !mob.doHurtTarget(victim), "expected one accepted hit");
        for (var part : Equipment.parts(sword)) test.assertTrue(part.getDamageValue() == 1, "wrong melee wear");
        test.assertTrue(GearPolicy.generated(sword), "worn gear lost its drop origin");
        test.succeed();
    }
}
