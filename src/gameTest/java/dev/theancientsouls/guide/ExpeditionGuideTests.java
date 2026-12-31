package dev.theancientsouls.guide;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.guide.Milestone.*;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.expedition.ExpeditionItems;
import dev.theancientsouls.expedition.ExpeditionOres;
import dev.theancientsouls.materials.Materials;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class ExpeditionGuideTests {
    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }

    // A picture must be reproducible with the exact stacks exposed by the ingredient, including components.
    private static ItemStack craft(GameTestHelper test, String path) {
        var level = test.getLevel();
        var recipe = level.getRecipeManager().byKey(id(path)).orElseThrow().value();
        test.assertTrue(recipe instanceof ShapedRecipe && !recipe.isIncomplete() && !recipe.isSpecial()
                && recipe.canCraftInDimensions(3, 3), "missing guide recipe " + path);
        var shape = (ShapedRecipe)recipe;
        var cells = shape.getIngredients().stream().map(input -> input.isEmpty() ? ItemStack.EMPTY :
                Arrays.stream(input.getItems()).filter(i -> !i.isEmpty() && i.isItemEnabled(level.enabledFeatures()))
                        .filter(input::test).findFirst().orElseThrow().copy()).toList();
        var grid = CraftingInput.of(shape.getWidth(), shape.getHeight(), cells);
        var output = shape.assemble(grid, level.registryAccess());
        test.assertTrue(shape.matches(grid, level) && !output.isEmpty()
                && ItemStack.matches(output, shape.getResultItem(level.registryAccess()))
                && BuiltInRegistries.ITEM.getKey(output.getItem()).equals(id(path.substring(path.lastIndexOf('/') + 1))),
                "diagram does not match craft " + path);
        return output;
    }

    @GameTest(template = "empty", batch = "expedition_guide")
    public static void shaftAndNecklacesKeepOriginalBits(GameTestHelper test) {
        test.assertTrue(values().length == 98 && SWORD.bit() == 1L << 16 && CHARM.bit() == 1L << 26
                && GUARDIAN.bit() == 1L << 41, "changed guide save layout");
        for (var name : List.of("rime", "pyre", "chime", "spire")) {
            var p = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "guide-" + name));
            p.setGameMode(GameType.SURVIVAL);
            long original = STONE.bit() | MAP.bit() | 1L << 56;
            PlayerState.permanent(p).putLong("guide", original);
            var neck = craft(test, "accessories/" + name + "_charm");
            var shaft = craft(test, "equipment/rime_long_shaft");
            var inventory = p.getInventory();
            inventory.setItem(0, neck);
            inventory.setItem(1, shaft);
            inventory.setItem(2, ExpeditionOres.RIME_GEM.toStack());
            inventory.setItem(3, ExpeditionOres.PYRE_GEM.toStack());
            inventory.setItem(4, ExpeditionOres.CHIME_GEM.toStack());
            inventory.setItem(5, ExpeditionItems.SPIRE_SEAL.toStack());
            GuideDiscovery.scan(p);
            test.assertTrue(bits(p) == original && extraBits(p) == (ORES.bit() | SPIRE.bit()), "possession substituted for equip, dimension or old trophy");
            var rack = NonNullList.withSize(Accessories.SIZE, ItemStack.EMPTY);
            rack.set(2, inventory.removeItemNoUpdate(0));
            Accessories.replace(p, Accessories.encode(p, rack));
            GuideDiscovery.scan(p);
            test.assertTrue(bits(p) == (original | CHARM.bit()) && Accessories.equipped(p, 2).is(neck.getItem()),
                    "wrong charm progress " + name);
            var spear = EquipmentTemplate.SPEAR.assemble(List.of(
                    BuiltInRegistries.ITEM.get(id("iron_spear_head")).getDefaultInstance(),
                    inventory.removeItemNoUpdate(1), Materials.PLANT_FIBER.toStack()));
            test.assertTrue(Equipment.isSpear(spear) && Equipment.parts(spear).get(1).is(shaft.getItem()),
                    "rime spear assembly failed");
            inventory.setItem(0, spear);
            GuideDiscovery.scan(p);
            test.assertTrue(bits(p) == (original | CHARM.bit() | SWORD.bit()), "wrong spear progress");
        }
        test.succeed();
    }
}
