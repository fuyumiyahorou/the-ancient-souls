package dev.theancientsouls.clienthud;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.expedition.ExpeditionOres;
import dev.theancientsouls.guide.GuideProgression;
import dev.theancientsouls.guide.Milestone;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.primitive.PrimitiveCraft;
import dev.theancientsouls.traits.Linings;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Small, read-only recipe diagrams. No recipe unlocks or inventory operations. */
final class GuideRecipes {
    private static final ResourceLocation ARROW = ResourceLocation.withDefaultNamespace("container/furnace/burn_progress");
    private static final int STEP_MS = 4800;
    private record Page(Component station, boolean shapeless, int columns, List<List<ItemStack>> cells, ItemStack result) {}
    private final Milestone node;
    private final List<Page> pages = new ArrayList<>();
    private final Map<ResourceLocation, RecipeHolder<?>> sources = new HashMap<>();
    private long elapsed, lastFrame = Util.getMillis();
    private boolean browsing;
    private long alternatives;
    private final Map<net.minecraft.world.item.Item,ItemStack> rawFoods = new HashMap<>();

    private final GuidePhase flow;

    private GuideRecipes(Milestone node) {
        this.node = node;
        flow = node.phase2() ? new GuidePhase(node) : null;
    }

    static GuideRecipes find(Minecraft mc, Milestone node) {
        if (mc.level == null) return null;
        var chart = new GuideRecipes(node);
        chart.populate(mc);
        // Retain missing recipe IDs as well, so a later data pack reload can restore the diagram.
        return chart;
    }

    private void populate(Minecraft mc) {
        pages.clear();
        sources.clear();
        rawFoods.clear();
        browsing=false;
        alternatives=0;
        elapsed = 0;
        switch (node) {
            case SEVEN_ORES -> {
                add(mc, "expedition/prospecting_rod");
                add(mc, "accessories/skyheart_charm");
                add(mc, "accessories/ancient_ward");
            }
            case GOLD_COURT -> {
                add(mc, "equipment/royal_axe_head");
            }
            case MARSHAL -> {
                add(mc, "infernal_charm");
            }
            case DRAGON -> {
                add(mc, "expedition/astral_bait");
            }
            case WEST -> {
                add(mc, "myth/moonlit_dew");
                add(mc, "myth/granite_tonic");
                add(mc, "myth/updraft_tonic");
            }
            case ELDER_DRAKES -> {
                add(mc, "expedition/cataclysm_sigil");
                add(mc, "expedition/permafrost_sigil");
                add(mc, "expedition/tempest_sigil");
            }
            case KING_HEADS -> {
                add(mc, "triune_pendant");
            }
            case REGALIA -> {
                add(mc, "fittings/royal_chestplate", "core_royal_chestplate");
                add(mc, "fittings/regal_chestplate", "core_regal_chestplate");
            }
            case RELICS -> {
                add(mc, "relics/warden_fork");
                add(mc, "relics/marrow_casket");
                add(mc, "relics/infernal_fan");
                add(mc, "relics/void_mirror");
            }
            case CROPS -> {
                add(mc, "harvest/roasted_radish_campfire_cooking", "roasted_radish");
                add(mc, "harvest/roasted_pea_campfire_cooking", "roasted_pea");
                add(mc, "harvest/roasted_tomato_campfire_cooking", "roasted_tomato");
                add(mc, "harvest/roasted_maize_campfire_cooking", "roasted_maize");
                add(mc, "harvest/roasted_onion_campfire_cooking", "roasted_onion");
                add(mc, "harvest/roasted_oat_campfire_cooking", "roasted_oat");
                add(mc, "harvest/roasted_cabbage_campfire_cooking", "roasted_cabbage");
                add(mc, "harvest/roasted_leek_campfire_cooking", "roasted_leek");
            }
            case DISHES -> {
                add(mc, "harvest/radish_broth");
                add(mc, "harvest/spring_salad");
                add(mc, "harvest/pea_chowder");
                add(mc, "harvest/pea_fritter");
                add(mc, "harvest/tomato_bisque");
                add(mc, "harvest/tomato_toast");
                add(mc, "harvest/maize_stew");
                add(mc, "harvest/maize_cake");
                add(mc, "harvest/onion_stock");
                add(mc, "harvest/onion_flatbread");
                add(mc, "harvest/berry_oatmeal");
                add(mc, "harvest/trail_biscuit");
                add(mc, "harvest/cabbage_pot");
                add(mc, "harvest/cabbage_wrap");
                add(mc, "harvest/leek_pottage");
                add(mc, "harvest/leek_roll");
                add(mc, "harvest/heart_pie");
                for (String food : dev.theancientsouls.food.harvest.HarvestTable.wildIngredients())
                    add(mc,"harvest/cooked_"+food+"_campfire_cooking","cooked_"+food);
                for (String dish : dev.theancientsouls.food.harvest.HarvestTable.wildRecipes())
                    add(mc,"harvest/"+dish);
            }
            case VITALITY -> {
                add(mc, "ancient_life_core");
            }
            case FINALE -> {
                add(mc, "abyss/fragment_pendant");
            }
            case BLUEPRINTS -> {
                for (var template : EquipmentTemplate.values())
                    example(template, template.options(0).getFirst());
            }
            case FITTINGS -> {
                for (var template : List.of(EquipmentTemplate.HELMET, EquipmentTemplate.CHESTPLATE,
                        EquipmentTemplate.LEGGINGS, EquipmentTemplate.BOOTS, EquipmentTemplate.BOW,
                        EquipmentTemplate.CROSSBOW, EquipmentTemplate.ROUND_SHIELD,
                        EquipmentTemplate.SHIELD, EquipmentTemplate.TOWER_SHIELD)) {
                    for (var core : template.options(0)) example(template, core);
                }
            }
            case FIBER -> {
                add(mc, "fiber_from_plants", "plant_fiber");
                add(mc, "primitive/bark_cord");
                add(mc, "primitive/unravel_cord", "minecraft:string");
            }
            case TABLE -> add(mc, "assembly_table");
            case AXE, PICK -> {
                String head = node == Milestone.AXE ? "stone_axe_head" : "stone_pickaxe_head";
                assembly(node == Milestone.AXE ? EquipmentTemplate.AXE : EquipmentTemplate.PICKAXE,
                        BuiltInRegistries.ITEM.get(id(head)).getDefaultInstance());
                add(mc, "equipment/" + head);
                boolean axe = node == Milestone.AXE;
                var rough = (axe ? PrimitiveCraft.ROUGH_AXE : PrimitiveCraft.ROUGH_PICK).toStack();
                field(axe ? "knap_axe" : "knap_pick", Materials.STONE_BLANK.toStack(axe ? 1 : 2), rough);
                field("grind", rough, BuiltInRegistries.ITEM.get(id(head)).getDefaultInstance());
            }
            case WOOD -> {
                add(mc, "minecraft:oak_planks");
                add(mc, "hardwood");
                add(mc, "ebony");
            }
            case IRON -> add(mc, "minecraft:iron_ingot_from_smelting_raw_iron", "minecraft:iron_ingot");
            case CLAY -> add(mc, "survival/clay_flask");
            case FLASK -> {
                add(mc, "survival/flask");
                var dry = PrimitiveCraft.DRY_FLASK.toStack();
                field("dry", BuiltInRegistries.ITEM.get(id("clay_flask")).getDefaultInstance(), dry);
                field("pit", dry, BuiltInRegistries.ITEM.get(id("flask")).getDefaultInstance());
            }
            case FIRE -> {
                add(mc, "kindled_campfire", "minecraft:campfire");
                add(mc, "fire_drill");
            }
            case CLEAN -> {
                add(mc, "survival/clean_water");
                add(mc, "survival/filtered_water", "clean_water");
            }
            case BED -> {
                add(mc, "minecraft:white_bed");
                add(mc, "fiber_string", "minecraft:string");
                add(mc, "minecraft:white_wool_from_string", "minecraft:white_wool");
            }
            case MEAL -> {
                add(mc, "food/hunter_stew");
                add(mc, "food/pumpkin_soup");
                add(mc, "food/baked_carrot_campfire_cooking", "baked_carrot");
            }
            case BRONZE -> alloy(mc, "bronze");
            case STEEL -> {
                alloy(mc, "steel");
                alloy(mc, "violet_steel");
                alloy(mc, "dark_steel");
                grips(mc, "steel");
            }
            case EMBERSTEEL -> alloy(mc, "ember_steel");
            case SWORD -> {
                assembly(EquipmentTemplate.SWORD, BuiltInRegistries.ITEM.get(id("iron_sword_blade")).getDefaultInstance());
                add(mc, "equipment/iron_sword_blade");
                add(mc, "equipment/iron_sword_guard");
                add(mc, "equipment/wooden_sword_guard");
                add(mc, "equipment/stone_sword_guard");
                add(mc, "equipment/copper_sword_guard");
                assembly(EquipmentTemplate.SPEAR, BuiltInRegistries.ITEM.get(id("iron_spear_head")).getDefaultInstance());
                add(mc, "equipment/iron_spear_head");
                add(mc, "equipment/long_shaft");
                assembly(EquipmentTemplate.DAGGER, BuiltInRegistries.ITEM.get(id("iron_dagger_blade")).getDefaultInstance());
                add(mc, "equipment/iron_dagger_blade");
                add(mc, "equipment/short_grip");
                add(mc, "equipment/bone_long_shaft");
                add(mc, "equipment/bone_short_grip");
                add(mc, "field_patch");
            }
            case MAIL -> {
                assembly(EquipmentTemplate.CHESTPLATE, Fittings.core("iron_chestplate"));
                add(mc, "minecraft:iron_chestplate", "core_iron_chestplate");
                for (String slot : List.of("helmet", "chestplate", "leggings", "boots"))
                    add(mc, "fittings/chainmail_" + slot, "core_chainmail_" + slot);
            }
            case FRAMES -> {
                assembly(EquipmentTemplate.HEAVY_CHESTPLATE, Fittings.core("iron_chestplate"),
                        Materials.PLANT_FIBER.toStack(), Materials.HARD_HORN.toStack());
                for (String lining : List.of("fur", "mesh", "adaptive"))
                    add(mc, "equipment/" + lining + "_lining");
            }
            case SETS -> {
                assembly(EquipmentTemplate.CHESTPLATE, Fittings.core("rock_shell_chestplate"), Linings.ADAPTIVE.toStack());
                for (String slot : List.of("helmet", "chestplate", "leggings", "boots"))
                    add(mc, "fittings/rock_shell_" + slot, "core_rock_shell_" + slot);
            }
            case LEDGER -> add(mc, "enchantment_ledger");
            case POTENTIAL -> add(mc, "potential_crystal");
            case RUNE -> add(mc, "minecraft:enchanting_table");
            case STANDARD -> add(mc, "minecraft:anvil");
            case ADVANCED -> add(mc, "minecraft:bookshelf");
            case PINNACLE -> {
                for (String book : GuideProgression.BOOKS) add(mc, book, "minecraft:enchanted_book");
            }
            case RECYCLE -> add(mc, "minecraft:grindstone");
            case BANDAGE -> {
                add(mc, "bandage");
                add(mc, "bandage_from_wool", "bandage");
                add(mc, "yarrow_seeds");
                add(mc, "herbal_dressing");
                add(mc, "advanced_bandage");
                add(mc, "emergency_bandage");
                add(mc, "splint");
                add(mc, "pain_patch");
            }
            case CHARM -> {
                add(mc, "accessories/guard_ring");
                add(mc, "accessories/wind_amulet");
                add(mc, "accessories/miner_ring");
                add(mc, "accessories/aether_amulet");
                for (String ring : List.of("hearth", "breeze", "antidote", "stride"))
                    add(mc, "accessories/" + ring + "_ring");
            }
            case PRESSURE -> {
                for (String name : List.of("rime", "pyre", "chime"))
                    add(mc, "accessories/" + name + "_charm");
            }
            case ORES -> {
                field("rime", new ItemStack(ExpeditionOres.RIME_ORE.get()), ExpeditionOres.RIME_GEM.toStack());
                field("pyre", new ItemStack(ExpeditionOres.PYRE_ORE.get()), ExpeditionOres.PYRE_GEM.toStack());
                field("chime", new ItemStack(ExpeditionOres.CHIME_ORE.get()), ExpeditionOres.CHIME_GEM.toStack());
                mount(mc,"rime_long_shaft",EquipmentTemplate.SPEAR);
            }
            case SPIRE -> add(mc,"accessories/spire_charm");
            case MAZE -> {
                mount(mc,"bastion_lining",EquipmentTemplate.CHESTPLATE);
                mount(mc,"censer_short_grip",EquipmentTemplate.DAGGER);
                add(mc,"accessories/folded_star_charm");
            }
            case SANCTUM -> mount(mc,"current_lining",EquipmentTemplate.CHESTPLATE);
            case CITADEL -> mount(mc,"brand_long_shaft",EquipmentTemplate.SPEAR);
            case COURT -> add(mc,"accessories/veil_anchor");
            case WAYSTONE -> add(mc,"base_waystone");
            case PACK -> {
                for (var template : List.of(EquipmentTemplate.BACKPACK, EquipmentTemplate.BELT))
                    example(template, template.options(0).getFirst());
            }
            case MAP -> add(mc, "minecraft:map");
            case HORN -> add(mc, "hard_horn_from_goat_horn", "hard_horn");
            case FROST -> {
                add(mc, "frost_iron_ingot_from_smelting_raw_frost_iron", "frost_iron_ingot");
                grips(mc, "frost_iron");
            }
            case NETHER -> {
                add(mc, "minecraft:flint_and_steel", "core_flint_and_steel");
                assembly(EquipmentTemplate.FLINT_AND_STEEL, Fittings.core("flint_and_steel"));
            }
            case END -> add(mc, "minecraft:ender_eye");
            case HUNT -> add(mc, "kindled_campfire", "minecraft:campfire");
            case TIDE -> add(mc, "equipment/mesh_lining");
            case DRIFT -> add(mc, "minecraft:arrow");
            case CRYSTAL -> {
                alloy(mc, "white_gold");
                alloy(mc, "red_gold");
                alloy(mc, "violet_gold");
                alloy(mc, "dark_gold");
            }
            default -> { }
        }
    }

    // Template order matches the assembly screen, including the double axe's second head.
    private void example(EquipmentTemplate template, ItemStack core) {
        var parts = new ArrayList<ItemStack>(template.size());
        parts.add(core);
        for (int i = 1; i < template.size(); i++) parts.add(template.options(i).getFirst());
        var result = template.assemble(parts);
        if (!result.isEmpty()) pages.add(new Page(template.label(), false, parts.size(),
                parts.stream().map(List::of).toList(), result));
    }

    private void mount(Minecraft mc, String fitting, EquipmentTemplate template) {
        int before = pages.size();
        add(mc, "equipment/" + fitting);
        if (before == pages.size()) return;
        var part = pages.getLast().result.copyWithCount(1);
        if (template == EquipmentTemplate.CHESTPLATE) assembly(template, Fittings.core("iron_chestplate"), part);
        else {
            String head = template == EquipmentTemplate.SPEAR ? "iron_spear_head" : "iron_dagger_blade";
            assembly(template, BuiltInRegistries.ITEM.get(id(head)).getDefaultInstance(), Materials.PLANT_FIBER.toStack(), part);
        }
    }

    private void grips(Minecraft mc, String material) {
        for (String grip : List.of("grip", "long_shaft", "short_grip"))
            add(mc, "equipment/" + material + "_" + grip);
    }

    // Field actions have a held stack and a surface, never a crafting-grid recipe.
    private void field(String action, ItemStack input, ItemStack result) {
        if (!input.isEmpty() && !result.isEmpty())
            pages.add(new Page(Component.translatable("guide." + MOD_ID + ".field." + action),
                false, 1, List.of(List.of(input)), result));
    }

    private void alloy(Minecraft mc, String metal) {
        add(mc, metal + "_blend");
        add(mc, metal + "_ingot_from_smelting_" + metal + "_blend", metal + "_ingot");
    }

    private void assembly(EquipmentTemplate template, ItemStack head) {
        assembly(template, head, Materials.PLANT_FIBER.toStack());
    }

    private void assembly(EquipmentTemplate template, ItemStack head, ItemStack binding) {
        var grip = template == EquipmentTemplate.SPEAR || template == EquipmentTemplate.DAGGER
                ? template.options(1).getFirst().copy() : new ItemStack(Items.STICK);
        assembly(template, head, binding, grip);
    }

    private void assembly(EquipmentTemplate template, ItemStack head, ItemStack binding, ItemStack grip) {
        var parts = new ArrayList<ItemStack>();
        parts.add(head);
        parts.add(grip);
        if (template == EquipmentTemplate.SWORD) parts.add(Equipment.guard("iron"));
        parts.add(binding);
        var result = template.assemble(parts);
        var station = Materials.ASSEMBLY_TABLE.get().getName().copy();
        if (template.armor()) station.append(" · ").append(template.label());
        if (!result.isEmpty()) pages.add(new Page(station, false,
                parts.size(), parts.stream().map(List::of).toList(), result));
    }

    private static ResourceLocation id(String path) {
        return path.contains(":") ? ResourceLocation.parse(path) : ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }

    private void add(Minecraft mc, String path) {
        add(mc, path, path.substring(path.lastIndexOf('/') + 1));
    }

    private void add(Minecraft mc, String path, String expected) {
        var key = id(path);
        var holder = mc.level.getRecipeManager().byKey(key).orElse(null);
        sources.put(key, holder);
        if (holder == null) return;
        var recipe = holder.value();
        if (recipe.isSpecial() || recipe.isIncomplete()) return;
        var result = recipe.getResultItem(mc.level.registryAccess());
        var enabled = mc.level.enabledFeatures();
        if (result.isEmpty() || !result.isItemEnabled(enabled)
                || !BuiltInRegistries.ITEM.getKey(result.getItem()).equals(id(expected))) return;
        if (GuideProgression.BOOKS.contains(path) && !GuideProgression.matchesBook(path, result)) return;

        Component station;
        int width = 1, columns = 1;
        boolean loose = recipe instanceof ShapelessRecipe;
        if (loose || recipe instanceof ShapedRecipe) {
            if (!recipe.canCraftInDimensions(3, 3)) return;
            columns = recipe.canCraftInDimensions(2, 2) ? 2 : 3;
            width = recipe instanceof ShapedRecipe shape ? shape.getWidth() : columns;
            station = columns == 2 ? Component.translatable("guide." + MOD_ID + ".portable")
                    : Items.CRAFTING_TABLE.getDescription();
        } else if (recipe.getType() == RecipeType.CAMPFIRE_COOKING) station = Items.CAMPFIRE.getDescription();
        else if (recipe.getType() == RecipeType.SMELTING) station = Items.FURNACE.getDescription();
        else return;

        // A narrow shaped recipe must keep the holes in each row when placed in a square grid.
        var cells = new ArrayList<List<ItemStack>>(columns * columns);
        for (int i = 0; i < columns * columns; i++) cells.add(List.of(ItemStack.EMPTY));
        var ingredients = recipe.getIngredients();
        if (width < 1 || width > columns || ingredients.size() > width * columns) return;
        for (int i = 0; i < ingredients.size(); i++) {
            var input = ingredients.get(i);
            if (input.isEmpty()) continue;
            var choices = Arrays.stream(input.getItems()).filter(item -> !item.isEmpty() && item.isItemEnabled(enabled))
                    .filter(input::test).toList();
            if (choices.isEmpty()) return;
            cells.set(i / width * columns + i % width, choices);
        }
        pages.add(new Page(station, loose, columns, cells, result));
        // Only relay the source from the actual, unambiguous recipe. Reloads can replace it.
        if (node==Milestone.DISHES && recipe.getType()==RecipeType.CAMPFIRE_COOKING && cells.getFirst().size()==1)
            rawFoods.put(result.getItem(),cells.getFirst().getFirst());
    }

    private boolean changed(RecipeManager manager) {
        for (var source : sources.entrySet())
            if (manager.byKey(source.getKey()).orElse(null) != source.getValue()) return true;
        return false;
    }

    int size() { return pages.size() + (flow == null ? 0 : 1); }
    int step() { return size() == 0 ? -1 : (int)(elapsed / STEP_MS % size()); }

    ItemStack product() {
        int index=step()-(flow==null?0:1);
        return index<0 ? ItemStack.EMPTY : pages.get(index).result.copy();
    }

    boolean refresh(Minecraft mc) {
        if (mc.level == null || !changed(mc.level.getRecipeManager())) return false;
        populate(mc);
        return true;
    }

    void resume() { lastFrame = Util.getMillis(); }

    private boolean showProduct() {
        if (flow != null) return true;
        return switch (node) {
            case WOOD, STEEL, CRYSTAL, BED, SWORD, PACK, RUNE, AXE, PICK, FIBER, FLASK,
                 MAIL, POTENTIAL, BANDAGE, FROST, NETHER, END, CHARM, PRESSURE, ORES, SPIRE, MAZE,
                 SANCTUM, CITADEL, COURT, FRAMES, SETS, PINNACLE, HUNT, TIDE, DRIFT, WAYSTONE -> true;
            default -> false;
        };
    }

    private static Component product(ItemStack result) {
        var entries = result.get(DataComponents.STORED_ENCHANTMENTS);
        if (entries != null && entries.size() == 1)
            return entries.keySet().iterator().next().value().description();
        return result.getHoverName();
    }

    int headingWidth(Font font) {
        int width = flow == null ? 0 : 118;
        for (var page : pages) {
            width = Math.max(width, font.width(page.station));
            if (showProduct()) width = Math.max(width, font.width(product(page.result)));
            if (page.shapeless) width = Math.max(width, font.width(shapeless()) + 57);
        }
        return width;
    }

    private static Component shapeless() { return Component.translatable("guide." + MOD_ID + ".shapeless"); }

    boolean turn(int direction) {
        if (size() < 2 || direction == 0) return false;
        elapsed = Math.floorMod(elapsed / STEP_MS + direction, size()) * STEP_MS;
        // A long cookbook should not move on while the player reads the article beside it.
        if (node==Milestone.DISHES) {
            browsing=true;
            alternatives=0;
        }
        lastFrame = Util.getMillis();
        return true;
    }

    void render(GuiGraphics g, int x, int y, int width, boolean hovered, int mx, int my) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || size() == 0) return;
        long now = Util.getMillis();
        if (!hovered) {
            if (browsing) alternatives+=now-lastFrame;
            else elapsed+=now-lastFrame;
        }
        lastFrame = now;
        int index = step();
        if (flow != null && index == 0) {
            flow.render(g, mc.font, x, y, width, size());
            return;
        }
        Page page = pages.get(flow == null ? index : index-1);
        var font = mc.font;
        String count = size() == 1 ? "" : Component.translatable(
                "guide." + MOD_ID + ".figure", index + 1, size()).getString();
        // Identify each material without requiring the player to hover and pause the rotation.
        String heading = (showProduct() ? product(page.result) : page.station).getString();
        GuidePhase.fit(g, font, heading, x + width / 2, y + 1, width - 2, Panels.GOLD);
        if (showProduct()) GuidePhase.fit(g, font, page.station.getString(), x + width / 2, y + 12, width - 2, Panels.AQUA);
        // The space above and below the output is free even with a full 3x3 input grid.
        int outputCenter = x + 56 + (width - 56) / 2;
        if (page.shapeless) GuidePhase.fit(g, font, shapeless().getString(), outputCenter, y + 26, width - 57, Panels.AQUA);
        if (!count.isEmpty()) GuidePhase.fit(g, font, count, outputCenter, y + 67, width - 57, Panels.MUTED);

        if (page.columns == 4) x += (width - 106) / 2;
        int rows = page.cells.size() / page.columns;
        int left = x + Math.max(1, 28 - page.columns * 9);
        int top = y + 51 - rows * 9;
        ItemStack hover = ItemStack.EMPTY;
        for (int i = 0; i < page.cells.size(); i++) {
            var choices = page.cells.get(i);
            ItemStack input = choices.get((int)((browsing ? alternatives : elapsed) / 1600 % choices.size()));
            if (slot(g, input, left + i % page.columns * 18, top + i / page.columns * 18, mx, my)) hover = input;
        }
        if (page.columns == 4) g.drawCenteredString(font, "→", x + 79, y + 47, 0xffffff);
        else g.blitSprite(ARROW, outputCenter - 23, y + 43, 24, 16);
        if (slot(g, page.result, page.columns == 4 ? x + 86 : outputCenter + 5, y + 42, mx, my)) hover = page.result;
        if (hover.isEmpty()) return;
        var raw=rawFoods.get(hover.getItem());
        if (raw!=null) {
            // The same cooked ingredient also appears in shaped and shapeless dish grids.
            for (var line:Screen.getTooltipFromItem(mc,raw)) {
                if (line.getContents() instanceof TranslatableContents tr && tr.getKey().equals("harvest."+MOD_ID+".wild")) {
                    var info=new ArrayList<>(Screen.getTooltipFromItem(mc,hover));
                    info.add(line);
                    g.renderComponentTooltip(font,info,mx,my);
                    return;
                }
            }
        }
        g.renderTooltip(font, hover, mx, my);
    }

    private static boolean slot(GuiGraphics g, ItemStack stack, int x, int y, int mx, int my) {
        g.blitSprite(Panels.SLOT, x, y, 18, 18);
        if (stack.isEmpty()) return false;
        g.renderItem(stack, x + 1, y + 1);
        g.renderItemDecorations(Minecraft.getInstance().font, stack, x + 1, y + 1);
        return mx >= x && mx < x + 18 && my >= y && my < y + 18;
    }
}
