package dev.theancientsouls.check;

import dev.theancientsouls.compat.AssemblyJei;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import java.util.List;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.recipe.RecipeIngredientRole;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Only called from the optional JEI profile. Exercise the live recipe API and its rendered slots. */
final class JeiCheck {
    private static int elapsed;
    private static boolean weighted;
    static boolean tick(Minecraft mc) {
        var runtime = AssemblyJei.runtime();
        if (runtime == null || (elapsed==0 && mc.screen != null)) return false;
        var recipes = runtime.getRecipeManager();
        var gui = runtime.getRecipesGui();
        if (++elapsed == 20) {
            var types = recipes.createRecipeLookup(AssemblyJei.TYPE).get().toList();
            expect(types.size()==EquipmentTemplate.values().length, "JEI assembly recipes "+types);
            var factory = runtime.getJeiHelpers().getFocusFactory();
            for (var schema : List.of(EquipmentTemplate.SWORD,EquipmentTemplate.AXE,
                    EquipmentTemplate.DOUBLE_AXE,EquipmentTemplate.PICKAXE)) {
                var input=new java.util.ArrayList<ItemStack>();
                for (int i=0;i<schema.size();i++) input.add(schema.options(i).getFirst());
                var tool=schema.assemble(input);
                var part=Equipment.parts(tool).getFirst();
                expect(part.getDescriptionId().contains(".wooden_"),"missing wood "+schema);
                var search=factory.createFocus(RecipeIngredientRole.OUTPUT,VanillaTypes.ITEM_STACK,tool);
                expect(recipes.createRecipeLookup(AssemblyJei.TYPE).limitFocus(List.of(search)).get().toList()
                        .equals(List.of(schema)),"missing wooden recipe "+schema);
            }
            System.out.println("TAS_CHECK_JEI_WOOD_OK sword, axe, double axe, pickaxe");
            weighted = types.stream().anyMatch(t -> t.name().equals("HEAVY_HELMET"));
            expect(weighted || System.getProperty("tas.legacyRelease")!=null,"missing heavy armor templates");
            int kitCount = 0, armorCount = 0;
            for (var schema : List.of(EquipmentTemplate.HELMET, EquipmentTemplate.CHESTPLATE, EquipmentTemplate.LEGGINGS,
                    EquipmentTemplate.BOOTS, EquipmentTemplate.BOW, EquipmentTemplate.CROSSBOW)) {
                for (var part : schema.options(0)) {
                    var gear = schema.assemble(List.of(part, schema.options(1).getFirst(), schema.options(2).getFirst()));
                    var source = factory.createFocus(RecipeIngredientRole.INPUT, VanillaTypes.ITEM_STACK, part);
                    var result = factory.createFocus(RecipeIngredientRole.OUTPUT, VanillaTypes.ITEM_STACK, gear);
                    var inputs = recipes.createRecipeLookup(AssemblyJei.TYPE).limitFocus(List.of(source)).get().toList();
                    expect(recipes.createRecipeLookup(AssemblyJei.TYPE).limitFocus(List.of(result)).get().toList()
                            .equals(List.of(schema)), "JEI product lookup failed " + part);
                    if (weighted && gear.getItem() instanceof net.minecraft.world.item.ArmorItem) {
                        var heavy = EquipmentTemplate.valueOf("HEAVY_"+schema.name());
                        expect(inputs.size()==2 && inputs.contains(schema) && inputs.contains(heavy),
                                "JEI plate must show both weights "+part+" "+inputs);
                        var alternate = heavy.assemble(List.of(part, schema.options(1).getFirst(), schema.options(2).getFirst()));
                        var old = Equipment.assemble(part, schema.options(1).getLast(), schema.options(2).getFirst());
                        for (var stack : List.of(alternate,old)) {
                            var search = factory.createFocus(RecipeIngredientRole.OUTPUT,VanillaTypes.ITEM_STACK,stack);
                            expect(recipes.createRecipeLookup(AssemblyJei.TYPE).limitFocus(List.of(search)).get().toList()
                                    .equals(List.of(heavy)),"JEI heavy product lookup "+part+" "+stack);
                        }
                    } else expect(inputs.equals(List.of(schema)),"JEI input "+part);
                    kitCount++;
                    if (gear.getItem() instanceof net.minecraft.world.item.ArmorItem) armorCount++;
                }
            }
            expect(armorCount == (weighted?81:73) && kitCount - armorCount == 10 * 2,
                    "JEI armor and ranged pairs "+armorCount+"/"+kitCount);
            System.out.println("TAS_CHECK_JEI_KIT_OK " + kitCount + " core and product pairs");
            for (String material : List.of("redcrag_scale","aether_crystal","sinew","hard_horn")) {
                int slot = material.equals("hard_horn") ? 1 : 2;
                var scaleId = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("the_ancient_souls",material);
                var registered = net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(scaleId);
                if (registered.isEmpty() && System.getProperty("tas.legacyRelease")!=null) continue;
                expect(registered.isPresent(),"missing binding "+material);
                var binding = new ItemStack(registered.get());
                var uses = factory.createFocus(RecipeIngredientRole.INPUT,VanillaTypes.ITEM_STACK,binding);
                var matches = recipes.createRecipeLookup(AssemblyJei.TYPE).limitFocus(List.of(uses)).get().toList();
                var compatible = types.stream().filter(schema -> java.util.stream.IntStream.range(0, schema.size())
                        .anyMatch(i -> schema.storageIndex(i) == slot && schema.options(i).stream()
                                .anyMatch(option -> option.is(registered.get())))).toList();
                expect(!compatible.isEmpty() && matches.size()==compatible.size() && matches.containsAll(compatible),
                        "JEI missing fitting recipes for "+material+" "+matches);
                for (var schema : matches) {
                    var inputs = new java.util.ArrayList<ItemStack>();
                    for (int i=0;i<schema.size();i++)
                        inputs.add(schema.storageIndex(i)==slot ? binding.copy() : schema.options(i).getFirst());
                    var gear = schema.assemble(inputs);
                    expect(!gear.isEmpty() && Equipment.parts(gear).get(slot).is(registered.get()), "invalid fitting "+material+" "+schema);
                }
                System.out.println("TAS_CHECK_JEI_FITTINGS_OK "+material+" slot="+slot+" templates="+matches.size());
            }
            var guard = factory.createFocus(RecipeIngredientRole.INPUT,VanillaTypes.ITEM_STACK,Equipment.guard("iron"));
            var guardMatches = recipes.createRecipeLookup(AssemblyJei.TYPE).limitFocus(List.of(guard)).get().toList();
            expect(guardMatches.equals(List.of(EquipmentTemplate.SWORD)), "JEI guard lookup "+guardMatches);
            var type = EquipmentTemplate.DOUBLE_AXE;
            var doubleAxe = type.assemble(List.of(type.options(0).get(3),type.options(1).get(1),
                    type.options(2).getFirst(),type.options(3).getFirst()));
            var focus = factory.createFocus(RecipeIngredientRole.OUTPUT,VanillaTypes.ITEM_STACK,doubleAxe);
            var axeMatches = recipes.createRecipeLookup(AssemblyJei.TYPE).limitFocus(List.of(focus)).get().toList();
            expect(axeMatches.equals(List.of(type)), "JEI double axe lookup "+axeMatches);
            gui.showTypes(List.of(AssemblyJei.TYPE));
        }
        if (weighted && (elapsed==61 || elapsed==76)) {
            var schema=EquipmentTemplate.valueOf(elapsed==61 ? "BOOTS" : "HEAVY_BOOTS");
            var gear=schema.assemble(List.of(schema.options(0).getFirst(),schema.options(1).getFirst(),
                    schema.options(2).getFirst()));
            gui.show(runtime.getJeiHelpers().getFocusFactory().createFocus(RecipeIngredientRole.OUTPUT,
                    VanillaTypes.ITEM_STACK,gear));
            expect(gui.setRecipeCategory(AssemblyJei.TYPE),"cannot open armor category "+schema);
        }
        if (elapsed==31 || elapsed==57 || weighted && (elapsed==73 || elapsed==88)) {
            expect(gui.isOpen() && !gui.getVisibleRecipeLayouts().isEmpty(),"JEI viewer closed");
            for (var layout : gui.getVisibleRecipeLayouts()) {
                var type = (EquipmentTemplate)layout.getRecipe();
                if (elapsed>60) expect(type.name().equals(elapsed==73?"BOOTS":"HEAVY_BOOTS"),
                        "JEI wrong blueprint "+type);
                var slots = layout.getRecipeSlotsView();
                var inputs = slots.getSlotViews(RecipeIngredientRole.INPUT).stream().map(s->s.getDisplayedItemStack().orElseThrow()).toList();
                var gear = slots.getSlotViews(RecipeIngredientRole.OUTPUT).getFirst().getDisplayedItemStack().orElseThrow();
                expect(ItemStack.matches(type.assemble(inputs),gear), "JEI preview out of sync "+type);
            }
            if (elapsed==57) net.minecraft.client.Screenshot.grab(mc.gameDirectory,"review_jei.png",mc.getMainRenderTarget(),msg->{});
        }
        if (elapsed==(weighted?91:60)) {
            mc.screen.onClose();
            System.out.println("TAS_CHECK_JEI_OK "+EquipmentTemplate.values().length+" templates, guard and double axe focus, rotating parts");
            return true;
        }
        return false;
    }
}
