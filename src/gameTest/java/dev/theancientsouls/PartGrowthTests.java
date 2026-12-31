package dev.theancientsouls;

import dev.theancientsouls.materials.AssemblyInputs;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.materials.Materials;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.AnvilUpdateEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class PartGrowthTests {
    private static FakePlayer survivor(GameTestHelper test) {
        var p = AssemblyInputs.artisan(test,"tas-growth");
        p.setGameMode(GameType.SURVIVAL);
        p.setPos(test.absolutePos(new BlockPos(2, 1, 2)).getCenter());
        return p;
    }

    private static CompoundTag growth(ItemStack part) {
        return part.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag()
            .getCompound(TheAncientSouls.MOD_ID + ":honing");
    }

    private static void table(FakePlayer player, BlockPos pos) {
        var hit = new BlockHitResult(pos.getCenter(), Direction.UP, pos, false);
        NeoForge.EVENT_BUS.post(new PlayerInteractEvent.RightClickBlock(player, InteractionHand.MAIN_HAND, pos, hit));
    }

    private static void use(FakePlayer p) {
        NeoForge.EVENT_BUS.post(new PlayerInteractEvent.RightClickItem(p, InteractionHand.MAIN_HAND));
    }

    @GameTest(template = "empty")
    public static void partGrowth(GameTestHelper test) {
        var p = survivor(test);
        var station = new BlockPos(3, 1, 2);
        test.setBlock(station, Materials.ASSEMBLY_TABLE.get());
        var at = test.absolutePos(station);
        var gear = Equipment.create("axe", "iron");
        var parts = Equipment.parts(gear);
        for (int i = 0; i < 19; i++) gear.hurtAndBreak(1, p, EquipmentSlot.MAINHAND);
        var used = Equipment.parts(gear);
        for (var part : used) test.assertTrue(growth(part).getInt("practice") == 19, "practice counted twice");
        p.setItemInHand(InteractionHand.MAIN_HAND, used.get(1));
        table(p, at);
        test.assertTrue(ItemStack.matches(p.getMainHandItem(), used.get(1)), "early honing changed handle");
        var bow = Equipment.assemble(Fittings.core("bow"), used.get(1), parts.get(2));
        bow.hurtAndBreak(1, p, EquipmentSlot.MAINHAND);
        var after = Equipment.parts(bow);
        test.assertTrue(growth(after.get(1)).getInt("practice") == 20 && growth(after.get(2)).getInt("practice") == 1,
            "fitted equipment shared progress between slots");
        p.setItemInHand(InteractionHand.MAIN_HAND, after.get(1));
        AssemblyInputs.honePower(test,at,p);
        p.setShiftKeyDown(true);
        var handle = p.getMainHandItem().copy();
        test.assertTrue(growth(handle).getInt("keen") == 1 && growth(handle).getInt("practice") == 0
            && handle.getMaxDamage() == 247 && handle.isDamaged(), "honing did not preserve wear");
        p.setItemInHand(InteractionHand.OFF_HAND, parts.get(1).copy());
        table(p, at);
        test.assertTrue(ItemStack.matches(p.getOffhandItem(), parts.get(1)) && ItemStack.matches(p.getMainHandItem(), handle),
            "a detached part was consumed as raw material");
        p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.STICK, 2));
        table(p, at);
        table(p, at);
        test.assertTrue(p.getOffhandItem().getCount() == 1 && growth(p.getMainHandItem()).getInt("reinforcement") == 1,
            "insufficient material charged or granted another level");
        p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.STICK, 19));
        for (int i = 0; i < 5; i++) table(p, at);
        handle = p.getMainHandItem().copy();
        test.assertTrue(p.getOffhandItem().getCount() == 5 && growth(handle).getInt("reinforcement") == 5
            && handle.getMaxDamage() == 295, "wrong reinforcement cost, cap or capacity");

        gear.hurtAndBreak(1, p, EquipmentSlot.MAINHAND);
        var trained = Equipment.parts(gear);
        p.setItemInHand(InteractionHand.MAIN_HAND, trained.get(2));
        p.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        p.setShiftKeyDown(true);
        table(p, at);
        p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.STRING));
        table(p, at);
        var binding = p.getMainHandItem();
        test.assertTrue(growth(binding).getInt("resilient") == 1 && binding.getMaxDamage() == 166
            && p.getOffhandItem().isEmpty(), "binding choice or reinforcement failed");
        var rebuilt = Equipment.assemble(trained.getFirst(), handle, binding);
        test.assertTrue(Equipment.level(rebuilt) == Equipment.level(gear), "growth changed the skill gate");
        var registry = test.getLevel().registryAccess();
        var restored = Equipment.parts(ItemStack.parse(registry, rebuilt.save(registry)).orElseThrow());
        test.assertTrue(ItemStack.matches(restored.get(1), handle) && ItemStack.matches(restored.get(2), binding)
            && ItemStack.matches(restored.getFirst(), trained.getFirst()), "growth lost or moved between parts");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void portableRepair(GameTestHelper test) {
        var p = survivor(test);
        var level = test.getLevel();
        var sharp = level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SHARPNESS);
        var blade = Equipment.parts(Equipment.create("sword", "iron")).getFirst();
        blade.enchant(sharp, 1);
        var sword = Equipment.assemble(blade, new ItemStack(Items.STICK), Materials.PLANT_FIBER.toStack());
        sword.set(DataComponents.CUSTOM_NAME, Component.literal("Sentinel"));
        sword.hurtAndBreak(360, p, EquipmentSlot.MAINHAND);
        var broken = Equipment.parts(sword);
        test.assertTrue(Equipment.broken(sword) && Equipment.inactive(broken.get(2)), "expected a broken blade and binding");
        var recipe = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, CraftingInput.of(2, 1,
            List.of(Materials.STONE_BLANK.toStack(), Materials.PLANT_FIBER.toStack())), level).orElseThrow().value();
        test.assertTrue(recipe.getResultItem(level.registryAccess()).is(Equipment.FIELD_PATCH.get())
            && !recipe.matches(CraftingInput.of(2, 1, List.of(Materials.STONE_BLANK.toStack(), broken.get(2))), level),
            "patch recipe missing or consumed a detached binding");
        p.setItemInHand(InteractionHand.MAIN_HAND, sword);
        p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Equipment.FIELD_PATCH.get(), 3));
        p.setShiftKeyDown(true);
        use(p);
        use(p);
        var repaired = p.getMainHandItem();
        var parts = Equipment.parts(repaired);
        test.assertTrue(!Equipment.broken(repaired) && repaired.getDamageValue() == 288 && p.getOffhandItem().getCount() == 2
            && repaired.getEnchantments().getLevel(sharp) == 1 && repaired.getHoverName().getString().equals("Sentinel")
            && ItemStack.matches(parts.get(2), broken.get(2)) && growth(parts.getFirst()).equals(growth(broken.getFirst())),
            "field repair lost data, crossed 20% or charged twice");
        p.setItemInHand(InteractionHand.MAIN_HAND, parts.get(2));
        use(p);
        use(p);
        var binding = p.getMainHandItem();
        test.assertTrue(binding.getDamageValue() == 80 && p.getOffhandItem().getCount() == 1 &&
            growth(binding).equals(growth(broken.get(2))), "detached repair did not respect growth or cap");
        var anvil = new AnvilUpdateEvent(binding, new ItemStack(Materials.PLANT_FIBER.get(), 2), "", 0, p);
        NeoForge.EVENT_BUS.post(anvil);
        test.assertTrue(!anvil.getOutput().isEmpty() && !anvil.getOutput().isDamaged() && anvil.getMaterialCost() == 2
            && growth(anvil.getOutput()).equals(growth(binding)), "anvil could not finish the repair");
        test.succeed();
    }
}
