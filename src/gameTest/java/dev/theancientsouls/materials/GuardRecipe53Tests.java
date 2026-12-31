package dev.theancientsouls.materials;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.equipment.Equipment;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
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
import net.minecraft.world.item.Item;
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
import static dev.theancientsouls.materials.AssemblyMenu.*;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class GuardRecipe53Tests {
    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(MOD_ID,path); }
    private static Item item(String path) { return BuiltInRegistries.ITEM.getOptional(id(path)).orElseThrow(); }

    private static Item raw(String name) {
        return switch (name) {
            case "wooden" -> Items.STICK;
            case "stone" -> Materials.STONE_BLANK.get();
            case "flint" -> Items.FLINT;
            case "copper" -> Items.COPPER_INGOT;
            case "iron" -> Items.IRON_INGOT;
            case "gold" -> Items.GOLD_INGOT;
            case "netherite" -> Items.NETHERITE_INGOT;
            case "diamond" -> Items.DIAMOND;
            case "hardwood","ebony" -> item(name);
            default -> item(name+"_ingot");
        };
    }

    private static List<Item> supplies(String name) {
        return switch (name) {
            case "wooden" -> List.of(Materials.PLANT_FIBER.get(),item("bark_strip"),Items.STRING);
            case "stone","flint","hardwood","ebony" -> List.of(item("bark_cord"),Items.STRING,Materials.SINEW.get());
            case "copper","bronze" -> List.of(Items.IRON_NUGGET,Items.GOLD_NUGGET,Items.STRING);
            default -> List.of(Items.IRON_NUGGET,Items.GOLD_NUGGET);
        };
    }

    @GameTest(template="empty",batch="guard_53")
    public static void allGuardInputsUniqueAndMatchBench(GameTestHelper t) {
        var player=AssemblyInputs.artisan(t,"GuardPattern");
        var level=t.getLevel();
        var manager=level.getRecipeManager();
        int count=0;
        for (var material:Equipment.materials()) {
            var name=material.name();
            var recipe=id("equipment/"+name+"_sword_guard");
            var expected=Equipment.guard(name);
            var primary=new ItemStack(raw(name));
            var choices=PartBench.fasteners(level,primary,expected).stream().map(ItemStack::getItem).toList();
            t.assertTrue(choices.size()==supplies(name).size() && choices.containsAll(supplies(name)),
                    "wrong secondary choices "+name+" "+choices);
            for (var extra:supplies(name)) {
                var supply=new ItemStack(extra);
                var quote=PartBench.quote(player,primary,3,supply);
                t.assertTrue(quote!=null && quote.recipe().equals(recipe) && quote.material()==1 && quote.extras()==1
                        && ItemStack.matches(quote.supply(),supply) && ItemStack.matches(quote.output(),expected),
                        "wrong bench payment "+name+" "+extra);
                for (var pair:List.of(List.of(primary,supply),List.of(supply,primary))) {
                    var grid=CraftingInput.of(2,1,pair);
                    // Query the whole crafting type, including shapeless and third-party matches.
                    var matches=manager.getRecipesFor(RecipeType.CRAFTING,grid,level);
                    t.assertTrue(matches.size()==1 && matches.getFirst().id().equals(recipe),
                            "ambiguous or missing guard "+name+" "+extra+" "+matches);
                    var craft=matches.getFirst().value();
                    var result=craft.assemble(grid,level.registryAccess());
                    t.assertTrue(ItemStack.matches(result,expected) && result.getMaxDamage()==material.uses()
                            && craft.getRemainingItems(grid).stream().allMatch(ItemStack::isEmpty),
                            "wrong product or free return "+name);
                    var named=pair.getFirst().copy();
                    named.set(DataComponents.CUSTOM_NAME,Component.literal("Reserve"));
                    t.assertTrue(!craft.matches(CraftingInput.of(2,1,List.of(named,pair.getLast())),level),
                            "lost protected input "+name);
                }
                count++;
            }
            var old=CraftingInput.of(2,2,List.of(primary,ItemStack.EMPTY,
                    Materials.PLANT_FIBER.toStack(),Materials.PLANT_FIBER.toStack()));
            t.assertTrue(!manager.byKey(recipe).orElseThrow().value().getIngredients().isEmpty()
                    && manager.getRecipesFor(RecipeType.CRAFTING,old,level).stream().noneMatch(r->r.id().equals(recipe)),
                    "obsolete fiber pattern "+name);
        }
        t.assertTrue(count==51,"expected 51 distinct guard pairs, got "+count);
        var patch=CraftingInput.of(2,1,List.of(Materials.STONE_BLANK.toStack(),Materials.PLANT_FIBER.toStack()));
        var matches=manager.getRecipesFor(RecipeType.CRAFTING,patch,level);
        t.assertTrue(matches.size()==1 && matches.getFirst().id().equals(id("field_patch")),"field patch hijacked");
        t.succeed();
    }

    @GameTest(template="empty",batch="guard_batch_53")
    public static void guardBenchChargesSelectedFastener(GameTestHelper t) {
        var table=new BlockPos(2,1,2);
        t.setBlock(table,Materials.ASSEMBLY_TABLE.get());
        var player=AssemblyInputs.artisan(t,"GuardBatch");
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(t.absolutePos(table.south()).getBottomCenter());
        var inv=player.getInventory();
        inv.clearContent();
        inv.setItem(9,new ItemStack(Items.IRON_INGOT,3));
        inv.setItem(10,Materials.PLANT_FIBER.toStack(2));
        inv.setItem(11,new ItemStack(Items.GOLD_NUGGET,3));
        var menu=AssemblyInputs.open(t,table,player);
        menu.clickMenuButton(player,menu.request(PART_TAB));
        menu.clickMenuButton(player,menu.request(PART_SELECT+3));
        AssemblyInputs.shift(player,9,10);
        var guard=Equipment.guard("iron");
        t.assertTrue(!menu.ready() && !menu.clickMenuButton(player,menu.confirmationRequest())
                && ItemStack.matches(guard,menu.getSlot(PREVIEW).getItem())
                && menu.getSlot(INPUT).getItem().getCount()==3,"fiber paid for metal guard");
        menu.quickMoveStack(player,INPUT+1);
        AssemblyInputs.shift(player,11);
        menu.clickMenuButton(player,menu.request(PART_MORE));
        int action=menu.confirmationRequest();
        t.assertTrue(menu.ready() && menu.rawCost()==1 && menu.fiberCost()==1 && menu.clickMenuButton(player,action)
                && !menu.clickMenuButton(player,action) && inv.countItem(guard.getItem())==2,"bad guard batch");
        player.closeContainer();
        t.assertTrue(inv.countItem(Items.IRON_INGOT)==1 && inv.countItem(Items.GOLD_NUGGET)==1
                && inv.countItem(Materials.PLANT_FIBER.get())==2,"wrong fastener consumed or refund failed");
        t.succeed();
    }

    @GameTest(template="empty",batch="guard_limited_53")
    public static void guardUnlocksFollowRawMaterials(GameTestHelper t) {
        var world=t.getLevel();
        var server=world.getServer();
        var profile=new GameProfile(UUID.randomUUID(),"GuardBook53");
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
            for (var material:Equipment.materials()) {
                var name=material.name();
                var recipe=world.getRecipeManager().byKey(id("equipment/"+name+"_sword_guard")).orElseThrow();
                var primary=new ItemStack(raw(name));
                var result=new ResultContainer();
                t.assertTrue(!result.setRecipeUsed(world,p,recipe) && PartBench.quote(p,primary,3)==null,
                        "premature unlock "+name);
                p.getInventory().setItem(9,primary);
                p.inventoryMenu.broadcastChanges();
                var quote=PartBench.quote(p,primary,3);
                t.assertTrue(result.setRecipeUsed(world,p,recipe) && quote!=null && quote.recipe().equals(recipe.id()),
                        "undiscoverable guard "+name);
            }
        } finally {
            rule.set(before,server);
            p.disconnect();
            players.remove(p);
            channel.finishAndReleaseAll();
        }
        t.succeed();
    }
}
