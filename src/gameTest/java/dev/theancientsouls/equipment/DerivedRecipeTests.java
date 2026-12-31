package dev.theancientsouls.equipment;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.materials.Materials;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class DerivedRecipeTests {
    private static final List<String> MATERIALS = List.of("violet_steel", "dark_steel", "white_gold", "red_gold",
            "violet_gold", "dark_gold", "hardwood", "ebony");

    private static boolean wood(String material) {
        return material.equals("hardwood") || material.equals("ebony");
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }

    private static Item raw(String material) {
        return BuiltInRegistries.ITEM.getOptional(id(material + (wood(material) ? "" : "_ingot"))).orElseThrow();
    }

    private static void check(GameTestHelper test, String material, String part, String... rows) {
        var world = test.getLevel();
        var manager = world.getRecipeManager();
        boolean core = !part.endsWith("_head") && !part.startsWith("sword_");
        String name = material + "_" + part;
        var expected = id((core ? "fittings/" : "equipment/") + name);
        var output = BuiltInRegistries.ITEM.getOptional(id((core ? "core_" : "") + name)).orElseThrow();
        int width = rows[0].length();
        for (boolean mirrored : new boolean[]{false, true}) {
            var slots = new ArrayList<ItemStack>();
            for (var row : rows) {
                for (int x = 0; x < width; x++) {
                    slots.add(switch (row.charAt(mirrored ? width - 1 - x : x)) {
                        case ' ' -> ItemStack.EMPTY;
                        case '#' -> new ItemStack(raw(material));
                        case 'R' -> wood(material) ? Materials.SINEW.toStack() : new ItemStack(Items.IRON_NUGGET);
                        case '|' -> new ItemStack(Items.STICK);
                        case 'S' -> new ItemStack(Items.STRING);
                        case 'H' -> new ItemStack(Items.TRIPWIRE_HOOK);
                        default -> throw new IllegalArgumentException(row);
                    });
                }
            }
            var grid = CraftingInput.of(width, rows.length, slots);
            var matches = manager.getRecipesFor(RecipeType.CRAFTING, grid, world);
            test.assertTrue(matches.size() == 1 && matches.getFirst().id().equals(expected),
                    "missing or ambiguous recipe " + expected + " mirrored=" + mirrored + " " + matches);
            var recipe = matches.getFirst().value();
            var result = recipe.assemble(grid, world.registryAccess());
            // SizedPart retains legacy durability in the item prototype for existing saves.
            // Freshly crafted parts must match the current, fully populated default stack.
            test.assertTrue(ItemStack.matches(result, output.getDefaultInstance())
                    && result.getMaxDamage() == Equipment.baseDurability(result) && !Equipment.isEquipment(result)
                    && (core ? Fittings.isCore(result) : Equipment.isHead(result) || Equipment.isGuard(result))
                    && recipe.getRemainingItems(grid).stream().allMatch(ItemStack::isEmpty),
                    "invalid part or extra return for " + expected);
            for (int i = 0; i < slots.size(); i++) {
                var stack = slots.get(i);
                if (!part.equals("sword_guard") && !Equipment.isHandle(stack) && !Equipment.isBinding(stack)
                        && !(wood(material) && stack.is(raw(material)))) continue;
                var changed = new ArrayList<>(slots);
                var named = stack.copy();
                named.set(DataComponents.CUSTOM_NAME, Component.literal("Saved part"));
                changed.set(i, named);
                test.assertTrue(manager.getRecipeFor(RecipeType.CRAFTING,
                        CraftingInput.of(width, rows.length, changed), world).isEmpty(),
                        expected + " consumed a protected input at " + i);
            }
        }
    }

    @GameTest(template = "empty", batch = "derived_recipes")
    public static void uniquePartPatterns(GameTestHelper test) {
        for (var material : MATERIALS) {
            check(test, material, "sword_blade", "#", "#");
            check(test, material, "sword_guard", "#R");
            if (wood(material)) {
                check(test, material, "axe_head", "# ", " #");
                check(test, material, "pickaxe_head", "##");
                check(test, material, "hoe", "##", " |", " |");
                check(test, material, "shovel", "#", "|", "|");
            } else {
                check(test, material, "axe_head", "##", "# ");
                check(test, material, "pickaxe_head", "###");
                check(test, material, "helmet", "###", "# #");
                check(test, material, "chestplate", "# #", "###", "###");
                check(test, material, "leggings", "###", "# #", "# #");
                check(test, material, "boots", "# #", "# #");
                check(test, material, "bow", " #S", "| S", " #S");
                check(test, material, "crossbow", "#|#", "SHS", " | ");
            }
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "derived_recipes")
    public static void rawMaterialUnlocksParts(GameTestHelper test) {
        var world = test.getLevel();
        var profile = new GameProfile(UUID.randomUUID(), "partsmith");
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(world.getServer(), world, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        var players = world.getServer().getPlayerList();
        players.placeNewPlayer(connection, player, cookie);
        try {
            player.setGameMode(GameType.SURVIVAL);
            for (var material : MATERIALS) {
                var expected = new ArrayList<ResourceLocation>();
                for (var part : List.of("axe_head", "pickaxe_head", "sword_blade", "sword_guard"))
                    expected.add(id("equipment/" + material + "_" + part));
                var cores = wood(material) ? List.of("hoe", "shovel")
                        : List.of("helmet", "chestplate", "leggings", "boots", "bow", "crossbow");
                for (var part : cores) expected.add(id("fittings/" + material + "_" + part));
                for (var recipe : expected)
                    test.assertTrue(!player.getRecipeBook().contains(recipe), "premature unlock " + recipe);
                player.getInventory().setItem(9, new ItemStack(raw(material)));
                player.inventoryMenu.broadcastChanges();
                for (var recipe : expected)
                    test.assertTrue(player.getRecipeBook().contains(recipe), "stayed locked " + recipe);
            }
        } finally {
            player.disconnect();
            players.remove(player);
        }
        test.succeed();
    }
}
