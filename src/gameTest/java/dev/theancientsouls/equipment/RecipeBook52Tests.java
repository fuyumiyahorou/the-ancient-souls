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
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class RecipeBook52Tests {
    private static ResourceLocation id(String name) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID,name);
    }

    @GameTest(template="empty",batch="recipe_52")
    public static void everyOrdinaryRecipeHasARealAdvancement(GameTestHelper t) {
        var world=t.getLevel();
        var manager=world.getRecipeManager();
        var rewards=new java.util.HashSet<ResourceLocation>();
        for (var entry:world.getServer().getAdvancements().getAllAdvancements()) {
            for (var recipe:entry.value().rewards().recipes()) if (recipe.getNamespace().equals(MOD_ID)) {
                t.assertTrue(manager.byKey(recipe).isPresent(),"reward not installed "+recipe);
                rewards.add(recipe);
            }
        }
        int checked=0;
        for (var recipe:manager.getRecipes()) {
            if (!recipe.id().getNamespace().equals(MOD_ID) || recipe.value().isSpecial()) continue;
            t.assertTrue(rewards.contains(recipe.id()),"unreachable recipe "+recipe.id());
            checked++;
        }
        t.assertTrue(checked>=497 && !rewards.contains(id("immortal_compass")),"missing data or special recipe registered "+checked);
        t.succeed();
    }

    @GameTest(template="empty",batch="recipe_52")
    public static void splintAndSpearAreUnambiguous(GameTestHelper t) {
        var level=t.getLevel();
        var manager=level.getRecipeManager();
        for (boolean mirror:new boolean[]{false,true}) for (int offset=0;offset<2;offset++) {
            for (boolean spear:new boolean[]{false,true}) {
                var slots=new ArrayList<ItemStack>();
                for (int i=0;i<9;i++) slots.add(ItemStack.EMPTY);
                String pattern=spear?" #F##F":" #F# F";
                for (int i=0;i<6;i++) {
                    int column=offset+(mirror?1-i%2:i%2);
                    if (pattern.charAt(i)!=' ') slots.set(3*(i/2)+column,
                            pattern.charAt(i)=='#'?new ItemStack(Items.STICK):Materials.PLANT_FIBER.toStack());
                }
                var grid=CraftingInput.of(3,3,slots);
                var matches=manager.getRecipesFor(RecipeType.CRAFTING,grid,level);
                t.assertTrue(matches.size()==1 && matches.getFirst().id().equals(id(spear?"equipment/wooden_spear_head":"splint")),
                        "overlapping workbench inputs "+matches);
            }
        }
        var blank=Materials.STONE_BLANK.toStack();
        blank.set(DataComponents.CUSTOM_NAME,Component.literal("Keepsake"));
        for (var input:List.of(CraftingInput.of(1,1,List.of(blank)),
                CraftingInput.of(2,1,List.of(blank,Materials.PLANT_FIBER.toStack()))))
            t.assertTrue(manager.getRecipesFor(RecipeType.CRAFTING,input,level).isEmpty(),"consumed named blank");
        t.succeed();
    }

    @GameTest(template="empty",batch="recipe_52_limited")
    public static void discoveryUnlocksOnlyMatchingMaterials(GameTestHelper t) {
        var world=t.getLevel();
        var server=world.getServer();
        var profile=new GameProfile(UUID.randomUUID(),"Discovery52");
        var cookie=CommonListenerCookie.createInitial(profile,false);
        var p=new ServerPlayer(server,world,profile,cookie.clientInformation());
        var conn=new Connection(PacketFlow.SERVERBOUND);
        var channel=new EmbeddedChannel(conn);
        NetworkRegistry.configureMockConnection(conn);
        var players=server.getPlayerList();
        var rule=world.getGameRules().getRule(GameRules.RULE_LIMITED_CRAFTING);
        boolean before=rule.get();
        players.placeNewPlayer(conn,p,cookie);
        try {
            p.setGameMode(GameType.SURVIVAL);
            rule.set(true,server);
            var manager=world.getRecipeManager();
            var book=p.getRecipeBook();
            var javelin=manager.byKey(id("field_javelin")).orElseThrow();
            var result=new ResultContainer();
            t.assertTrue(!result.setRecipeUsed(world,p,javelin),"limited crafting skipped material");
            p.getInventory().setItem(9,Materials.STONE_BLANK.toStack());
            p.inventoryMenu.broadcastChanges();
            t.assertTrue(result.setRecipeUsed(world,p,javelin) && book.contains(id("field_patch"))
                    && book.contains(id("equipment/stone_spear_head")),"stone discovery not applied");
            p.getInventory().setItem(10,new ItemStack(Items.STICK));
            p.getInventory().setItem(11,new ItemStack(Items.CARROT));
            p.inventoryMenu.broadcastChanges();
            t.assertTrue(book.contains(id("equipment/wooden_spear_head")) && book.contains(id("food/hunter_stew"))
                    && book.contains(id("food/baked_carrot_smoking")),"alternative discovery");
            for (var key:List.of("harvest/heart_pie","abyss/astral_arrow","fittings/netherite_boots","immortal_compass"))
                t.assertTrue(!book.contains(id(key)),"premature discovery "+key);
            p.getInventory().setItem(12,new ItemStack(BuiltInRegistries.ITEM.get(id("star_chaser_remnant"))));
            p.inventoryMenu.broadcastChanges();
            t.assertTrue(book.contains(id("abyss/astral_arrow")) && book.contains(id("abyss/star_chaser_manual"))
                    && !book.contains(id("abyss/faceless_hero_manual")),"individual hero rewards");
            t.assertTrue(manager.byKey(id("immortal_compass")).orElseThrow().value().isSpecial(),"special recipe altered");
        } finally {
            rule.set(before,server);
            p.disconnect();
            players.remove(p);
            channel.finishAndReleaseAll();
        }
        t.succeed();
    }
}
