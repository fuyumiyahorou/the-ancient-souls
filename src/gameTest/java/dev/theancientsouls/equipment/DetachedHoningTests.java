package dev.theancientsouls.equipment;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.materials.AssemblyInputs;
import dev.theancientsouls.materials.Materials;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class DetachedHoningTests {
    private static final String BATCH = "detached_honing";
    private static final BlockPos TABLE = new BlockPos(3, 1, 2);

    private static FakePlayer artisan(GameTestHelper test) {
        var player = AssemblyInputs.artisan(test, "tas-detached-honing");
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(test.absolutePos(TABLE.south()).getBottomCenter());
        player.getInventory().clearContent();
        test.setBlock(TABLE, Materials.ASSEMBLY_TABLE.get());
        return player;
    }

    private static PlayerInteractEvent.RightClickBlock work(GameTestHelper test, FakePlayer player) {
        var pos = test.absolutePos(TABLE);
        var hit = new BlockHitResult(pos.getCenter(), Direction.UP, pos, false);
        var event = new PlayerInteractEvent.RightClickBlock(player, InteractionHand.MAIN_HAND, pos, hit);
        NeoForge.EVENT_BUS.post(event);
        return event;
    }

    private static void practice(ItemStack gear, FakePlayer player) {
        for (int i = 0; i < 20; i++) gear.hurtAndBreak(1, player, EquipmentSlot.MAINHAND);
    }

    private static void clickTable(GameTestHelper test, FakePlayer player) {
        var pos = test.absolutePos(TABLE);
        var hit = new BlockHitResult(pos.getCenter(), Direction.UP, pos, false);
        player.gameMode.useItemOn(player, test.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
    }

    private static List<ItemStack> manualAssembly(GameTestHelper test, FakePlayer player,
                                                  ItemStack head, ItemStack spare, EquipmentTemplate expected) {
        var inventory = player.getInventory();
        inventory.clearContent();
        player.setItemInHand(InteractionHand.MAIN_HAND, head.copy());
        player.setItemInHand(InteractionHand.OFF_HAND, spare.copy());
        if (!Equipment.isHandle(spare)) inventory.setItem(10, new ItemStack(Items.STICK));
        inventory.setItem(11, new ItemStack(Items.STRING));
        var menu = AssemblyInputs.open(test, TABLE, player);
        test.assertTrue(menu.stationInputs().isEmpty() && inventory.getItem(11).is(Items.STRING)
                && (Equipment.isHandle(spare) || inventory.getItem(10).is(Items.STICK)), "open spent fittings");
        AssemblyInputs.shift(player, inventory.selected);
        if (!spare.isEmpty()) {
            menu.clicked(12, 40, ClickType.SWAP, player);
            test.assertTrue(ItemStack.matches(inventory.getItem(12), spare) && player.getOffhandItem().isEmpty(),
                    "could not move offhand part to inventory");
            AssemblyInputs.shift(player, 12);
        }
        if (!Equipment.isHandle(spare)) AssemblyInputs.shift(player, 10);
        AssemblyInputs.shift(player, 11);
        int request = menu.confirmationRequest();
        test.assertTrue(ItemStack.matches(menu.stationInputs().getItem(0), head) && player.getMainHandItem().isEmpty()
                && menu.clickMenuButton(player, request) && !menu.clickMenuButton(player, request)
                && menu.stationInputs().isEmpty(), "manual confirmation failed or replayed: " + expected);
        player.closeContainer();
        var parts = Equipment.parts(player.getMainHandItem());
        test.assertTrue(EquipmentTemplate.forParts(parts) == expected && parts.size() == expected.size()
                && player.getOffhandItem().isEmpty() && inventory.getItem(10).isEmpty() && inventory.getItem(11).isEmpty()
                && inventory.getItem(12).isEmpty() && inventory.items.stream().filter(stack -> !stack.isEmpty()).count() == 1,
            "manual assembly blocked or wrong ingredients spent: " + expected);
        return parts;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void looseHeadsOpenManualAssembly(GameTestHelper test) {
        var player = artisan(test);
        manualAssembly(test, player, Equipment.head("pickaxe", "iron"), ItemStack.EMPTY, EquipmentTemplate.PICKAXE);
        var axe = Equipment.create("axe", "iron");
        practice(axe, player);
        var blades = manualAssembly(test, player, Equipment.parts(axe).getFirst(),
            Equipment.head("axe", "steel"), EquipmentTemplate.DOUBLE_AXE);
        test.assertTrue(Honing.read(blades.getFirst()).ready() && blades.get(3).is(Equipment.head("axe", "steel").getItem()),
            "offhand axe head should select a double axe even with a ready primary");
        var sword = manualAssembly(test, player, Equipment.head("sword", "iron"), Equipment.guard("bronze"),
            EquipmentTemplate.SWORD);
        test.assertTrue(sword.get(3).is(Equipment.guard("bronze").getItem()), "offhand sword guard was ignored");
        var grip = Equipment.parts(Equipment.create("axe", "wooden")).get(1);
        grip.setDamageValue(12);
        var wooden = manualAssembly(test, player, Equipment.head("axe", "wooden"), grip, EquipmentTemplate.AXE);
        test.assertTrue(wooden.get(1).getDamageValue() == 12 && Honing.read(wooden.getFirst()).reinforcement() == 0,
            "worn grip was spent as a raw reinforcement stick");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void readyHeadAndRawSupplyNeedExplicitAction(GameTestHelper test) {
        var player = artisan(test);
        var axe = Equipment.create("axe", "wooden");
        practice(axe, player);
        player.setItemInHand(InteractionHand.MAIN_HAND, Equipment.parts(axe).getFirst());
        player.getInventory().setItem(10, new ItemStack(Items.STICK));
        player.getInventory().setItem(11, new ItemStack(Items.STRING));
        AssemblyInputs.honePower(test,test.absolutePos(TABLE),player);
        test.assertTrue(Honing.read(player.getMainHandItem()).keen() == 1,
            "confirmed power missing");
        player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.STICK, 2));
        clickTable(test, player);
        test.assertTrue(player.containerMenu instanceof dev.theancientsouls.materials.AssemblyMenu
                && Honing.read(player.getMainHandItem()).reinforcement()==0 && player.getOffhandItem().getCount()==2,
                "offhand material spent before confirmation");
        player.closeContainer();
        player.setShiftKeyDown(true);
        clickTable(test,player);
        var head = player.getMainHandItem();
        test.assertTrue(Equipment.isHead(head) && Honing.read(head).reinforcement() == 1
                && Honing.read(head).keen() == 1 && player.getOffhandItem().getCount() == 1
                && player.getInventory().getItem(10).getCount() == 1 && player.getInventory().getItem(11).getCount() == 1,
            "matching raw stick did not reinforce the loose blade exactly once");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void looseBladeHonesAndChangesReassembledSword(GameTestHelper test) {
        var player = artisan(test);
        var sword = Equipment.create("sword", "iron");
        var before = sword.get(DataComponents.ATTRIBUTE_MODIFIERS);
        practice(sword, player);
        var parts = Equipment.parts(sword);
        var blade = parts.getFirst();
        int wear = blade.getDamageValue();
        test.assertTrue(Honing.read(blade).ready() && wear > 0, "worn blade did not retain practice");
        player.setItemInHand(InteractionHand.MAIN_HAND, blade.copy());
        AssemblyInputs.honePower(test,test.absolutePos(TABLE),player);
        var honed = player.getMainHandItem().copy();
        var progress = Honing.read(honed);
        test.assertTrue(honed.is(blade.getItem()) && progress.keen() == 1 && progress.practice() == 0
            && honed.getDamageValue()==wear, "loose blade honing failed or changed wear");
        parts.set(0, honed);
        var rebuilt = Equipment.withParts(sword, parts);
        test.assertTrue(!rebuilt.isEmpty() && !before.equals(rebuilt.get(DataComponents.ATTRIBUTE_MODIFIERS))
            && Honing.read(Equipment.parts(rebuilt).getFirst()).keen() == 1,
            "loose blade choice did not change reassembled sword performance");
        parts.set(0, Equipment.head("sword", "steel"));
        var swapped = Equipment.withParts(rebuilt, parts);
        test.assertTrue(!swapped.isEmpty() && Honing.read(Equipment.parts(swapped).getFirst()).keen() == 0
            && Honing.read(honed).keen() == 1, "honing leaked to a replacement blade");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void secondaryAxeHeadKeepsIndependentProgress(GameTestHelper test) {
        var player = artisan(test);
        var axe = EquipmentTemplate.DOUBLE_AXE.assemble(List.of(
            Equipment.head("axe", "iron"), Equipment.head("axe", "steel"),
            new ItemStack(Items.STICK), new ItemStack(Items.STRING)));
        test.assertTrue(!axe.isEmpty(), "double axe did not assemble");
        practice(axe, player);
        var parts = Equipment.parts(axe);
        var primary = parts.getFirst().copy();
        var secondary = parts.get(3);
        var before = axe.get(DataComponents.ATTRIBUTE_MODIFIERS);
        test.assertTrue(Honing.read(secondary).ready(), "secondary head did not gain its own practice");
        player.setItemInHand(InteractionHand.MAIN_HAND, secondary);
        AssemblyInputs.honePower(test,test.absolutePos(TABLE),player);
        parts.set(3, player.getMainHandItem().copy());
        var rebuilt = Equipment.withParts(axe, parts);
        var restored = Equipment.parts(rebuilt);
        test.assertTrue(!rebuilt.isEmpty() && ItemStack.matches(primary, restored.getFirst())
            && Honing.read(restored.get(3)).keen() == 1
            && !before.equals(rebuilt.get(DataComponents.ATTRIBUTE_MODIFIERS)),
            "secondary axe honing altered the primary or failed to change the completed axe");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void armorPlateAndBowLimbPreserveWear(GameTestHelper test) {
        var player = artisan(test);
        for (String id : List.of("steel_chestplate", "steel_bow", "steel_crossbow")) {
            boolean ranged = id.endsWith("bow");
            var fitted = Equipment.assemble(Fittings.core(id), new ItemStack(Items.STICK),
                new ItemStack(Items.STRING));
            test.assertTrue(!fitted.isEmpty(), "fitted item failed to assemble: " + id);
            practice(fitted, player);
            var parts = Equipment.parts(fitted);
            var core = parts.getFirst();
            int oldMax = core.getMaxDamage();
            int oldWear = core.getDamageValue();
            player.setItemInHand(InteractionHand.MAIN_HAND, core);
            player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
            AssemblyInputs.honePower(test,test.absolutePos(TABLE),player);
            var honed = player.getMainHandItem().copy();
            test.assertTrue(Honing.read(honed).keen() == 1 && (ranged
                    ? honed.getMaxDamage() == oldMax && honed.getDamageValue() == oldWear && Honing.power(honed) == 8
                    : honed.getMaxDamage() > oldMax)
                && honed.getDamageValue() > 0 && honed.getDamageValue() <= oldWear + 1,
                "loose fitted core lost its practice or wear: " + id);
            parts.set(0, honed);
            var rebuilt = Equipment.withParts(fitted, parts);
            test.assertTrue(!rebuilt.isEmpty() && (ranged
                    ? rebuilt.getMaxDamage() == fitted.getMaxDamage()
                            && dev.theancientsouls.traits.RangedTraits.damagePercent(rebuilt) == 123
                    : rebuilt.getMaxDamage() > fitted.getMaxDamage())
                && Honing.read(Equipment.parts(rebuilt).getFirst()).keen() == 1,
                "honed plate or bow limb did not survive assembly: " + id);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void rejectsWrongMaterialsAndCapsReinforcement(GameTestHelper test) {
        var player = artisan(test);
        var loose = Equipment.head("sword", "iron");
        player.setShiftKeyDown(true);
        player.setItemInHand(InteractionHand.MAIN_HAND, loose);
        work(test, player);
        test.assertTrue(Honing.read(player.getMainHandItem()).keen() == 0,
            "unpracticed blade was honed");
        player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.COAL, 16));
        work(test, player);
        test.assertTrue(Honing.read(player.getMainHandItem()).reinforcement() == 0
            && player.getOffhandItem().getCount() == 16, "wrong metal was spent");
        player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.IRON_INGOT, 14));
        for (int level = 1; level <= 4; level++) {
            work(test, player);
            test.assertTrue(Honing.read(player.getMainHandItem()).reinforcement() == level
                && player.getOffhandItem().getCount() == 14 - level * (level + 1) / 2,
                "reinforcement did not charge its escalating cost " + level);
        }
        var before = player.getMainHandItem().copy();
        work(test, player);
        test.assertTrue(ItemStack.matches(before, player.getMainHandItem())
            && player.getOffhandItem().getCount() == 4, "underpayment granted level five");
        player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.IRON_INGOT, 5));
        work(test, player);
        before = player.getMainHandItem().copy();
        work(test, player);
        test.assertTrue(Honing.read(before).reinforcement() == 5
            && ItemStack.matches(before, player.getMainHandItem()) && player.getOffhandItem().isEmpty(),
            "reinforcement passed its cap or charged a sixth level");
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_SWORD));
        player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.IRON_INGOT, 5));
        var event = work(test, player);
        test.assertTrue(player.getMainHandItem().is(Items.IRON_SWORD)
            && player.getOffhandItem().getCount() == 5 && !event.isCanceled(),
            "ordinary item was treated as a detached part");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void rareHeadAndBowLimbRequireMatchingMetal(GameTestHelper test) {
        var player = artisan(test);
        var heads = List.of(Equipment.head("axe", "frost_iron"), Fittings.core("ember_steel_bow"));
        player.setShiftKeyDown(true);
        var supplies = List.of(Materials.FROST_IRON_INGOT.get(), Materials.EMBER_STEEL_INGOT.get());
        for (int i = 0; i < heads.size(); i++) {
            player.setItemInHand(InteractionHand.MAIN_HAND, heads.get(i));
            player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.IRON_INGOT));
            work(test, player);
            test.assertTrue(Honing.read(player.getMainHandItem()).reinforcement() == 0
                && player.getOffhandItem().getCount() == 1, "common iron replaced a rare honing supply");
            player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(supplies.get(i)));
            work(test, player);
            test.assertTrue(Honing.read(player.getMainHandItem()).reinforcement() == 1
                && player.getOffhandItem().isEmpty(), "rare metal was not charged for its matching part");
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void sneakingOnlyPreviewsReadyParts(GameTestHelper test) {
        var player = artisan(test);
        var pick = Equipment.create("pickaxe", "iron");
        practice(pick, player);
        var head = Equipment.parts(pick).getFirst();
        player.setShiftKeyDown(true);
        for (var target : List.of(head,pick)) {
            player.setItemInHand(InteractionHand.MAIN_HAND, target.copy());
            var event = work(test, player);
            test.assertTrue(event.isCanceled() && player.containerMenu instanceof dev.theancientsouls.materials.AssemblyMenu menu
                    && menu.stationInputs().isEmpty() && ItemStack.matches(target,player.getMainHandItem()),
                    "sneak spent the pending choice or moved the workpiece");
            player.closeContainer();
            test.assertTrue(ItemStack.matches(target,player.getMainHandItem()),"closing preview changed the part");
        }
        player.setShiftKeyDown(false);
        test.succeed();
    }
}
