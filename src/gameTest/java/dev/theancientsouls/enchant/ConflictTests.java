package dev.theancientsouls.enchant;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.materials.Materials;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.AnvilUpdateEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ConflictTests {
    private static final String BATCH = "rune_conflict";

    private static FakePlayer survivor(GameTestHelper test) {
        var p = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "tas-rune-swap"));
        p.setGameMode(GameType.SURVIVAL);
        p.getInventory().clearContent();
        return p;
    }

    private static Holder<Enchantment> key(GameTestHelper test, ResourceKey<Enchantment> id) {
        return test.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(id);
    }

    private static void swap(GameTestHelper test, FakePlayer p) {
        p.setShiftKeyDown(true);
        var click = new PlayerInteractEvent.RightClickItem(p, InteractionHand.MAIN_HAND);
        NeoForge.EVENT_BUS.post(click);
        test.assertTrue(click.isCanceled(), "field swap did not handle the interaction");
    }

    private static void conflict(GameTestHelper test, List<ItemStack> parts, int first, int second) {
        var problem = Enchanting.conflict(parts);
        test.assertTrue(problem != null && problem.first() == first && problem.second() == second
                && !problem.reason().getString().isBlank(), "incorrect offending sockets " + first + "/" + second);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void overlappingRunesRejectAssembly(GameTestHelper test) {
        var sword = Equipment.create("sword", "iron");
        var parts = Equipment.parts(sword);
        var blade = parts.getFirst();
        var sharpness = key(test, Enchantments.SHARPNESS);
        blade.enchant(sharpness, 1);
        blade.enchant(key(test, Enchantments.UNBREAKING), 1);
        net.minecraft.world.item.component.CustomData.update(DataComponents.CUSTOM_DATA, blade, tag -> {
            var grid = new net.minecraft.nbt.CompoundTag();
            grid.putInt("minecraft:sharpness", 39);
            grid.putInt("minecraft:unbreaking", 7);
            tag.put(TheAncientSouls.MOD_ID + ":enchantment_grid", grid);
        });
        conflict(test, parts, 0, -1);
        test.assertTrue(Equipment.withParts(sword, parts).isEmpty() && blade.getEnchantmentLevel(sharpness) == 1
                && !sword.isEnchanted(), "invalid assembly changed input or original");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void swapMustCheckOnlyTheResultingParts(GameTestHelper test) {
        var p = survivor(test);
        var silk = key(test, Enchantments.SILK_TOUCH);
        var fortune = key(test, Enchantments.FORTUNE);
        var pick = Equipment.create("pickaxe", "iron");
        var parts = Equipment.parts(pick);
        parts.getFirst().setDamageValue(32);
        parts.get(1).setDamageValue(47);
        test.assertTrue(Enchanting.put(parts.getFirst(), silk, 1) == 1, "silk head");
        pick = Equipment.withParts(pick, parts);
        pick.set(DataComponents.CUSTOM_NAME, Component.literal("Deep Vein"));
        var replacements = Equipment.parts(Equipment.create("pickaxe", "steel"));
        var grip = replacements.get(1);
        grip.setDamageValue(23);
        test.assertTrue(Enchanting.put(grip, fortune, 3) == 3, "fortune grip");
        p.setItemInHand(InteractionHand.MAIN_HAND, pick.copy());
        p.setItemInHand(InteractionHand.OFF_HAND, grip.copy());
        var proposed = Equipment.parts(pick);
        proposed.set(1, grip);
        conflict(test, proposed, 0, 1);
        swap(test, p);
        test.assertTrue(ItemStack.matches(pick, p.getMainHandItem()) && ItemStack.matches(grip, p.getOffhandItem())
                && p.getInventory().items.stream().filter(s -> !s.isEmpty()).count() == 1,
                "blocked grip swap consumed a part, changed the pick or copied the previous grip");

        var newHead = replacements.getFirst();
        test.assertTrue(Enchanting.put(newHead, fortune, 3) == 3, "fortune head");
        p.setItemInHand(InteractionHand.OFF_HAND, newHead.copy());
        swap(test, p);
        var result = p.getMainHandItem();
        var installed = Equipment.parts(result);
        test.assertTrue(ItemStack.matches(parts.getFirst(), p.getOffhandItem())
                && ItemStack.matches(newHead, installed.getFirst()) && ItemStack.matches(parts.get(1), installed.get(1))
                && result.getEnchantments().getLevel(silk) == 0 && result.getEnchantments().getLevel(fortune) == 3
                && pick.getHoverName().equals(result.getHoverName()), "removed silk head still blocked its replacement");
        swap(test, p);
        test.assertTrue(ItemStack.matches(pick, p.getMainHandItem()) && ItemStack.matches(newHead, p.getOffhandItem()),
                "returning the original head changed wear or layout");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void dormantRuneBlocksConflictingSwapAfterReload(GameTestHelper test) {
        var p = survivor(test);
        var silk = key(test, Enchantments.SILK_TOUCH);
        var fortune = key(test, Enchantments.FORTUNE);
        var pick = Equipment.create("pickaxe", "iron");
        var parts = Equipment.parts(pick);
        var grip = parts.get(1);
        test.assertTrue(Enchanting.put(grip, fortune, 3) == 3, "initial grip");
        grip.setDamageValue(grip.getMaxDamage());
        var worn = Equipment.withParts(pick, parts);
        var access = p.registryAccess();
        var restored = ItemStack.parse(access, worn.save(access)).orElseThrow();
        test.assertTrue(!restored.isEnchanted() && ItemStack.matches(Equipment.parts(restored).get(1), grip),
                "inactive grip's rune activated or disappeared in storage");
        var spare = Equipment.parts(Equipment.create("pickaxe", "diamond")).getFirst();
        test.assertTrue(Enchanting.put(spare, silk, 1) == 1, "spare head");
        var next = Equipment.parts(restored);
        next.set(0, spare);
        conflict(test, next, 0, 1);
        test.assertTrue(Equipment.withParts(restored, next).isEmpty(), "dormant conflict allowed");
        p.setItemInHand(InteractionHand.MAIN_HAND, restored.copy());
        p.setItemInHand(InteractionHand.OFF_HAND, spare.copy());
        swap(test, p);
        test.assertTrue(ItemStack.matches(restored, p.getMainHandItem()) && ItemStack.matches(spare, p.getOffhandItem()),
                "swapping around a broken grip bypassed incompatibility");
        grip.setDamageValue(0);
        test.assertTrue(Equipment.withParts(restored, parts).getEnchantments().getLevel(fortune) == 3,
                "restoring grip durability lost its original rune");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void sameLevelCarriesLeaveIndividualRunesIntact(GameTestHelper test) {
        var sharp = key(test, Enchantments.SHARPNESS);
        var sword = EquipmentTemplate.SWORD;
        var blade = Equipment.parts(Equipment.create("sword", "iron")).getFirst();
        var inputs = List.of(blade, new ItemStack(Items.STICK), Equipment.guard("iron"), new ItemStack(Items.STRING));
        for (int i=0; i<3; i++) {
            int level = i==2 ? 3 : 2;
            test.assertTrue(Enchanting.put(inputs.get(i), sharp, level) == level, "initial sharpness " + i);
        }
        var assembled = sword.assemble(inputs);
        var parts = Equipment.parts(assembled);
        test.assertTrue(parts.size() == 4 && Enchanting.conflict(parts) == null
                && assembled.getEnchantments().getLevel(sharp) == 4, "II + II + III did not carry to IV");
        int cap = Enchanting.cap(sharp);
        for (int i=0; i<parts.size(); i++) {
            var part = parts.get(i);
            int expected = switch(i) { case 0,1 -> 2; case 3 -> 3; default -> 0; };
            test.assertTrue(part.getEnchantments().getLevel(sharp) == expected, "combined level written to part " + i);
            test.assertTrue(Enchanting.put(part, sharp, cap) == cap, "could not reach individual cap " + i);
        }
        var strongest = Equipment.withParts(assembled, parts);
        test.assertTrue(strongest.getEnchantments().getLevel(sharp) == cap+2
                && Equipment.parts(strongest).stream().allMatch(s -> s.getEnchantments().getLevel(sharp) == cap),
                "four equal capped runes must carry twice on the sword only");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void rejectInvalidSinglePartsAtTheirStoredIndex(GameTestHelper test) {
        var pick = Equipment.create("pickaxe", "iron");
        var fortune = key(test, Enchantments.FORTUNE);
        var excessive = Equipment.parts(pick);
        excessive.get(1).enchant(fortune, Enchanting.cap(fortune)+1);
        var wrong = Equipment.parts(pick);
        wrong.get(2).enchant(key(test, Enchantments.FEATHER_FALLING), 1);
        var mixed = Equipment.parts(pick);
        mixed.getFirst().enchant(key(test, Enchantments.SILK_TOUCH), 1);
        mixed.getFirst().enchant(fortune, 1);
        conflict(test, excessive, 1, -1);
        conflict(test, wrong, 2, -1);
        conflict(test, mixed, 0, -1);
        for (var invalid : List.of(excessive, wrong, mixed)) {
            test.assertTrue(Equipment.withParts(pick, invalid).isEmpty() && !pick.isEnchanted(),
                    "diagnostic disagreed with assembly or mutated the old item");
        }
        test.succeed();
    }

    private static ItemStack transfer(GameTestHelper test, FakePlayer player, ItemStack part, Holder<Enchantment> rune) {
        var book = new ItemStack(Items.ENCHANTED_BOOK);
        test.assertTrue(Enchanting.put(book, rune, 1) == 1, "prepare anvil book");
        var event = new AnvilUpdateEvent(part, book, "", 0, player);
        NeoForge.EVENT_BUS.post(event);
        var result = event.getOutput();
        test.assertTrue(!event.isCanceled() && result.getEnchantments().getLevel(rune) == 1
                && !part.isEnchanted() && event.getMaterialCost() == 1 && event.getCost() > 0,
                "could not transfer " + rune.getRegisteredName() + " to " + part);
        return result;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void genericGripsAcceptCrossbowRunesButBowsDoNot(GameTestHelper test) {
        var player = survivor(test);
        var charge = key(test, Enchantments.QUICK_CHARGE);
        for (var item : List.of(Items.STICK, Items.BAMBOO, Items.BONE)) {
            var grip = transfer(test, player, new ItemStack(item), charge);
            var tie = new ItemStack(Items.STRING);
            var bow = List.of(Fittings.core("bow"), grip, tie);
            conflict(test, bow, 1, -1);
            var crossbow = Equipment.assemble(Fittings.core("crossbow"), grip, tie);
            test.assertTrue(crossbow.getEnchantments().getLevel(charge) == 1
                    && EquipmentTemplate.BOW.assemble(bow).isEmpty(), "target check for " + item);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void genericBindingsAcceptBootRunesButHelmetsDoNot(GameTestHelper test) {
        var player = survivor(test);
        var feather = key(test, Enchantments.FEATHER_FALLING);
        for (var part : List.of(new ItemStack(Items.LEATHER), new ItemStack(Items.STRING),
                Materials.PLANT_FIBER.toStack(), Materials.REDCRAG_SCALE.toStack())) {
            var lining = transfer(test, player, part, feather);
            var grip = new ItemStack(Items.STICK);
            var helmet = List.of(Fittings.core("iron_helmet"), grip, lining);
            conflict(test, helmet, 2, -1);
            test.assertTrue(Equipment.assemble(Fittings.core("iron_boots"), grip, lining)
                    .getEnchantments().getLevel(feather) == 1 && EquipmentTemplate.HELMET.assemble(helmet).isEmpty(),
                    "foot armor only rune escaped via " + part);
        }
        test.succeed();
    }
}
