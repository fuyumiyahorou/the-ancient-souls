package dev.theancientsouls.equipment;

import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.workshop.Workshop;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Equipment.MOD)
@PrefixGameTestTemplate(false)
public final class GearAlignmentTests {
    private static final List<EquipmentTemplate> ARMOR = List.of(EquipmentTemplate.HELMET, EquipmentTemplate.CHESTPLATE,
            EquipmentTemplate.LEGGINGS, EquipmentTemplate.BOOTS);

    @GameTest(template="empty", batch="alignment")
    public static void survivalTags(GameTestHelper t) {
        tagged(t,"rings","miner_ring","guard_ring","hearth_ring","breeze_ring","antidote_ring","stride_ring");
        tagged(t,"field_medicine","bandage","herbal_dressing","splint","pain_patch","advanced_bandage","emergency_bandage");
        tagged(t,"waystones","base_waystone");
        t.succeed();
    }

    private static void tagged(GameTestHelper t,String group,String... items) {
        var tag=TagKey.create(Registries.ITEM,ResourceLocation.fromNamespaceAndPath(Equipment.MOD,group));
        for(var item:items) {
            var key=ResourceLocation.fromNamespaceAndPath(Equipment.MOD,item);
            t.assertTrue(BuiltInRegistries.ITEM.getOptional(key).orElseThrow().getDefaultInstance().is(tag),
                    "missing "+item+" in "+group);
        }
    }

    @GameTest(template="empty", batch="alignment")
    public static void allMaterialSockets(GameTestHelper t) {
        var keys = Workshop.current().materials().keySet();
        var templates = EquipmentTemplate.values();
        t.assertTrue(keys.size()==52 && templates.length==29, "catalog changed");
        var catalog = new HashSet<Item>();
        for (var template : templates) for (int i=0;i<template.size();i++)
            for (var stack : template.options(i)) catalog.add(stack.getItem());
        var used = new HashSet<String>();
        int pairs=0, built=0;
        for (var template : templates) {
            if (template.storage()) {
                for (int i=0;i<template.size();i++) {
                    var options=template.options(i);
                    for (var candidate:catalog)
                        t.assertTrue(template.accepts(i,new ItemStack(candidate))==options.stream().anyMatch(o -> o.is(candidate)),
                                "storage socket "+template+" "+i+" "+candidate);
                }
                continue;
            }
            var row = new HashSet<String>();
            var base = new ArrayList<ItemStack>();
            for (int i=0;i<template.size();i++) base.add(template.options(i).getFirst());
            int weights=0;
            for (int i=0;i<template.size();i++) {
                int slot=template.storageIndex(i);
                var options=template.options(i);
                var items=new HashSet<Item>();
                weights+=PartGrades.weight(template,i);
                for (var item:options) {
                    var key=PartGrades.key(item);
                    t.assertTrue(items.add(item.getItem()) && keys.contains(key) && PartGrades.grade(item)>0,
                            "invalid or duplicate "+item+" in "+template+" "+i);
                    row.add(key);
                    if (key.equals("sepulchral")) {
                        var offer = Honing.preview(item,Honing.Improvement.REINFORCE);
                        t.assertTrue(template==EquipmentTemplate.SWORD && i==0 && offer!=null && offer.cost()==1
                                && offer.material()==dev.theancientsouls.curse.king.KingRelics.INGOT.get()
                                && Honing.rank(offer.result())==1 && Honing.rank(item)==0
                                && offer.result().getMaxDamage()>item.getMaxDamage(),"sepulchral reinforcement");
                    }
                    var input=new ArrayList<>(base);
                    input.set(i,item);
                    var result=template.assemble(input);
                    var stored=Equipment.parts(result);
                    t.assertTrue(!result.isEmpty() && Equipment.level(result)>0 && EquipmentTemplate.forStack(result)==template
                            && EquipmentTemplate.forParts(stored)==template.coreTemplate()
                            && stored.get(slot).is(item.getItem()) && Honing.supply(stored.get(slot))!=Items.AIR
                            && PartGrades.weight(stored,slot)==PartGrades.weight(template,i),
                            "round trip "+template+" "+i+" "+item);
                    if (slot==1 && ARMOR.contains(template.coreTemplate())) {
                        boolean light=template==template.coreTemplate();
                        var frame=ArmorSets.piece(result);
                        t.assertTrue(frame.frameActive() && frame.heavy()!=light && frame.dodgeDelta()==(light?-1:1),
                                "wrong frame "+item);
                    }
                    built++;
                }
                // No hidden accepts() route through the offhand, and no phantom JEI options.
                for (var candidate:catalog) t.assertTrue(template.accepts(i,new ItemStack(candidate))==items.contains(candidate),
                        "inconsistent socket "+template+" "+i+" "+candidate);
                if (slot==1) t.assertTrue(items.contains(Materials.HARD_HORN.get())==
                        (template!=EquipmentTemplate.SPEAR && template!=EquipmentTemplate.DAGGER),"horn "+template);
                if (slot==2) t.assertTrue(items.size()==(ARMOR.contains(template.coreTemplate())?15:10)
                        && items.containsAll(List.of(Materials.SINEW.get(),Materials.AETHER_CRYSTAL.get(),Materials.REDCRAG_SCALE.get())),
                        "binding "+template);
            }
            int expected=switch(template.coreTemplate()) {
                case SWORD -> 36;
                case AXE,DOUBLE_AXE,PICKAXE -> 35;
                case SPEAR,DAGGER -> 33;
                case SHOVEL,HOE -> 23;
                case BOW,CROSSBOW -> 25;
                case HELMET -> 39;
                case CHESTPLATE,LEGGINGS,BOOTS -> 38;
                case SHIELD -> 35;
                default -> 18;
            };
            t.assertTrue(weights==100 && row.size()==expected,"weight/material mismatch "+template+" "+row);
            used.addAll(row);
            pairs+=row.size();
            System.out.println("TAS_GEAR_MATRIX template="+template+" keys="+String.join(",",new java.util.TreeSet<>(row)));
        }
        t.assertTrue(used.equals(keys) && pairs==822,"incomplete material matrix "+pairs);
        System.out.println("TAS_GEAR_MATRIX coverage="+pairs+"/1404 materialKeys="+used.size()+" assemblies="+built);
        t.succeed();
    }

    @GameTest(template="empty", batch="alignment")
    public static void allPlatesAndNewRecipes(GameTestHelper t) {
        var world=t.getLevel();
        var manager=world.getRecipeManager();
        Set<Item> wanted=new HashSet<>();
        for (var type:ARMOR) for (var part:type.options(0)) wanted.add(part.getItem());
        t.assertTrue(wanted.size()==81,"plate count");
        for (var face:EquipmentTemplate.SHIELD.options(0)) wanted.add(face.getItem());
        t.assertTrue(wanted.size()==103,"missing shield face");
        for (var id:List.of("base_waystone","pain_patch","hearth_ring","breeze_ring","antidote_ring","stride_ring","core_mace"))
            wanted.add(BuiltInRegistries.ITEM.getOptional(ResourceLocation.fromNamespaceAndPath(Equipment.MOD,id)).orElseThrow());
        var seen=new HashSet<Item>();
        for (var entry:manager.getAllRecipesFor(RecipeType.CRAFTING)) {
            var recipe=entry.value();
            var result=recipe.getResultItem(world.registryAccess());
            if (!wanted.contains(result.getItem())) continue;
            var grid=new ArrayList<ItemStack>();
            for (var ingredient:recipe.getIngredients())
                grid.add(ingredient.isEmpty()?ItemStack.EMPTY:ingredient.getItems()[0].copyWithCount(1));
            int width=recipe instanceof ShapedRecipe s?s.getWidth():grid.size();
            var input=CraftingInput.of(width,grid.size()/width,grid);
            var matches=manager.getRecipesFor(RecipeType.CRAFTING,input,world);
            t.assertTrue(width<=3 && input.height()<=3 && matches.size()==1 && matches.getFirst().id().equals(entry.id())
                    && result.getCount()==1 && ItemStack.matches(result,recipe.assemble(input,world.registryAccess()))
                    && !GearPolicy.disabled(result),"recipe collision "+entry.id()+" "+matches);
            if (result.is(Fittings.core("turtle_helmet").getItem()))
                t.assertTrue(grid.stream().filter(s->s.is(Items.TURTLE_SCUTE)).count()==5,"turtle scutes");
            if (PartGrades.key(result).equals("chainmail"))
                t.assertTrue(grid.stream().allMatch(s->s.isEmpty()||s.is(Items.CHAIN)),"chainmail source");
            if (result.is(Fittings.core("mace").getItem()))
                t.assertTrue(grid.get(0).is(Items.HEAVY_CORE) && grid.get(1).is(Items.BREEZE_ROD),"mace ingredients");
            if (entry.id().getPath().equals("pain_patch")) {
                grid.getFirst().set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                        net.minecraft.network.chat.Component.literal("Reserved"));
                t.assertTrue(!recipe.matches(CraftingInput.of(width,1,grid),world),"consumed named medicine");
            }
            seen.add(result.getItem());
        }
        wanted.removeAll(seen);
        t.assertTrue(wanted.isEmpty(),"missing recipes "+wanted);
        t.succeed();
    }
}
