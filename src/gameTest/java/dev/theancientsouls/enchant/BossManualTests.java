package dev.theancientsouls.enchant;

import java.util.List;
import java.util.Map;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class BossManualTests {
    private static final Map<String,String> MANUALS = Map.ofEntries(
            Map.entry("regal_ingot", "covenant_fangs"),
            Map.entry("royal_ingot", "royal_cleave"),
            Map.entry("sepulchral_ingot", "death_siphon"),
            Map.entry("dragon_oath_scale", "skybound"),
            Map.entry("parallax_shard", "parallax_edge"),
            Map.entry("astral_chitin", "star_rend"),
            Map.entry("cataclysm_heart", "cataclysm_ward"),
            Map.entry("permafrost_heart", "permafrost_ward"),
            Map.entry("tempest_heart", "tempest_ward"),
            Map.entry("blood_fang", "crimson_feast"),
            Map.entry("hollow_plate", "hollow_blow"),
            Map.entry("lunar_heart", "lunar_pursuit"),
            Map.entry("phoenix_heart", "cinder_wake"),
            Map.entry("xuanwu_pearl", "jade_rebuke"),
            Map.entry("tiger_fang", "stripe_rend"),
            Map.entry("jiao_pearl", "torrent_edge"),
            Map.entry("zhu_heart", "cavern_glint"));

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID,path);
    }

    private static CraftingInput input(ItemStack trophy, ItemStack book) {
        return CraftingInput.of(2,2,List.of(book,ItemStack.EMPTY,new ItemStack(Items.LAPIS_LAZULI),trophy));
    }

    @GameTest(template="empty",batch="boss_manuals")
    public static void trophyBooksAndUnlocks(GameTestHelper test) {
        var level = test.getLevel();
        var recipes = level.getRecipeManager();
        var runes = level.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        MANUALS.forEach((material,rune) -> {
            var trophy = BuiltInRegistries.ITEM.get(id(material)).getDefaultInstance();
            var page = new ItemStack(Items.BOOK);
            var grid = input(trophy,page);
            var key = id("boss_manual/"+rune);
            var matches = recipes.getRecipesFor(RecipeType.CRAFTING,grid,level);
            test.assertTrue(!trophy.isEmpty() && matches.size()==1 && matches.getFirst().id().equals(key),
                    "ambiguous or missing trophy recipe "+material);
            var recipe = matches.getFirst().value();
            var book = recipe.assemble(grid,level.registryAccess());
            var enchantments = book.get(DataComponents.STORED_ENCHANTMENTS);
            var holder = runes.getHolder(id(rune)).orElseThrow();
            test.assertTrue(book.is(Items.ENCHANTED_BOOK) && book.getCount()==1 && enchantments!=null
                    && enchantments.keySet().size()==1 && enchantments.getLevel(holder)==1,
                    "wrong book "+key);
            test.assertTrue(recipe.getRemainingItems(grid).stream().allMatch(ItemStack::isEmpty)
                    && !recipe.matches(input(ItemStack.EMPTY,page),level),"trophy refunded or optional "+key);
            var discovery = level.getServer().getAdvancements().get(key.withPrefix("recipes/"));
            test.assertTrue(discovery!=null && discovery.value().rewards().recipes().equals(List.of(key)),
                    "missing recipe unlock "+key);
            trophy.set(DataComponents.CUSTOM_NAME,Component.literal("Keepsake"));
            test.assertTrue(!recipe.matches(input(trophy,page),level),"consumed named material "+material);
            trophy.remove(DataComponents.CUSTOM_NAME);
            page.set(DataComponents.CUSTOM_NAME,Component.literal("Journal"));
            test.assertTrue(!recipe.matches(input(trophy,page),level),"consumed named book "+key);
        });
        test.succeed();
    }
}
