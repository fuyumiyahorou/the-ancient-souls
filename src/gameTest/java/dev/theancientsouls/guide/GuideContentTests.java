package dev.theancientsouls.guide;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.landmarks.FrontierRuin;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.primitive.PrimitiveCraft;
import dev.theancientsouls.traits.Linings;
import dev.theancientsouls.trauma.FieldMedicine;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.guide.Milestone.*;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class GuideContentTests {
    private static final long LEGACY = (1L << 23) | (1L << 59);

    private static void observe(GameTestHelper test, ItemStack stack, long expected) {
        var reader = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "tas-guide"));
        reader.setGameMode(GameType.SURVIVAL);
        PlayerState.permanent(reader).putLong("guide", LEGACY);
        test.assertTrue(!stack.isEmpty(), "missing display item");
        reader.getInventory().setItem(0, stack.copy());
        GuideDiscovery.scan(reader);
        GuideDiscovery.scan(reader);
        test.assertTrue(bits(reader) == (LEGACY | expected)
                && ItemStack.matches(stack, reader.getInventory().getItem(0)), "unexpected guide progress for " + stack);
    }

    private static ResourceLocation id(String path) {
        return path.contains(":") ? ResourceLocation.parse(path) : ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }

    private static ItemStack page(GameTestHelper test, String path, String output) {
        var level = test.getLevel();
        var recipe = level.getRecipeManager().byKey(id(path)).orElseThrow().value();
        var result = recipe.getResultItem(level.registryAccess());
        test.assertTrue(recipe instanceof CraftingRecipe && recipe.canCraftInDimensions(3, 3)
                && !recipe.isSpecial() && !recipe.isIncomplete() && !result.isEmpty()
                && result.isItemEnabled(level.enabledFeatures())
                && BuiltInRegistries.ITEM.getKey(result.getItem()).equals(id(output)), "missing diagram " + path);
        for (var input : recipe.getIngredients()) {
            if (!input.isEmpty()) test.assertTrue(Arrays.stream(input.getItems()).anyMatch(candidate ->
                !candidate.isEmpty() && candidate.isItemEnabled(level.enabledFeatures()) && input.test(candidate)),
                "no displayable ingredient " + path);
        }
        return result.copyWithCount(1);
    }

    @GameTest(template = "empty", batch = "survival_guide")
    public static void gripsAndBladesNeedAssembly(GameTestHelper test) {
        for (var template : List.of(EquipmentTemplate.SPEAR, EquipmentTemplate.DAGGER)) {
            boolean spear = template == EquipmentTemplate.SPEAR;
            String head = spear ? "iron_spear_head" : "iron_dagger_blade";
            var point = page(test, "equipment/" + head, head);
            observe(test, point, 0);
            for (String material : List.of("", "bone_", "steel_", "frost_iron_")) {
                String handle = material + (spear ? "long_shaft" : "short_grip");
                var grip = page(test, "equipment/" + handle, handle);
                observe(test, grip, 0);
                var weapon = template.assemble(List.of(point.copy(), grip, Materials.PLANT_FIBER.toStack()));
                observe(test, weapon, SWORD.bit());
            }
        }
        for (String type : List.of("steel_grip", "frost_iron_grip"))
            observe(test, page(test, "equipment/" + type, type), 0);
        test.succeed();
    }

    @GameTest(template = "empty", batch = "survival_guide")
    public static void shellArmourAndFireStrikerPages(GameTestHelper test) {
        for (String type : List.of("fur_lining", "mesh_lining", "adaptive_lining"))
            observe(test, page(test, "equipment/" + type, type), 0);
        for (var template : List.of(EquipmentTemplate.HELMET, EquipmentTemplate.CHESTPLATE,
                EquipmentTemplate.LEGGINGS, EquipmentTemplate.BOOTS)) {
            String core = "rock_shell_" + template.name().toLowerCase(java.util.Locale.ROOT);
            var plate = page(test, "fittings/" + core, "core_" + core);
            observe(test, plate, 0);
            for (var lining : Linings.options())
                observe(test, template.assemble(List.of(plate.copy(), new ItemStack(Items.STICK), lining)), MAIL.bit());
        }
        var striker = page(test, "minecraft:flint_and_steel", "core_flint_and_steel");
        test.assertTrue(striker.is(Fittings.core("flint_and_steel").getItem()), "striker preview mismatch");
        observe(test, EquipmentTemplate.FLINT_AND_STEEL.assemble(List.of(striker, new ItemStack(Items.STICK),
            Materials.PLANT_FIBER.toStack())), 0);
        test.succeed();
    }

    @GameTest(template = "empty", batch = "survival_guide")
    public static void suppliesAndChartsDoNotGrantActions(GameTestHelper test) {
        for (var stack : List.of(PrimitiveCraft.BARK.toStack(), PrimitiveCraft.ROUGH_AXE.toStack(),
                PrimitiveCraft.ROUGH_PICK.toStack(), PrimitiveCraft.DRY_FLASK.toStack(), FieldMedicine.YARROW.toStack(),
                page(test, "primitive/bark_cord", "bark_cord"), page(test, "primitive/unravel_cord", "minecraft:string"),
                page(test, "yarrow_seeds", "yarrow_seeds"), new ItemStack(Items.MAP)))
            observe(test, stack, 0);
        for (String supply : List.of("herbal_dressing", "splint", "advanced_bandage", "emergency_bandage"))
            observe(test, page(test, supply, supply), BANDAGE.bit());
        for (String kind : List.of(FrontierRuin.CITY, FrontierRuin.CROSSING)) {
            var chart = MapItem.create(test.getLevel(), 0, 0, (byte)2, true, true);
            chart.set(DataComponents.ITEM_NAME, Component.translatable("filled_map." + MOD_ID + "." + kind));
            observe(test, chart, MAP.bit());
        }
        test.succeed();
    }
}
