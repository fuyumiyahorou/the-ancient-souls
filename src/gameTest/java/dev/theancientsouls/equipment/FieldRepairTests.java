package dev.theancientsouls.equipment;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.materials.Materials;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FieldRepairTests {
    private static final String BATCH = "field_repair";

    private FieldRepairTests() {}

    private static FakePlayer survivor(GameTestHelper test) {
        var player = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "field_repair"));
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(test.absolutePos(new BlockPos(2, 1, 2)).getBottomCenter());
        return player;
    }

    private static ItemStack patch() { return Equipment.FIELD_PATCH.toStack(); }

    private static ItemStack sword(String metal) {
        ItemStack blade = Equipment.parts(Equipment.create("sword", metal)).getFirst();
        return EquipmentTemplate.SWORD.assemble(List.of(blade, new ItemStack(Items.STICK),
            Equipment.guard(metal), new ItemStack(Items.STRING)));
    }

    private static ItemStack setWear(ItemStack gear, int... slots) {
        var parts = Equipment.parts(gear);
        for (int slot : slots) parts.get(slot).setDamageValue(parts.get(slot).getMaxDamage());
        return Equipment.withParts(gear, parts);
    }

    private static void use(FakePlayer player) {
        NeoForge.EVENT_BUS.post(new PlayerInteractEvent.RightClickItem(player, InteractionHand.MAIN_HAND));
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void onePartAtATimeAndTwentyPercent(GameTestHelper test) {
        ItemStack broken = setWear(sword("iron"), 0, 1, 2, 3);
        test.assertTrue(!broken.isEmpty() && Equipment.broken(broken), "four worn parts were not saved");
        var old = Equipment.parts(broken);
        ItemStack current = broken;
        for (int expected = 0; expected < 4; expected++) {
            var preview = FieldRepair.preview(current, patch());
            test.assertTrue(preview != null && preview.index() == expected && !preview.result().isEmpty(),
                "wrong part priority " + expected);
            var now = Equipment.parts(preview.result());
            int max = old.get(expected).getMaxDamage();
            int limit = Math.max(1, max / 5);
            test.assertTrue(preview.max() == max && preview.limit() == limit
                    && max - now.get(expected).getDamageValue() == limit,
                "repair crossed the twenty percent cap " + expected);
            for (int other = 0; other < now.size(); other++) if (other != expected)
                test.assertTrue(ItemStack.matches(now.get(other), old.get(other)),
                    "repair changed another stored part " + other);
            current = preview.result();
            old = now;
        }
        test.assertTrue(FieldRepair.preview(current, patch()) == null && !Equipment.broken(current),
            "a capped piece could be repaired again");

        ItemStack exact = Equipment.create("axe", "iron");
        var parts = Equipment.parts(exact);
        ItemStack head = parts.getFirst();
        int limit = Math.max(1, head.getMaxDamage() / 5);
        head.setDamageValue(head.getMaxDamage() - limit);
        exact = Equipment.withParts(exact, parts);
        test.assertTrue(FieldRepair.preview(exact, patch()) == null, "exactly twenty percent spent a patch");
        parts = Equipment.parts(exact);
        parts.getFirst().setDamageValue(parts.getFirst().getDamageValue() + 1);
        exact = Equipment.withParts(exact, parts);
        var edge = FieldRepair.preview(exact, patch());
        test.assertTrue(edge != null && edge.index() == 0
                && edge.result().getDamageValue() == head.getMaxDamage() - limit,
            "one point below cap did not restore just that point");
        ItemStack detached = Equipment.parts(Equipment.create("axe", "iron")).get(1);
        detached.setDamageValue(detached.getMaxDamage());
        var grip = FieldRepair.preview(detached, patch());
        test.assertTrue(grip != null && grip.index() == 0
                && grip.result().getDamageValue() == detached.getMaxDamage() - detached.getMaxDamage() / 5
                && detached.getDamageValue() == detached.getMaxDamage(),
            "detached grip repair altered its original or missed the cap");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void rareCoreAndLoadedState(GameTestHelper test) {
        var sharp = test.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT)
            .getHolderOrThrow(Enchantments.SHARPNESS);
        var blade = Equipment.parts(Equipment.create("sword", "ember_steel")).getFirst();
        blade.enchant(sharp, 1);
        var training = new CompoundTag();
        training.putInt("practice", 37);
        var saved = new CompoundTag();
        saved.put(TheAncientSouls.MOD_ID + ":honing", training);
        blade.set(DataComponents.CUSTOM_DATA, CustomData.of(saved));
        blade.setDamageValue(blade.getMaxDamage());
        ItemStack sword = Equipment.assemble(blade, new ItemStack(Items.BONE), Materials.SINEW.toStack());
        sword.set(DataComponents.CUSTOM_NAME, Component.literal("Dune Sentinel"));
        var before = Equipment.parts(sword);
        var preview = FieldRepair.preview(sword, patch());
        test.assertTrue(preview != null && preview.index() == 0 && preview.max() > 900
                && preview.result().getHoverName().getString().equals("Dune Sentinel")
                && preview.result().getEnchantments().getLevel(sharp) == 1
                && !Equipment.broken(preview.result()), "rare blade lost name, rune or active state");
        var after = Equipment.parts(preview.result());
        test.assertTrue(before.getFirst().get(DataComponents.CUSTOM_DATA).equals(after.getFirst().get(DataComponents.CUSTOM_DATA))
                && ItemStack.matches(before.get(1), after.get(1)) && ItemStack.matches(before.get(2), after.get(2))
                && blade.getDamageValue() == blade.getMaxDamage(), "preview changed original or honing data");
        var registry = test.getLevel().registryAccess();
        var restored = ItemStack.parse(registry, preview.result().save(registry)).orElseThrow();
        test.assertTrue(ItemStack.matches(preview.result(), restored), "repaired rare piece lost components on save");

        var player = survivor(test);
        player.setShiftKeyDown(true);
        player.setItemInHand(InteractionHand.MAIN_HAND, sword.copy());
        player.setItemInHand(InteractionHand.OFF_HAND, patch());
        use(player);
        test.assertTrue(player.getOffhandItem().isEmpty()
                && ItemStack.matches(player.getMainHandItem(), preview.result()),
            "rare core charged more than one patch or differed from preview");

        ItemStack bow = Equipment.assemble(Fittings.core("ember_steel_crossbow"),
            new ItemStack(Items.STICK), new ItemStack(Items.STRING));
        bow.set(DataComponents.CUSTOM_NAME, Component.literal("Loaded"));
        bow.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.of(new ItemStack(Items.FIREWORK_ROCKET)));
        bow = setWear(bow, 0);
        test.assertTrue(net.minecraft.world.item.CrossbowItem.isCharged(bow), "loaded test bow lost ammunition during wear");
        var loaded = FieldRepair.preview(bow, patch());
        test.assertTrue(loaded != null && loaded.index() == 0
                && loaded.result().get(DataComponents.CHARGED_PROJECTILES)
                    .equals(bow.get(DataComponents.CHARGED_PROJECTILES))
                && loaded.result().getHoverName().getString().equals("Loaded"),
            "crossbow ammunition or name changed during repair");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void realUseCostAndInvalidStacks(GameTestHelper test) {
        var player = survivor(test);
        ItemStack broken = setWear(Equipment.create("sword", "iron"), 0, 1);
        ItemStack counterfeit = new ItemStack(Items.PAPER);
        counterfeit.set(DataComponents.CUSTOM_NAME, Component.literal("Field Patch"));
        ItemStack renamed = patch();
        renamed.set(DataComponents.CUSTOM_NAME, Component.literal("Field Patch"));
        ItemStack oversized = patch();
        oversized.setCount(oversized.getMaxStackSize() + 1);
        test.assertTrue(FieldRepair.preview(broken, counterfeit) == null
                && FieldRepair.preview(broken, renamed) == null
                && FieldRepair.preview(broken, oversized) == null
                && FieldRepair.preview(broken.copyWithCount(2), patch()) == null
                && FieldRepair.preview(broken, new ItemStack(Equipment.FIELD_PATCH.get(), 0)) == null
                && FieldRepair.preview(new ItemStack(Items.IRON_SWORD), patch()) == null,
            "invalid stack or a renamed substitute passed the item check");

        player.setShiftKeyDown(true);
        player.setItemInHand(InteractionHand.MAIN_HAND, broken);
        player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Equipment.FIELD_PATCH.get(), 3));
        use(player);
        use(player); // Vanilla can deliver a second use in the same tick; it must not charge again.
        var fixed = player.getMainHandItem();
        var original = Equipment.parts(broken);
        int max = original.getFirst().getMaxDamage();
        test.assertTrue(!Equipment.broken(fixed) && fixed.getDamageValue() == max - Math.max(1, max / 5)
                && Equipment.parts(fixed).get(1).getDamageValue() == original.get(1).getMaxDamage()
                && player.getOffhandItem().getCount() == 2, "real event repaired two parts or charged twice");
        test.runAfterDelay(1, () -> {
            use(player);
            var repaired = Equipment.parts(player.getMainHandItem());
            int handleMax = original.get(1).getMaxDamage();
            test.assertTrue(repaired.get(1).getDamageValue() == handleMax - Math.max(1, handleMax / 5)
                    && repaired.getFirst().getDamageValue() == max - Math.max(1, max / 5)
                    && player.getOffhandItem().getCount() == 1,
                "next tick did not charge one patch for the broken grip");
            test.succeed();
        });
    }
}
