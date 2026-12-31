package dev.theancientsouls.core;

import dev.theancientsouls.food.harvest.HarvestTable;
import dev.theancientsouls.potential.Potential;
import dev.theancientsouls.survival.Survival;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class WildFoodTests {
    private static final String BATCH="wild_food_53";

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID,path);
    }

    private static ItemStack serving(String name) {
        return BuiltInRegistries.ITEM.getOptional(id(name)).orElseThrow().getDefaultInstance();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void threeFiresAndUniqueFieldRecipes(GameTestHelper t) {
        var level=t.getLevel();
        var manager=level.getRecipeManager();
        var unlocked=new HashSet<ResourceLocation>();
        for (var entry:level.getServer().getAdvancements().getAllAdvancements())
            unlocked.addAll(entry.value().rewards().recipes());
        var cooked=new HashSet<net.minecraft.world.item.Item>();
        for (var name:HarvestTable.wildIngredients()) {
            var input=new SingleRecipeInput(serving(name));
            var output=serving("cooked_"+name);
            for (var type:List.of(RecipeType.SMELTING,RecipeType.CAMPFIRE_COOKING,RecipeType.SMOKING)) {
                var matches=manager.getRecipesFor(type,input,level);
                t.assertTrue(matches.size()==1,"ambiguous cooking recipe "+name+" "+type);
                var match=matches.getFirst();
                t.assertTrue(unlocked.contains(match.id()) && ItemStack.matches(output,
                        match.value().assemble(input,level.registryAccess())),"unavailable cooking route "+name+" "+type);
            }
            cooked.add(output.getItem());
        }
        var used=new HashSet<net.minecraft.world.item.Item>();
        for (var name:HarvestTable.wildRecipes()) {
            var key=id("harvest/"+name);
            var recipe=manager.byKey(key).orElseThrow().value();
            var slots=new ArrayList<ItemStack>();
            for (var ingredient:recipe.getIngredients()) {
                var sample=ingredient.getItems()[0].copy();
                slots.add(sample);
                if (cooked.contains(sample.getItem())) used.add(sample.getItem());
            }
            t.assertTrue(slots.size()<=4 && slots.size()>=2 && unlocked.contains(key),"not a field recipe "+key);
            while (slots.size()<4) slots.add(ItemStack.EMPTY);
            var grid=CraftingInput.of(2,2,slots);
            var matches=manager.getRecipesFor(RecipeType.CRAFTING,grid,level);
            t.assertTrue(matches.size()==1 && key.equals(matches.getFirst().id()),"recipe collision "+key);
            var output=matches.getFirst().value().assemble(grid,level.registryAccess());
            t.assertTrue(ItemStack.matches(output,serving(name)) && HarvestTable.isDish(output),"wrong output "+key);
            boolean bowl=slots.stream().anyMatch(s->s.is(Items.BOWL));
            t.assertTrue(bowl==(output.getMaxStackSize()==1),"bowl stack limit "+key);
        }
        t.assertTrue(cooked.size()==11 && used.equals(cooked) && HarvestTable.wildRecipes().size()==25,
                "missing wild ingredients or recipes");
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void oldCookedDiscoveriesDoNotBlockNewFood(GameTestHelper t) {
        var level=t.getLevel();
        var registry=level.getServer().getAdvancements();
        var early=Map.of("stinger_tail","tail_skewer","game_meat","game_stew","snare_bud","bud_toast");
        try (var player=new Survivor(t)) {
            var book=player.getRecipeBook();
            for (var raw:early.keySet()) {
                // Simulate the precise 0.53.0 state: discovery and old recipes complete before pickup.
                var old=registry.get(id("recipes/discovery/cooked_"+raw));
                t.assertTrue(old!=null && player.getAdvancements().award(old,"material")
                        && player.getAdvancements().getOrStartProgress(old).isDone(),"old discovery "+raw);
                for (var key:old.value().rewards().recipes()) t.assertTrue(book.contains(key),"lost old "+key);
                t.assertTrue(!book.contains(id("harvest/"+early.get(raw))),"new meal attached to old reward "+raw);
            }
            for (var raw:early.keySet()) {
                var cooked=serving("cooked_"+raw);
                var key=id("harvest/"+early.get(raw));
                var recipe=level.getRecipeManager().byKey(key).orElseThrow().value();
                t.assertTrue(recipe.getIngredients().stream().anyMatch(ingredient->ingredient.test(cooked)) &&
                        recipe.getIngredients().stream().allMatch(ingredient->ingredient.test(cooked)
                                || ingredient.test(new ItemStack(Items.STICK)) || ingredient.test(new ItemStack(Items.BOWL))
                                || ingredient.test(new ItemStack(Items.BROWN_MUSHROOM))
                                || ingredient.test(new ItemStack(Items.BREAD))),"late ingredient in "+key);
                t.assertTrue(!book.contains(key),"wrong food unlocked "+key);
                player.getInventory().setItem(9,cooked);
                player.inventoryMenu.broadcastChanges();
                t.assertTrue(book.contains(key),"old save failed to discover "+key);
            }
        }
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void wildRecipeBookTracksCooking(GameTestHelper t) {
        var routes=Map.of("reptile_meat",List.of("reptile_skewer","reptile_stew"),
                "wild_fowl",List.of("fowl_sandwich","fowl_pie"),"ray_fillet",List.of("ray_soup","ray_wrap"),
                "drake_meat",List.of("drake_steak","drake_hotpot"),"bug_meat",List.of("bug_cracker","bug_salad"));
        try (var player=new Survivor(t)) {
            var book=player.getRecipeBook();
            for (var raw:routes.keySet()) {
                var cooked="cooked_"+raw;
                player.getInventory().setItem(9,serving(raw));
                player.inventoryMenu.broadcastChanges();
                for (var kind:List.of("smelting","smoking","campfire_cooking"))
                    t.assertTrue(book.contains(id("harvest/"+cooked+"_"+kind)),"no cooking unlock "+raw+" "+kind);
                for (var name:routes.get(raw))
                    t.assertTrue(!book.contains(id("harvest/"+name)),"unlocked before cooking "+name);
                player.getInventory().setItem(9,serving(cooked));
                player.inventoryMenu.broadcastChanges();
                for (var name:routes.get(raw)) {
                    var key=id("harvest/"+name);
                    var recipe=t.getLevel().getRecipeManager().byKey(key).orElseThrow().value();
                    t.assertTrue(book.contains(key) && recipe.getIngredients().stream().anyMatch(i->i.test(serving(cooked))),
                            "wrong discovery or input "+name);
                }
            }
        }
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void newTastesWaterAndBowlReturns(GameTestHelper t) {
        try (var eater=new Survivor(t)) {
            PlayerState.setPerk(eater,"potential",1);
            var menu=new ArrayList<String>();
            for (String name:HarvestTable.wildIngredients()) {
                menu.add(name);
                menu.add("cooked_"+name);
            }
            menu.addAll(HarvestTable.wildRecipes());
            int tastes=0;
            for (String name:menu) {
                var stack=serving(name);
                t.assertTrue(stack.has(DataComponents.FOOD),"not edible "+name);
                int water=switch (name) {
                    case "game_wrap" -> 1;
                    case "snare_bud" -> 2;
                    case "stinger_soup","boar_pilaf","bug_salad","game_stew" -> 3;
                    case "bud_salad","boar_broth","grub_chowder","reptile_stew","ray_soup" -> 4;
                    case "reef_hotpot","drake_hotpot" -> 5;
                    default -> 0;
                };
                Survival.drink(eater,8-Survival.water(eater));
                eater.eatStack(t,stack);
                t.assertTrue(Survival.water(eater)==8+water,"missing or duplicate hydration "+name);
                t.assertTrue(water>=3?eater.getMainHandItem().is(Items.BOWL)
                                && eater.getMainHandItem().getCount()==1:eater.getMainHandItem().isEmpty(),"container "+name);
                t.assertTrue(Potential.foodCount(eater)==++tastes && Potential.spent(eater)==tastes/5,"taste "+name);
            }
            eater.eatStack(t,serving("boar_broth"));
            t.assertTrue(Potential.foodCount(eater)==47 && Potential.spent(eater)==9,"duplicate taste rewarded");
        }
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void interruptedAndMixedMeals(GameTestHelper t) {
        try (var eater=new Survivor(t)) {
            Survival.drink(eater,-10);
            eater.getFoodData().setFoodLevel(2);
            eater.setItemInHand(InteractionHand.MAIN_HAND,serving("reef_hotpot"));
            eater.startUsingItem(InteractionHand.MAIN_HAND);
            t.assertTrue(eater.isUsingItem(),"meal failed to start");
            eater.stopUsingItem();
            t.assertTrue(Survival.water(eater)==10 && Potential.foodCount(eater)==0
                    && !eater.hasEffect(MobEffects.DOLPHINS_GRACE)
                    && ItemStack.matches(eater.getMainHandItem(),serving("reef_hotpot")),"cancel gave rewards");
            eater.eatStack(t,serving("ember_roast"));
            var fire=eater.getEffect(MobEffects.FIRE_RESISTANCE);
            t.assertTrue(fire!=null && fire.getDuration()==1800,"Nether meal duration");
            fire.tick(eater,()->{});
            eater.eatStack(t,serving("ember_roast"));
            eater.eatStack(t,serving("maize_cake"));
            t.assertTrue(!eater.hasEffect(MobEffects.MOVEMENT_SPEED)
                    && eater.getEffect(MobEffects.FIRE_RESISTANCE).getDuration()==1799,"meal refreshed or stacked");
            eater.removeEffect(MobEffects.FIRE_RESISTANCE);
            eater.eatStack(t,serving("chorus_parcel"));
            t.assertTrue(eater.hasEffect(MobEffects.SLOW_FALLING)
                    && eater.getEffect(MobEffects.SLOW_FALLING).getDuration()==2200,"End meal failed");
        }
        t.succeed();
    }
}
