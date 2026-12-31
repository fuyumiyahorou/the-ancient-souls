package dev.theancientsouls.guide;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.guide.Milestone.*;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.ArmorSets;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.expedition.ExpeditionOres;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.potential.Potential;
import dev.theancientsouls.realms.RealmRunes;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class ProgressionGuideTests {
    @GameTest(template = "empty", batch = "progression_guide")
    public static void thirdVolumeIsIndependentAndReadOnly(GameTestHelper t) {
        var p = new FakePlayer(t.getLevel(), new GameProfile(UUID.randomUUID(), "third-reader"));
        var other = new FakePlayer(t.getLevel(), new GameProfile(UUID.randomUUID(), "third-guest"));
        p.setGameMode(GameType.SURVIVAL);
        other.setGameMode(GameType.SPECTATOR);
        var data = PlayerState.permanent(p);
        long old = Long.MIN_VALUE | STONE.bit() | 1L << 56;
        long ext = Long.MIN_VALUE | SETS.bit() | 1L << 42;
        data.putLong("guide", old);
        data.putLong("guide_extra", ext);
        t.assertTrue(phase2Bits(p) == 0 && !data.contains("guide_phase2") && !STAGES.done(p),
                "old save synthesized volume III or aliased a legacy flag");
        data.putLong("guide_phase2", Long.MIN_VALUE | 1L << 45);
        var inv = p.getInventory();
        inv.setItem(0, dev.theancientsouls.food.harvest.HarvestTable.HEART_PIE.toStack());
        inv.setItem(1, new ItemStack(Items.ECHO_SHARD));
        inv.setItem(2, Fittings.core("royal_chestplate"));
        var before = inv.save(new net.minecraft.nbt.ListTag());
        GuideDiscovery.scan(p);
        t.assertTrue(DISHES.done(p) && ARCHIVE.done(p) && REGALIA.done(p)
                && !CROPS.done(p) && !SEALS.done(p) && !GATE.done(p) && !FITTINGS.done(p),
                "field observations imply unearned prerequisites");
        t.assertTrue(!DISHES.mark(p) && !DISHES.mark(other) && phase2Bits(other)==0, "repeated or shared credit");
        long mask = 0;
        for (var node : values()) if (node.phase2()) {
            t.assertTrue(!node.done(-1L, -1L) && node.done(0, 0, node.bit())
                    && (mask & node.bit()) == 0, "flag alias " + node);
            mask |= node.bit();
            node.mark(p);
        }
        t.assertTrue(mask == (1L << 40) - 1 && STAGES.bit()==1 && FINALE.bit()==1L << 39
                && phase2Bits(p) == (mask | Long.MIN_VALUE | 1L << 45)
                && bits(p)==old && extraBits(p)==ext, "volume moved a saved bit");
        t.assertTrue(before.equals(inv.save(new net.minecraft.nbt.ListTag()))
                && p.totalExperience==0 && PlayerState.souls(p)==0, "guide consumed or granted a reward");
        t.succeed();
    }

    @GameTest(template = "empty", batch = "progression_guide")
    public static void allExampleKitsAssemble(GameTestHelper t) {
        var results = new HashSet<net.minecraft.world.item.Item>();
        int templates = 0;
        int shieldDiagrams = 0;
        for (var template : EquipmentTemplate.values()) {
            var cores = template.options(0);
            boolean fitted = template == template.coreTemplate() && (template.armor()
                    || template == EquipmentTemplate.BOW || template == EquipmentTemplate.CROSSBOW);
            for (var core : fitted || template.shield() ? cores : List.of(cores.getFirst())) {
                var parts = new java.util.ArrayList<ItemStack>();
                parts.add(core);
                for (int i=1; i<template.size(); ++i) parts.add(template.options(i).getFirst());
                var result = template.assemble(parts);
                if (template.shield()) shieldDiagrams++;
                t.assertTrue(!result.isEmpty() && EquipmentTemplate.forStack(result)==template
                        && (!fitted || results.add(result.getItem())), "missing or duplicate diagram " + template + core);
            }
            templates++;
        }
        t.assertTrue(templates==29 && results.size()==101 && shieldDiagrams==3*Equipment.materials().size(),
                "incomplete workshop diagrams");
        t.succeed();
    }

    @GameTest(template = "empty", batch = "progression_guide")
    public static void independentVolumesKeepUnknownFlags(GameTestHelper t) {
        var p = new FakePlayer(t.getLevel(), new GameProfile(UUID.randomUUID(), "route-owner"));
        var peer = new FakePlayer(t.getLevel(), new GameProfile(UUID.randomUUID(), "route-guest"));
        p.setGameMode(GameType.SURVIVAL);
        peer.setGameMode(GameType.SURVIVAL);
        var old = PlayerState.permanent(p);
        long legacy = ((1L << 42) - 1) | Long.MIN_VALUE | (1L << 56);
        old.putLong("guide", legacy);
        t.assertTrue(!old.contains("guide_extra") && extraBits(p) == 0, "missing volume not empty");
        long seen = 0;
        for (var node : values()) {
            if (node.done(p)) {
                t.assertTrue((seen & node.bit()) == 0 && !node.done(0,-1L), "alias " + node);
                seen |= node.bit();
            }
        }
        t.assertTrue(seen == (1L << 42) - 1 && !old.contains("guide_extra"), "legacy guide changed on read");
        old.putLong("guide_extra", Long.MIN_VALUE);
        var inventory = p.getInventory();
        inventory.setItem(0,dev.theancientsouls.realms.RealmGear.material(3,1));
        inventory.setItem(1,dev.theancientsouls.delve.DelveGear.material(2,1));
        inventory.setItem(2,dev.theancientsouls.expedition.ExpeditionItems.ECHO_SHARD.toStack());
        var copy = inventory.save(new net.minecraft.nbt.ListTag());
        GuideDiscovery.scan(p);
        t.assertTrue(bits(p) == legacy && extraBits(p) == (Long.MIN_VALUE | COURT.bit() | MAZE.bit() | PRESSURE.bit())
                && COURT.done(p) && !SANCTUM.done(p) && !SPIRE.done(p) && !COURT.mark(p)
                && copy.equals(inventory.save(new net.minecraft.nbt.ListTag())), "unearned or destructive discovery");
        peer.setGameMode(GameType.SPECTATOR);
        t.assertTrue(!HUNT.mark(peer) && extraBits(peer) == 0 && bits(peer) == 0, "shared or spectator discovery");
        for (var node : values()) if (node.done(0,-1L)) node.mark(p);
        t.assertTrue(bits(p) == legacy && extraBits(p) == (Long.MIN_VALUE | 0xffffL)
                && p.totalExperience == 0 && PlayerState.souls(p) == 0, "volume overlap or reward");
        t.succeed();
    }

    @GameTest(template = "empty", batch = "progression_guide")
    public static void wearingPairIsDifferentFromOwningFrames(GameTestHelper t) {
        var p = new FakePlayer(t.getLevel(), new GameProfile(UUID.randomUUID(), "guide-armor"));
        p.setGameMode(GameType.SURVIVAL);
        var head = EquipmentTemplate.HELMET.assemble(List.of(Fittings.core("iron_helmet"), new ItemStack(Items.STICK),
                Materials.PLANT_FIBER.toStack()));
        var coat = EquipmentTemplate.HEAVY_CHESTPLATE.assemble(List.of(Fittings.core("iron_chestplate"),
                Materials.HARD_HORN.toStack(), Materials.PLANT_FIBER.toStack()));
        p.getInventory().setItem(0,head);
        p.getInventory().setItem(1,coat);
        GuideDiscovery.scan(p);
        t.assertTrue(bits(p)==MAIL.bit() && extraBits(p)==FRAMES.bit(), "pack counted as a worn pair");
        p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD,p.getInventory().removeItemNoUpdate(0));
        p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST,p.getInventory().removeItemNoUpdate(1));
        GuideDiscovery.scan(p);
        t.assertTrue(extraBits(p)==(FRAMES.bit() | SETS.bit()) && ArmorSets.inspect(p).total()==3, "missing pair");
        var returning = new FakePlayer(t.getLevel(), new GameProfile(UUID.randomUUID(), "worn-frame"));
        returning.setGameMode(GameType.SURVIVAL);
        for (var slot : List.of(net.minecraft.world.entity.EquipmentSlot.HEAD,net.minecraft.world.entity.EquipmentSlot.CHEST)) {
            var gear = p.getItemBySlot(slot).copy();
            var parts = Equipment.parts(gear);
            parts.get(1).setDamageValue(parts.get(1).getMaxDamage());
            returning.setItemSlot(slot, Equipment.withParts(gear,parts));
        }
        GuideDiscovery.scan(returning);
        t.assertTrue(extraBits(returning)==SETS.bit() && ArmorSets.inspect(returning).total()==3,
                "intact plates wrongly required frame progress");
        t.succeed();
    }

    private static ItemStack diagram(GameTestHelper t, String id) {
        var level = t.getLevel();
        var recipe = level.getRecipeManager().byKey(ResourceLocation.fromNamespaceAndPath(MOD_ID, id))
                .orElseThrow().value();
        t.assertTrue(recipe instanceof ShapedRecipe && !recipe.isSpecial() && !recipe.isIncomplete()
                && recipe.canCraftInDimensions(3,3) && !recipe.canCraftInDimensions(2,2), "invalid chart " + id);
        var shape = (ShapedRecipe)recipe;
        var cells = shape.getIngredients().stream().map(ingredient -> ingredient.isEmpty() ? ItemStack.EMPTY :
                Arrays.stream(ingredient.getItems()).filter(s -> s.isItemEnabled(level.enabledFeatures()))
                        .filter(ingredient::test).findFirst().orElseThrow().copy()).toList();
        var grid = CraftingInput.of(shape.getWidth(), shape.getHeight(), cells);
        if (GuideProgression.BOOKS.contains(id)) {
            t.assertTrue(cells.getFirst().is(ExpeditionOres.RIME_GEM.get())
                    && cells.get(1).is(Potential.CRYSTAL.get()), "missing expedition cost " + id);
            var old = new java.util.ArrayList<>(cells);
            old.set(0, new ItemStack(Items.LAPIS_LAZULI));
            t.assertTrue(!shape.matches(CraftingInput.of(3,3,old),level),"old lapis shortcut " + id);
        }
        var result = shape.assemble(grid, level.registryAccess());
        t.assertTrue(shape.matches(grid, level) && !result.isEmpty()
                && ItemStack.matches(result, shape.getResultItem(level.registryAccess())), "chart mismatch " + id);
        return result;
    }

    @GameTest(template = "empty", batch = "progression_guide")
    public static void eventSuppliesKeepLegacyProgress(GameTestHelper t) {
        var level = t.getLevel();
        var p = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "event-reader"));
        p.setGameMode(GameType.SURVIVAL);
        long legacy = MEAL.bit() | 1L << 56;
        PlayerState.permanent(p).putLong("guide", legacy);
        var chart = java.util.Map.of("minecraft:arrow", Items.ARROW,
                MOD_ID + ":equipment/mesh_lining", dev.theancientsouls.traits.Linings.MESH.get(),
                MOD_ID + ":kindled_campfire", Items.CAMPFIRE);
        var inventory = p.getInventory();
        int slot = 0;
        for (var pair : chart.entrySet()) {
            var recipe = level.getRecipeManager().byKey(ResourceLocation.parse(pair.getKey())).orElseThrow().value();
            var result = recipe.getResultItem(level.registryAccess());
            t.assertTrue(!recipe.isSpecial() && !recipe.isIncomplete() && recipe.canCraftInDimensions(3,3)
                    && result.is(pair.getValue()) && result.isItemEnabled(level.enabledFeatures()),"bad event diagram " + pair.getKey());
            inventory.setItem(slot++, result.copy());
        }
        var ore = new ItemStack(ExpeditionOres.RIME_ORE.get());
        t.assertTrue(!ore.isEmpty(), "no rime mining icon");
        inventory.setItem(slot++,ore);
        inventory.setItem(slot,ExpeditionOres.RIME_GEM.toStack());
        GuideDiscovery.scan(p);
        t.assertTrue(bits(p)==(legacy | FIRE.bit()) && extraBits(p)==ORES.bit() && values().length==98,
                "prep supplies awarded exploration or an event milestone");
        t.succeed();
    }

    @GameTest(template = "empty", batch = "progression_guide")
    public static void bookAndCrystalChartsPreserveMilestones(GameTestHelper t) {
        var p = new FakePlayer(t.getLevel(), new GameProfile(UUID.randomUUID(), "charts"));
        p.setGameMode(GameType.SURVIVAL);
        long legacy = WING.bit() | 1L << 56;
        PlayerState.permanent(p).putLong("guide", legacy);
        var crystal = diagram(t, "potential_crystal");
        t.assertTrue(crystal.is(Potential.CRYSTAL.get()) && crystal.getCount() == 1, "wrong allocation item");
        p.getInventory().setItem(0, crystal);
        t.assertTrue(new HashSet<>(GuideProgression.BOOKS).size() == 5, "incomplete book chart");
        int slot = 1;
        for (String id : GuideProgression.BOOKS) {
            var book = diagram(t, id);
            t.assertTrue(GuideProgression.matchesBook(id, book)
                    && !GuideProgression.matchesBook(id, RealmRunes.book(t.getLevel(), 1)), "book identity " + id);
            p.getInventory().setItem(slot++, book);
        }
        GuideDiscovery.scan(p);
        t.assertTrue(bits(p) == legacy && Potential.spent(p) == 0, "ownership counted as perk or enchanted part");
        PlayerState.setPerk(p, "potential", 1);
        GuideDiscovery.scan(p);
        t.assertTrue(bits(p) == (legacy | PERK.bit()) && extraBits(p) == (POTENTIAL.bit() | PINNACLE.bit())
                && values().length == 98 && PERK.bit() == 1L << 25
                && RUNE.bit() == 1L << 19 && MAIL.bit() == 1L << 17, "progression shifted old guide bits");
        var registry = t.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        var high = registry.getHolderOrThrow(ResourceKey.create(Registries.ENCHANTMENT,
                ResourceLocation.fromNamespaceAndPath(MOD_ID,"advanced_efficiency")));
        var basic = registry.getHolderOrThrow(Enchantments.POWER);
        var mixed = EnchantedBookItem.createForEnchantment(new EnchantmentInstance(high,1));
        mixed.enchant(basic,1);
        p.getInventory().setItem(0,mixed);
        GuideDiscovery.scan(p);
        t.assertTrue(extraBits(p) == (POTENTIAL.bit() | PINNACLE.bit() | ADVANCED.bit() | STANDARD.bit())
                && bits(p)==(legacy | PERK.bit()), "one book with two grades did not record both tiers");
        t.succeed();
    }

    @GameTest(template = "empty", batch = "progression_guide")
    public static void plateTableMatchesAllHelmetFamilies(GameTestHelper t) {
        var families = new HashSet<String>();
        for (var plate : EquipmentTemplate.HELMET.options(0)) {
            var helmet = EquipmentTemplate.HELMET.assemble(List.of(plate, new ItemStack(Items.STICK),
                    Materials.PLANT_FIBER.toStack()));
            var piece = ArmorSets.piece(helmet);
            t.assertTrue(piece.active() && families.add(piece.material()), "bad material " + plate);
        }
        t.assertTrue(families.size() == GuideProgression.PLATES.size() && families.containsAll(GuideProgression.PLATES)
                && new HashSet<>(GuideProgression.PLATES).size() == families.size(), "stale armor catalogue");
        for (var template : List.of(EquipmentTemplate.CHESTPLATE, EquipmentTemplate.HEAVY_CHESTPLATE)) {
            for (var frame : List.of(new ItemStack(Items.STICK), Materials.HARD_HORN.toStack())) {
                var plate = Fittings.core("iron_chestplate");
                var example = template.assemble(List.of(plate, frame, Materials.PLANT_FIBER.toStack()));
                var piece = ArmorSets.piece(example);
                t.assertTrue(piece.active() && piece.material().equals("iron")
                        && piece.heavy() == (template == EquipmentTemplate.HEAVY_CHESTPLATE)
                        && EquipmentTemplate.forStack(example) == template,
                        "wrong weight for " + template + " with " + frame);
            }
        }
        t.succeed();
    }
}
