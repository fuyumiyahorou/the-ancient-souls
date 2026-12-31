package dev.theancientsouls.compat;

import dev.theancientsouls.clienthud.Panels;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.materials.Materials;
import java.util.*;
import java.util.stream.IntStream;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.ingredients.subtypes.ISubtypeInterpreter;
import mezz.jei.api.ingredients.subtypes.UidContext;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.registration.*;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Discovered by JEI only. The common registry and the normal client never load JEI types. */
@JeiPlugin
public final class AssemblyJei implements IModPlugin {
    public static final RecipeType<EquipmentTemplate> TYPE =
        new RecipeType<>(ResourceLocation.fromNamespaceAndPath(MOD_ID, "assembly"), EquipmentTemplate.class);
    private static IJeiRuntime runtime;
    public static IJeiRuntime runtime() { return runtime; }
    @Override public void onRuntimeAvailable(IJeiRuntime jei) { runtime = jei; }
    @Override public void onRuntimeUnavailable() { runtime = null; }
    @Override public ResourceLocation getPluginUid() { return ResourceLocation.fromNamespaceAndPath(MOD_ID, "jei"); }

    private static List<ItemStack> samples(EquipmentTemplate template) {
        var parts = new ArrayList<ItemStack>();
        for (int i=0;i<template.size();i++) parts.add(template.options(i).getFirst());
        var results = new ArrayList<ItemStack>();
        for (ItemStack head : template.options(0)) {
            parts.set(0,head);
            var result = template.assemble(parts);
            if (result.isEmpty()) throw new IllegalStateException("Invalid assembly example: " + template);
            results.add(result);
        }
        return results;
    }

    // A repaired or enchanted axe still finds its original recipe. Two-headed axes have their own template.
    private static final class GearSubtype implements ISubtypeInterpreter<ItemStack> {
        private String key(ItemStack item) {
            if (dev.theancientsouls.accessories.Accessories.capacity(item)>0)
                return BuiltInRegistries.ITEM.getKey(dev.theancientsouls.accessories.Accessories.mainMaterial(item).getItem()).toString();
            var parts = Equipment.parts(item);
            var type = EquipmentTemplate.forStack(item);
            return type == null ? "" : type.name()+"/"+BuiltInRegistries.ITEM.getKey(parts.getFirst().getItem());
        }
        @Override public Object getSubtypeData(ItemStack item, UidContext context) { return key(item); }
        @Override public String getLegacyStringSubtypeInfo(ItemStack item, UidContext context) { return key(item); }
    }

    @Override public void registerItemSubtypes(ISubtypeRegistration registration) {
        var seen = new HashSet<Item>();
        for (var type : EquipmentTemplate.values()) for (var item : samples(type))
            if (seen.add(item.getItem())) registration.registerSubtypeInterpreter(item.getItem(),new GearSubtype());
    }

    @Override public void registerExtraIngredients(IExtraIngredientRegistration registration) {
        var items = new ArrayList<ItemStack>();
        var heads = new HashSet<Item>();
        for (var type : EquipmentTemplate.values()) {
            for (var head : type.options(0)) if (heads.add(head.getItem())) items.add(head);
            items.addAll(samples(type));
        }
        registration.addExtraItemStacks(items);
    }

    @Override public void registerCategories(IRecipeCategoryRegistration registration) {
        registration.addRecipeCategories(new Category(registration.getJeiHelpers().getGuiHelper()));
    }
    @Override public void registerRecipeCatalysts(IRecipeCatalystRegistration registration) {
        registration.addRecipeCatalyst(Materials.ASSEMBLY_TABLE.get(), TYPE);
    }
    @Override public void registerRecipes(IRecipeRegistration registration) {
        registration.addRecipes(TYPE, List.of(EquipmentTemplate.values()));
    }

    private static final class Category implements IRecipeCategory<EquipmentTemplate> {
        private final IDrawable table, arrow, grindstone;
        Category(IGuiHelper gui) {
            table = gui.createDrawableItemLike(Materials.ASSEMBLY_TABLE.get());
            arrow = gui.getRecipeArrow();
            grindstone = gui.createDrawableItemLike(Items.GRINDSTONE);
        }
        @Override public RecipeType<EquipmentTemplate> getRecipeType() { return TYPE; }
        @Override public Component getTitle() { return Materials.ASSEMBLY_TABLE.get().getName(); }
        @Override public IDrawable getIcon() { return table; }
        @Override public int getWidth() { return 166; }
        @Override public int getHeight() { return 78; }

        private static int center(EquipmentTemplate type,int column) {
            return (2*column+1)*108/(2*type.size());
        }

        @Override public void setRecipe(IRecipeLayoutBuilder layout, EquipmentTemplate type, IFocusGroup focuses) {
            var output = layout.addOutputSlot(141,20).setOutputSlotBackground().addItemStacks(samples(type));
            for (int i=0; i<type.size(); i++) {
                int column = i;
                var input = layout.addInputSlot(center(type,i)-8,20).setStandardSlotBackground()
                    .addItemStacks(type.options(i)).addRichTooltipCallback((slot,tip) -> tip.add(type.role(column)));
                if (i==0) layout.createFocusLink(input,output);
            }
        }

        @Override public void onDisplayedIngredientsUpdate(EquipmentTemplate template, List<IRecipeSlotDrawable> slots, IFocusGroup focus) {
            // The output slot is first. Recompute from the actual rotating inputs instead of displaying a fixed grip.
            if (slots.size()!=template.size()+1) return;
            var parts = IntStream.range(1,slots.size()).mapToObj(i->slots.get(i).getDisplayedItemStack().orElse(ItemStack.EMPTY)).toList();
            var result = template.assemble(parts);
            if (!result.isEmpty()) slots.getFirst().createDisplayOverrides().addItemStack(result);
        }
        @Override public void draw(EquipmentTemplate type, IRecipeSlotsView slots, GuiGraphics g, double mx, double my) {
            var font = Minecraft.getInstance().font;
            String grade=slots.getSlotViews().getFirst().getDisplayedItemStack()
                    .map(out->(type.storage()?Component.translatable("assembly."+MOD_ID+".capacity",
                            dev.theancientsouls.accessories.Accessories.capacity(out)):
                            Component.translatable("jei."+MOD_ID+".level",Equipment.level(out))).getString())
                    .orElse("");
            int gradeWidth=Math.min(70,font.width(grade));
            Panels.label(g,font,type.label().getString(),3,3,153-gradeWidth,0x303030,false);
            Panels.label(g,font,grade,162-gradeWidth,3,gradeWidth,0x244470,false);
            g.fill(2,13,164,14,0x40000000);
            arrow.draw(g,108,20);
            int width=108/type.size()-2;
            for (int i=0;i<type.size();i++) {
                String role=type.role(i).getString();
                int cx=center(type,i);
                int space=role.indexOf(' ');
                if (font.width(role)>width && space>0) {
                    Panels.centered(g,font,role.substring(0,space),cx,39,width,0x303030,false);
                    Panels.centered(g,font,role.substring(space+1),cx,49,width,0x303030,false);
                } else Panels.centered(g,font,role,cx,39,width,0x303030,false);
            }
            // These touch in the world. Do not expose a grindstone as a recipe ingredient.
            g.fill(2,59,164,60,0x40000000);
            table.draw(g,2,61);
            grindstone.draw(g,18,61);
            var hint=Component.translatable("jei."+MOD_ID+".grindstone");
            Panels.label(g,font,hint.getString(),37,65,126,0x363636,false);
        }
    }
}
