package dev.theancientsouls.materials;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.GearPolicy;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.enchant.EnchantmentGrid;
import net.minecraft.world.item.armortrim.ArmorTrim;
import net.minecraft.world.item.armortrim.TrimMaterials;
import net.minecraft.world.item.armortrim.TrimPatterns;
import net.minecraft.world.item.component.ChargedProjectiles;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AnvilUpdateEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.equipment.EquipmentTemplate.*;
import static dev.theancientsouls.materials.AssemblyMenu.*;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class EquipmentTemplateTests {
    private static final BlockPos AT = new BlockPos(2,1,2);

    private static FakePlayer survivor(GameTestHelper test) {
        var p = AssemblyInputs.artisan(test,"artisan");
        p.setGameMode(GameType.SURVIVAL);
        p.setPos(test.absolutePos(AT.south()).getBottomCenter());
        test.setBlock(AT,Materials.ASSEMBLY_TABLE.get());
        test.setBlock(AT.above(),Blocks.GRINDSTONE);
        p.getInventory().clearContent();
        return p;
    }

    private static ArrayList<ItemStack> example(EquipmentTemplate template) {
        var inputs = new ArrayList<ItemStack>();
        for (int column=0; column<template.size(); column++) inputs.add(template.options(column).getFirst());
        return inputs;
    }

    @GameTest(template="empty")
    public static void woodenWorkshop(GameTestHelper test) {
        var wood=new ItemStack(Items.STICK);
        var fiber=Materials.PLANT_FIBER.toStack();
        var blade=craft(test,1,wood,wood);
        var guard=craft(test,2,wood,ItemStack.EMPTY,fiber,fiber);
        var head=craft(test,2,wood,ItemStack.EMPTY,ItemStack.EMPTY,wood);
        var pick=craft(test,2,wood,wood);
        test.assertTrue(ItemStack.matches(guard,Equipment.guard("wooden")), "wooden guard");
        test.assertTrue(ItemStack.matches(blade,GearPolicy.replacement(new ItemStack(Items.WOODEN_SWORD)))
                && ItemStack.matches(head,GearPolicy.replacement(new ItemStack(Items.WOODEN_AXE)))
                && ItemStack.matches(pick,GearPolicy.replacement(new ItemStack(Items.WOODEN_PICKAXE))),
                "wood loot must keep its material");
        for(var tool:List.of(SWORD.assemble(List.of(blade,wood,guard,fiber)), AXE.assemble(List.of(head,wood,fiber)),
                DOUBLE_AXE.assemble(List.of(head,head.copy(),wood,fiber)), PICKAXE.assemble(List.of(pick,wood,fiber)))) {
            test.assertTrue(Equipment.isEquipment(tool) && Equipment.level(tool)==1
                    && Equipment.parts(tool).getFirst().getMaxDamage()==59, "wrong wooden gear "+tool);
        }
        var tool=Equipment.create("pickaxe","wooden");
        test.assertTrue(tool.isCorrectToolForDrops(Blocks.STONE.defaultBlockState())
                && !tool.isCorrectToolForDrops(Blocks.IRON_ORE.defaultBlockState()), "wooden harvest tier");
        var used=Equipment.parts(tool).get(1);
        used.setDamageValue(1);
        test.assertTrue(craft(test,2,wood,used).isEmpty(),"recipe swallowed used grip");
        var p=survivor(test);
        blade.setDamageValue(20);
        var repair=new AnvilUpdateEvent(blade,wood,"",0,p);
        NeoForge.EVENT_BUS.post(repair);
        test.assertTrue(repair.getOutput().is(blade.getItem()) && !repair.getOutput().isDamaged()
                && repair.getMaterialCost()==1,"wooden blade repair");
        var refused=new AnvilUpdateEvent(blade,used,"",0,p);
        NeoForge.EVENT_BUS.post(refused);
        test.assertTrue(refused.getOutput().isEmpty(),"anvil consumed a used grip");
        test.succeed();
    }

    private static ItemStack craft(GameTestHelper test,int width,ItemStack... items) {
        var world=test.getLevel();
        var input=CraftingInput.of(width,items.length/width,List.of(items));
        return world.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,input,world)
                .map(recipe->recipe.value().assemble(input,world.registryAccess())).orElse(ItemStack.EMPTY);
    }

    @GameTest(template="empty")
    public static void metalBowWorkshop(GameTestHelper test) {
        var p = survivor(test);
        var ingots = List.of(Materials.STEEL_INGOT, Materials.FROST_IRON_INGOT, Materials.EMBER_STEEL_INGOT);
        var registry = p.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        var empty = ItemStack.EMPTY;
        var stick = new ItemStack(Items.STICK);
        var thread = new ItemStack(Items.STRING);
        for (int i=0; i<3; i++) {
            String metal = List.of("steel","frost_iron","ember_steel").get(i);
            var ingot = ingots.get(i).toStack();
            for (var template : List.of(BOW, CROSSBOW)) {
                boolean bow = template==BOW;
                var core = bow ? craft(test,3,empty,ingot,thread,stick,empty,thread,empty,ingot,thread)
                    : craft(test,3,ingot,stick,ingot,thread,new ItemStack(Items.TRIPWIRE_HOOK),thread,empty,stick,empty);
                String id = metal+(bow ? "_bow" : "_crossbow");
                test.assertTrue(ItemStack.matches(core,Fittings.core(id)), "wrong recipe " + id);
                var rune = registry.getHolderOrThrow(bow ? Enchantments.POWER : Enchantments.QUICK_CHARGE);
                core.enchant(rune, 2);
                var inv = p.getInventory();
                inv.clearContent();
                inv.setItem(0,core);
                inv.setItem(1,stick.copy());
                inv.setItem(2,thread.copy());
                var menu = AssemblyInputs.open(test,AT,p);
                AssemblyInputs.shift(p,0,1,2);
                test.assertTrue(menu.template()==template && menu.clickMenuButton(p,menu.confirmationRequest()), "table " + id);
                p.closeContainer();
                var gear = inv.getItem(0);
                test.assertTrue(inv.getItem(1).isEmpty() && inv.getItem(2).isEmpty() && Equipment.skills(gear).equals(List.of("agility"))
                    && gear.getEnchantments().getLevel(rune)==2 && Equipment.level(gear)>3, "table omitted costs, skill or rune " + id);
                gear.setDamageValue(gear.getMaxDamage()-1);
                var repair = new AnvilUpdateEvent(gear,ingot.copy(), "",0,p);
                NeoForge.EVENT_BUS.post(repair);
                var fixed = repair.getOutput();
                test.assertTrue(!fixed.isEmpty() && !Equipment.broken(fixed) && fixed.isDamaged() && repair.getMaterialCost()==1
                    && fixed.getEnchantments().getLevel(rune)==2, "part repair lost rune " + id);
                var parts = Equipment.parts(fixed);
                parts.set(0,Fittings.core(bow?"bow":"crossbow"));
                var plain = Equipment.withParts(fixed,parts);
                test.assertTrue(!plain.isEmpty() && !plain.isEnchanted() && Equipment.level(plain)<Equipment.level(fixed),
                    "material swap leaked rune or level " + id);
                parts.set(0,Fittings.core(bow?"crossbow":"bow"));
                test.assertTrue(Equipment.withParts(fixed,parts).isEmpty(),"incompatible bow limbs " + id);
            }
        }
        test.succeed();
    }

    @GameTest(template="empty")
    public static void sameMetalGrid(GameTestHelper test) {
        for (var m : Equipment.materials()) {
            var guard = Equipment.guard(m.name());
            var blade = Equipment.parts(Equipment.create("sword",m.name())).getFirst();
            for (String form : List.of("helmet","bow","crossbow","chestplate","leggings","boots","guard")) {
                var part = form.equals("guard") ? guard : Fittings.core(m.name()+"_"+form);
                if (!part.isEmpty()) test.assertTrue(EnchantmentGrid.width(part)==EnchantmentGrid.width(blade)
                    && EnchantmentGrid.height(part)==EnchantmentGrid.height(blade), "inconsistent grid " + m.name() + " " + form);
            }
        }
        test.succeed();
    }

    @GameTest(template="empty")
    public static void kitDisassembly(GameTestHelper test) {
        var p = survivor(test);
        var access = p.registryAccess();
        var gear = Equipment.assemble(Fittings.core("steel_chestplate"),new ItemStack(Items.BONE),new ItemStack(Items.LEATHER));
        var trim = new ArmorTrim(access.registryOrThrow(Registries.TRIM_MATERIAL).getHolderOrThrow(TrimMaterials.GOLD),
                access.registryOrThrow(Registries.TRIM_PATTERN).getHolderOrThrow(TrimPatterns.SENTRY), true);
        gear.set(DataComponents.TRIM,trim);
        var menu = new AssemblyMenu(1,p,test.absolutePos(AT));
        p.containerMenu = menu;
        var inv = p.getInventory();
        inv.setItem(9,gear.copy());
        AssemblyInputs.shift(p,9);
        test.assertTrue(menu.ready() && menu.clickMenuButton(p,menu.request(CONFIRM)), "could not disassemble plate");
        var plate=inv.getItem(0);
        test.assertTrue(trim.equals(plate.get(DataComponents.TRIM)) && !inv.getItem(1).has(DataComponents.TRIM)
                && !inv.getItem(2).has(DataComponents.TRIM), "lost or copied trim");
        test.assertTrue(ItemStack.matches(gear, Equipment.assemble(plate,inv.getItem(1),inv.getItem(2))), "trim not restored");
        var loaded = Equipment.assemble(Fittings.core("ember_steel_crossbow"),new ItemStack(Items.STICK),new ItemStack(Items.STRING));
        loaded.set(DataComponents.CHARGED_PROJECTILES,ChargedProjectiles.of(new ItemStack(Items.FIREWORK_ROCKET)));
        inv.setItem(10,loaded);
        var before=loaded.copy();
        AssemblyInputs.shift(p,10);
        test.assertTrue(!menu.ready() && !menu.clickMenuButton(p,menu.request(CONFIRM))
            && ItemStack.matches(before,menu.getSlot(INPUT).getItem()), "loaded crossbow disassembled, lost ammunition");
        p.closeContainer();
        test.assertTrue(ItemStack.matches(before,inv.getItem(10)), "loaded crossbow not returned");
        test.succeed();
    }

    @GameTest(template="empty")
    public static void templateRoundTrip(GameTestHelper test) {
        var access = test.getLevel().registryAccess();
        for (var template : EquipmentTemplate.values()) {
            var inputs = example(template);
            for (int i=0;i<template.size();i++) {
                for (var option : template.options(i)) test.assertTrue(template.accepts(i,option),"invalid option " + template);
            }
            for (var head : template.options(0)) {
                inputs.set(0,head);
                var gear = template.assemble(inputs);
                if (template.storage()) {
                    var restored=ItemStack.parse(access,gear.save(access)).orElseThrow();
                    test.assertTrue(forStack(restored)==template && Equipment.parts(restored).isEmpty()
                            && dev.theancientsouls.accessories.Accessories.mainMaterial(restored).is(head.getItem()),
                            "storage template or material lost "+template);
                    continue;
                }
                test.assertTrue(Equipment.isEquipment(gear), "cannot build " + template + " / " + head);
                var loaded = ItemStack.parse(access,gear.save(access)).orElseThrow();
                var stored = Equipment.parts(loaded);
                test.assertTrue(forStack(loaded)==template && forParts(stored)==template.coreTemplate(),"lost template " + template);
                var columns = template.displayParts(stored);
                test.assertTrue(columns.size()==template.size(), "wrong slot count for " + template);
                test.assertTrue(ItemStack.matches(loaded,template.assemble(columns)),"not reversible " + template);
                for (int i=0;i<columns.size();i++)
                    test.assertTrue(columns.get(i).is(inputs.get(i).getItem()),"wrong order " + template + " / " + i);
            }
            inputs.set(1, new ItemStack(Items.COAL));
            test.assertTrue(template.assemble(inputs).isEmpty(),"wrong part accepted " + template);
        }
        var legacy = Equipment.parts(Equipment.create("sword","iron"));
        test.assertTrue(SWORD.displayParts(legacy).size()==3 && SWORD.assemble(legacy).isEmpty(),
                "old swords must dismantle, but new swords must include guards");
        test.succeed();
    }

    @GameTest(template="empty",batch="armor_blueprints")
    public static void twoArmorPlansAndOldRecipe(GameTestHelper test) {
        var player = survivor(test);
        var state = dev.theancientsouls.core.PlayerState.permanent(player);
        var old = new net.minecraft.nbt.ListTag();
        var plans = new net.minecraft.nbt.CompoundTag();
        var input = List.of(Fittings.core("iron_boots"), Materials.HARD_HORN.toStack(), new ItemStack(Items.STRING));
        for (var part : input) old.add(net.minecraft.nbt.StringTag.valueOf(
                net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(part.getItem()).toString()));
        plans.put("boots",old);
        state.put("assembly_plans",plans);
        test.assertTrue(AssemblyPlan.load(player,BOOTS).isEmpty()
                && AssemblyPlan.load(player,HEAVY_BOOTS).size()==3 && AssemblyPlan.save(player,BOOTS,input)
                && AssemblyPlan.load(player,BOOTS).size()==3 && AssemblyPlan.load(player,HEAVY_BOOTS).size()==3,
                "lost or conflated armor plans");
        AssemblyPlan.forget(player,BOOTS);
        test.assertTrue(AssemblyPlan.load(player,BOOTS).isEmpty()
                && AssemblyPlan.load(player,HEAVY_BOOTS).size()==3,"deleting light plan deleted heavy");
        var inv = player.getInventory();
        for (int i=0; i<3; i++) inv.setItem(9+i, input.get(i).copy());
        var menu = new AssemblyMenu(1,player,test.absolutePos(AT));
        player.containerMenu = menu;
        test.assertTrue(menu.clickMenuButton(player,menu.request(templateButton(HEAVY_BOOTS))),"heavy button collision");
        AssemblyInputs.shift(player,9,10,11);
        int stale=menu.confirmationRequest();
        test.assertTrue(menu.ready() && forStack(menu.getSlot(PREVIEW).getItem())==HEAVY_BOOTS
                && menu.clickMenuButton(player,menu.request(templateButton(BOOTS))),"heavy preview or switch");
        AssemblyInputs.shift(player,9,10,11);
        test.assertTrue(menu.ready() && forStack(menu.getSlot(PREVIEW).getItem())==BOOTS
                && !menu.clickMenuButton(player,stale)
                && menu.clickMenuButton(player,menu.confirmationRequest())
                && forStack(inv.getItem(0))==BOOTS && menu.stationInputs().isEmpty(),"stale or altered weight");
        player.closeContainer();
        test.succeed();
    }

    @GameTest(template="empty")
    public static void guidedAssembly(GameTestHelper test) {
        var p = survivor(test);
        var inv = p.getInventory();
        var menu = new AssemblyMenu(1,p,test.absolutePos(AT));
        p.containerMenu = menu;
        var parts = example(DOUBLE_AXE);
        parts.set(1,AXE.options(0).getLast());
        for (int i=0;i<parts.size();i++) inv.setItem(9+i,parts.get(i).copy());
        AssemblyInputs.shift(p,9,9);
        test.assertTrue(menu.template()==AXE && !menu.getSlot(INPUT+1).hasItem(),"single head counted twice");
        int before = menu.request(TEMPLATE_BUTTON+HELMET.ordinal());
        AssemblyInputs.shift(p,10);
        test.assertTrue(menu.template()==DOUBLE_AXE && !menu.clickMenuButton(p,before),"stale template changed inputs");
        AssemblyInputs.shift(p,11,12);
        test.assertTrue(menu.ready(),"double axe preview unavailable");
        int stale = menu.request(CONFIRM);
        test.assertTrue(menu.clickMenuButton(p,menu.request(TEMPLATE_BUTTON+AXE.ordinal()))
            && !menu.clickMenuButton(p,stale) && !menu.ready() && menu.stationInputs().isEmpty(),"stale assemble request consumed items");
        for (int i=0;i<4;i++) test.assertTrue(ItemStack.matches(parts.get(i), inv.getItem(9+i)), "missing refund " + i);
        AssemblyInputs.shift(p,9,11,12);
        test.assertTrue(menu.ready() && menu.template()==AXE && !menu.clickMenuButton(p,stale), "single axe unavailable");
        test.assertTrue(menu.clickMenuButton(p,menu.request(TEMPLATE_BUTTON+DOUBLE_AXE.ordinal())), "switch back to double axe");
        AssemblyInputs.shift(p,9,11,12);
        test.assertTrue(!menu.ready(),"template switch duplicated a head");
        AssemblyInputs.shift(p,10);
        var expected = DOUBLE_AXE.assemble(parts);
        test.assertTrue(ItemStack.matches(menu.getSlot(PREVIEW).getItem(),expected),"head order changed");
        test.assertTrue(menu.clickMenuButton(p,menu.request(CONFIRM)), "double axe assembly");
        test.assertTrue(ItemStack.matches(inv.getItem(0),expected) && inv.getItem(9).isEmpty() && inv.getItem(10).isEmpty()
                && inv.getItem(11).isEmpty() && inv.getItem(12).isEmpty(),"double axe cost");
        AssemblyInputs.transfer(p,36,9);
        for (int i=0;i<inv.items.size();i++) if (i!=9 && i!=10 && i!=11) inv.setItem(i,new ItemStack(Items.COAL));
        AssemblyInputs.shift(p,9);
        test.assertTrue(menu.disassembling() && !menu.ready(),"two spaces cannot hold four parts");
        menu.clicked(CONFIRM,0,ClickType.PICKUP,p);
        test.assertTrue(!menu.clickMenuButton(p,menu.confirmationRequest()) && ItemStack.matches(menu.getSlot(INPUT).getItem(),expected)
            && inv.getItem(9).isEmpty() && inv.getItem(10).isEmpty() && inv.getItem(11).isEmpty(),"partial return to a full inventory");
        inv.setItem(12,ItemStack.EMPTY);
        menu.broadcastChanges();
        test.assertTrue(menu.ready() && menu.columns()==4,"four-part return preview");
        test.assertTrue(menu.clickMenuButton(p,menu.request(CONFIRM)), "double axe disassembly");
        var returned = DOUBLE_AXE.displayParts(Equipment.parts(expected));
        for (int i=0;i<4;i++) test.assertTrue(ItemStack.matches(returned.get(i),inv.getItem(9+i)),"missing part " + i);
        test.succeed();
    }

    @GameTest(template="empty")
    public static void guardWearAndRunes(GameTestHelper test) {
        var p = survivor(test);
        var inputs = example(SWORD);
        inputs.set(0,SWORD.options(0).getLast());
        var registry = test.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        var sharp = registry.getHolderOrThrow(Enchantments.SHARPNESS);
        var smite = registry.getHolderOrThrow(Enchantments.SMITE);
        ItemStack guard = inputs.get(2);
        guard.setDamageValue(guard.getMaxDamage()-1);
        guard.enchant(sharp,2);
        var sword = SWORD.assemble(inputs);
        test.assertTrue(sword.getEnchantments().getLevel(sharp)==2, "guard rune not active");
        var benefits = sword.get(DataComponents.ATTRIBUTE_MODIFIERS);
        sword.hurtAndBreak(1,p,EquipmentSlot.MAINHAND);
        var after = Equipment.parts(sword);
        test.assertTrue(Equipment.inactive(after.get(3)) && !Equipment.broken(sword) && !sword.isEnchanted()
                && after.get(3).getEnchantments().getLevel(sharp)==2, "broken guard lost its rune or still contributes");
        test.assertTrue(!benefits.equals(sword.get(DataComponents.ATTRIBUTE_MODIFIERS)), "broken guard still alters speed");
        inputs.getFirst().enchant(smite,1);
        test.assertTrue(!SWORD.assemble(inputs).isEmpty(),"sharpness and one slayer should coexist");
        inputs.get(1).enchant(registry.getHolderOrThrow(Enchantments.BANE_OF_ARTHROPODS),1);
        test.assertTrue(SWORD.assemble(inputs).isEmpty(),"conflicting guard enchant allowed");
        var menu = new AssemblyMenu(1,p,test.absolutePos(AT));
        p.containerMenu = menu;
        p.getInventory().setItem(9,sword);
        AssemblyInputs.shift(p,9);
        test.assertTrue(menu.template()==SWORD && ItemStack.matches(menu.getSlot(6).getItem(),after.get(3)),
                "guard is not in third preview column");
        menu.clickMenuButton(p,menu.request(CONFIRM));
        test.assertTrue(ItemStack.matches(p.getInventory().getItem(2),after.get(3)), "damaged guard lost on return");
        test.succeed();
    }

    @GameTest(template="empty")
    public static void quickDoubleAxe(GameTestHelper test) {
        var p = survivor(test);
        var inputs = example(DOUBLE_AXE);
        inputs.set(1,AXE.options(0).getLast());
        var expected = DOUBLE_AXE.assemble(inputs);
        p.setItemInHand(InteractionHand.MAIN_HAND,inputs.getFirst());
        p.setItemInHand(InteractionHand.OFF_HAND,inputs.get(1));
        p.getInventory().setItem(9,inputs.get(2));
        p.getInventory().setItem(10,inputs.get(3));
        var menu=AssemblyInputs.open(test,AT,p);
        AssemblyInputs.shift(p,0,9,10);
        test.assertTrue(menu.template()==AXE && !p.getOffhandItem().isEmpty(), "offhand silently consumed");
        menu.clicked(11,40,ClickType.SWAP,p);
        AssemblyInputs.shift(p,11);
        test.assertTrue(menu.template()==DOUBLE_AXE && menu.clickMenuButton(p,menu.confirmationRequest()), "manual dual blade");
        p.closeContainer();
        test.assertTrue(ItemStack.matches(p.getMainHandItem(),expected) && p.getOffhandItem().isEmpty()
                && p.getInventory().getItem(9).isEmpty() && p.getInventory().getItem(10).isEmpty(),"quick double axe cost");
        test.succeed();
    }
}
