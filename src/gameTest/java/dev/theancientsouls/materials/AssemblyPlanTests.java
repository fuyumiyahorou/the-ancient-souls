package dev.theancientsouls.materials;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.equipment.EquipmentTemplate.*;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AssemblyPlanTests {
    private static FakePlayer player(GameTestHelper test) {
        var owner = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "plancrafter"));
        owner.setGameMode(GameType.SURVIVAL);
        owner.getInventory().clearContent();
        return owner;
    }

    private static List<ItemStack> example(EquipmentTemplate schema) {
        var parts = new ArrayList<ItemStack>();
        for (int i = 0; i < schema.size(); i++) parts.add(schema.options(i).getFirst());
        return parts;
    }

    private static AssemblyPlan offer(FakePlayer owner, EquipmentTemplate schema) {
        return AssemblyPlan.prepare(owner, schema, AssemblyPlan.load(owner, schema));
    }

    @GameTest(template="empty", batch="assembly_plans")
    public static void eachTemplateKeepsItsOwnPattern(GameTestHelper test) {
        var p = player(test);
        for (var schema : values())
            test.assertTrue(AssemblyPlan.save(p, schema, example(schema)), "cannot save " + schema);
        var state = PlayerState.permanent(p);
        var encoded = state.copy();
        state.remove("assembly_plans");
        test.assertTrue(AssemblyPlan.load(p, SWORD).isEmpty(), "retained a static plan");
        state.merge(encoded);
        var inv = p.getInventory();
        for (var schema : values()) {
            var parts = example(schema);
            var pattern = AssemblyPlan.load(p, schema);
            test.assertTrue(pattern.size() == parts.size(), "missing saved " + schema);
            inv.clearContent();
            for (int i = 0; i < parts.size(); i++) {
                test.assertTrue(ItemStack.matches(parts.get(i), pattern.get(i)), "wrong column " + schema + " " + i);
                inv.setItem(18 + i, parts.get(i).copy());
            }
            var plan = offer(p, schema);
            test.assertTrue(plan.count() == 1 && plan.commit(p, 1), "cannot build " + schema);
            test.assertTrue(ItemStack.matches(inv.getItem(18), schema.assemble(parts)), "wrong product " + schema);
            for (int i = 1; i < parts.size(); i++)
                test.assertTrue(inv.getItem(18 + i).isEmpty(), "free part " + schema + " " + i);
        }
        AssemblyPlan.forget(p, SWORD);
        test.assertTrue(AssemblyPlan.load(p, SWORD).isEmpty() && !AssemblyPlan.load(p, AXE).isEmpty(), "forget scope");
        test.assertTrue(AssemblyPlan.load(player(test), AXE).isEmpty(), "shared personal plans");
        test.succeed();
    }

    @GameTest(template="empty", batch="assembly_plans")
    public static void namesOnlyAndInvalidData(GameTestHelper test) {
        var p = player(test);
        var runes = p.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        var parts = example(SWORD);
        parts.getFirst().setDamageValue(12);
        parts.getFirst().set(DataComponents.CUSTOM_NAME, Component.literal("Personal blade"));
        parts.get(1).setCount(12);
        parts.get(2).enchant(runes.getHolderOrThrow(Enchantments.BANE_OF_ARTHROPODS), 2);
        test.assertTrue(AssemblyPlan.save(p, SWORD, parts), "cannot record a custom selection");
        var stored = PlayerState.permanent(p).getCompound("assembly_plans");
        var ids = stored.getList("sword", Tag.TAG_STRING);
        test.assertTrue(ids.size() == 4 && ids.getString(1).equals("minecraft:stick") &&
                ids.getString(2).equals("the_ancient_souls:wooden_sword_guard"), "saved more than item ids");
        var clean = AssemblyPlan.load(p, SWORD);
        for (var part : clean)
            test.assertTrue(part.getCount() == 1 && part.isComponentsPatchEmpty(), "copied component or count");
        clean.getFirst().setDamageValue(1);
        test.assertTrue(!AssemblyPlan.load(p, SWORD).getFirst().isDamaged(), "caller can change the stored plan");
        parts.getFirst().enchant(runes.getHolderOrThrow(Enchantments.SMITE), 1);
        test.assertTrue(!AssemblyPlan.save(p, SWORD, parts) && !AssemblyPlan.save(p, SWORD, example(AXE))
                && !AssemblyPlan.load(p, SWORD).isEmpty(), "invalid selection replaced valid plan");
        var alternative = example(SWORD);
        alternative.set(2, Equipment.guard("steel"));
        for (int i = 0; i < alternative.size(); i++) p.getInventory().setItem(i, alternative.get(i).copy());
        var substituted = AssemblyPlan.prepare(p, SWORD, alternative);
        test.assertTrue(!substituted.current(p) && substituted.count() == 0 && offer(p, SWORD).missingMask() == 4,
                "unexpected substitution");
        for (String invalid : List.of("unknown:missing", "Bad ID!", "stick", "minecraft:stick", "minecraft:air")) {
            ids.set(2, StringTag.valueOf(invalid));
            test.assertTrue(AssemblyPlan.load(p, SWORD).isEmpty(), "corrupt guard " + invalid);
        }
        ids.remove(2);
        test.assertTrue(AssemblyPlan.load(p, SWORD).isEmpty(), "truncated plan");
        stored.putString("sword", "minecraft:air");
        test.assertTrue(AssemblyPlan.load(p, SWORD).isEmpty(), "invalid tag type");
        test.succeed();
    }

    @GameTest(template="empty", batch="assembly_plans")
    public static void protectedPartsAndMatchingAxeBlades(GameTestHelper test) {
        var p = player(test);
        var inv = p.getInventory();
        var parts = example(DOUBLE_AXE);
        AssemblyPlan.save(p, DOUBLE_AXE, parts);
        var spare = parts.getFirst();
        for (int i = 0; i < 5; i++) inv.setItem(i, spare.copy());
        inv.getItem(0).setDamageValue(1);
        inv.getItem(1).set(DataComponents.CUSTOM_NAME, Component.literal("Heirloom"));
        inv.getItem(2).enchant(p.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolderOrThrow(Enchantments.UNBREAKING), 1);
        CustomData.update(DataComponents.CUSTOM_DATA, inv.getItem(3),
                tag -> tag.putInt("the_ancient_souls:honing", 5));
        inv.setItem(Inventory.SLOT_OFFHAND, spare.copy());
        inv.setItem(5, Equipment.parts(DOUBLE_AXE.assemble(parts)).get(1));
        inv.setItem(6, parts.get(3).copy());
        var protectedParts = inv.items.stream().map(ItemStack::copy).toList();
        var incomplete = offer(p, DOUBLE_AXE);
        test.assertTrue(incomplete.current(p) && incomplete.count() == 0 && incomplete.missingMask() == 6 &&
                incomplete.source(0) == 4 && incomplete.source(1) == -1 && incomplete.source(2) == -1 &&
                incomplete.source(3) == 6 && !incomplete.commit(p, 1), "counted precious or unavailable parts");
        inv.setItem(28, spare.copy());
        inv.setItem(35, parts.get(2).copy());
        var ready = offer(p, DOUBLE_AXE);
        test.assertTrue(ready.missingMask() == 0 && ready.count() == 1 && ready.source(1) == 28 &&
                ready.commit(p, 1), "could not consume two plain blades");
        test.assertTrue(ItemStack.matches(inv.getItem(4), DOUBLE_AXE.assemble(parts)) && inv.getItem(28).isEmpty()
                && inv.getItem(35).isEmpty() && inv.getItem(6).isEmpty(), "wrong double-axe accounting");
        for (int i : List.of(0, 1, 2, 3, 5))
            test.assertTrue(ItemStack.matches(inv.getItem(i), protectedParts.get(i)), "consumed special part " + i);
        test.assertTrue(ItemStack.matches(p.getOffhandItem(), spare), "used offhand");
        test.succeed();
    }

    @GameTest(template="empty", batch="assembly_plans")
    public static void cappedBatchesAndFullInventory(GameTestHelper test) {
        var p = player(test);
        var inv = p.getInventory();
        var parts = example(AXE);
        AssemblyPlan.save(p, AXE, parts);
        for (int i = 0; i < inv.items.size(); i++) inv.setItem(i, new ItemStack(Items.COAL));
        for (int i = 0; i < 9; i++) inv.setItem(i, parts.getFirst().copy());
        inv.setItem(20, parts.get(1).copyWithCount(3));
        inv.setItem(21, parts.get(1).copyWithCount(6));
        inv.setItem(35, parts.get(2).copyWithCount(10));
        var order = offer(p, AXE);
        test.assertTrue(order.count() == 8 && !order.commit(p, 0) && !order.commit(p, 9)
                && !order.commit(player(test), 1), "limit or owner mismatch");
        test.assertTrue(inv.getItem(20).getCount() == 3 && inv.getItem(35).getCount() == 10, "preview changed inputs");
        test.assertTrue(order.commit(p, 5) && !order.current(p), "partial batch failed");
        test.assertTrue(inv.getItem(20).isEmpty() && inv.getItem(21).getCount() == 4
                && inv.getItem(35).getCount() == 5, "wrong split-stack consumption");
        var next = offer(p, AXE);
        test.assertTrue(next.count() == 4 && next.commit(p, 4), "could not consume remainder");
        var product = AXE.assemble(parts);
        for (int i = 0; i < 9; i++)
            test.assertTrue(ItemStack.matches(inv.getItem(i), product), "lost output " + i);
        test.assertTrue(inv.getItem(21).isEmpty() && inv.getItem(35).getCount() == 1 &&
                inv.countItem(Items.COAL) == 24, "overcharged batch or changed unrelated items");
        test.succeed();
    }

    @GameTest(template="empty", batch="assembly_plans")
    public static void staleAndCreativeOrders(GameTestHelper test) {
        var p = player(test);
        var inv = p.getInventory();
        var parts = example(AXE);
        AssemblyPlan.save(p, AXE, parts);
        for (int i = 0; i < parts.size(); i++) inv.setItem(i, parts.get(i).copy());
        var stale = offer(p, AXE);
        inv.setItem(35, new ItemStack(Items.COAL));
        test.assertTrue(!stale.current(p) && !stale.commit(p, 1), "changed unrelated slot");
        stale = offer(p, AXE);
        inv.getItem(0).setDamageValue(2);
        test.assertTrue(!stale.commit(p, 1) && inv.getItem(0).getDamageValue() == 2, "stale changed head");
        inv.setItem(0, parts.getFirst().copy());
        stale = offer(p, AXE);
        AssemblyPlan.forget(p, AXE);
        test.assertTrue(!stale.commit(p, 1), "forgotten plan remained usable");
        AssemblyPlan.save(p, AXE, parts);
        stale = offer(p, AXE);
        p.setGameMode(GameType.CREATIVE);
        test.assertTrue(!stale.commit(p, 1), "mode change ignored");
        for (int i = 3; i < inv.items.size(); i++) inv.setItem(i, new ItemStack(Items.COAL));
        var full = offer(p, AXE);
        test.assertTrue(full.count() == 0 && full.missingMask() == 0 && !full.commit(p, 1),
                "creative output without space");
        inv.setItem(16, ItemStack.EMPTY);
        var one = offer(p, AXE);
        test.assertTrue(one.count() == 1 && one.commit(p, 1) && ItemStack.matches(inv.getItem(16), AXE.assemble(parts)),
                "creative output missing");
        for (int i = 0; i < parts.size(); i++)
            test.assertTrue(ItemStack.matches(inv.getItem(i), parts.get(i)), "creative input consumed");
        inv.setItem(16, ItemStack.EMPTY);
        test.assertTrue(!one.current(p) && !one.commit(p, 1) && inv.getItem(16).isEmpty(), "replayed identical stock");
        test.succeed();
    }
}
