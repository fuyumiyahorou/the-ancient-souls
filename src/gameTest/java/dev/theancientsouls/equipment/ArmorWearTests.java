package dev.theancientsouls.equipment;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** A lining is a saved, wearing part; its defense returns when that same part is repaired. */
@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ArmorWearTests {
    private static final String BATCH = "armor_wear";

    private ArmorWearTests() {}

    private static FakePlayer wearer(GameTestHelper test) {
        var player = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "armor_wear"));
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(test.absolutePos(new BlockPos(2, 1, 2)).getBottomCenter());
        return player;
    }

    private static ItemStack chestplate() {
        return Equipment.assemble(Fittings.core("steel_chestplate"),
            new ItemStack(Items.STICK), new ItemStack(Items.LEATHER));
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void liningWearsAndRepairRestoresContribution(GameTestHelper test) {
        var player = wearer(test);
        var armor = chestplate();
        test.assertTrue(!armor.isEmpty(), "steel chestplate failed to assemble");
        var before = LocalArmor.describe(player, armor, EquipmentSlot.CHEST);
        test.assertTrue(before.plate() > 0 && before.lining() > 0
                && !before.coreBroken() && !before.liningBroken(), "fresh plate and lining did not protect");

        var parts = Equipment.parts(armor);
        var lining = parts.get(2);
        int max = lining.getMaxDamage();
        test.assertTrue(max > 1 && lining.isDamageableItem(), "lining has no independent durability");
        lining.setDamageValue(max - 1);
        armor = Equipment.withParts(armor, parts);
        int coreWear = Equipment.parts(armor).getFirst().getDamageValue();
        int frameWear = Equipment.parts(armor).get(1).getDamageValue();
        armor.hurtAndBreak(1, player, EquipmentSlot.CHEST);
        var worn = Equipment.parts(armor);
        test.assertTrue(worn.get(2).getDamageValue() == max
                && worn.get(1).getDamageValue() == frameWear + 1
                && worn.getFirst().getDamageValue() >= coreWear
                && worn.getFirst().getDamageValue() <= coreWear + 1,
            "a real armor wear event did not wear the lining separately");
        var broken = LocalArmor.describe(player, armor, EquipmentSlot.CHEST);
        test.assertTrue(broken.plate() > 0 && broken.lining() == 0 && broken.liningBroken()
                && !broken.coreBroken() && broken.reduction() < before.reduction(),
            "a broken lining still contributed protection");

        var quotes = AnvilRepairs.options(armor, new ItemStack(Items.LEATHER, 2));
        var repair = quotes.stream().filter(quote -> quote.index() == 2 && !quote.result().isEmpty())
            .findFirst().orElseThrow();
        var fixed = repair.result();
        var restored = LocalArmor.describe(player, fixed, EquipmentSlot.CHEST);
        var afterParts = Equipment.parts(fixed);
        test.assertTrue(restored.lining() == before.lining() && !restored.liningBroken()
                && restored.reduction() > broken.reduction()
                && afterParts.get(2).getDamageValue() < max
                && ItemStack.matches(worn.getFirst(), afterParts.getFirst())
                && ItemStack.matches(worn.get(1), afterParts.get(1)),
            "repair changed other parts or failed to restore the same lining's protection");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void brokenCoreSuspendsAndRestoresBothParts(GameTestHelper test) {
        var player = wearer(test);
        var armor = chestplate();
        var parts = Equipment.parts(armor);
        var lining = parts.get(2).copy();
        parts.getFirst().setDamageValue(parts.getFirst().getMaxDamage());
        armor = Equipment.withParts(armor, parts);
        var suspended = LocalArmor.describe(player, armor, EquipmentSlot.CHEST);
        test.assertTrue(Equipment.broken(armor) && suspended.coreBroken()
                && suspended.plate() == 0 && suspended.lining() == 0,
            "a broken core did not suspend all protection");
        var patch = FieldRepair.preview(armor, Equipment.FIELD_PATCH.toStack());
        test.assertTrue(patch != null && patch.index() == 0, "field patch did not target the broken core");
        var fixed = patch.result();
        var restored = LocalArmor.describe(player, fixed, EquipmentSlot.CHEST);
        test.assertTrue(!Equipment.broken(fixed) && !restored.coreBroken()
                && restored.plate() > 0 && restored.lining() > 0
                && ItemStack.matches(lining, Equipment.parts(fixed).get(2)),
            "core repair did not restore the retained lining and plate");
        test.succeed();
    }
}
