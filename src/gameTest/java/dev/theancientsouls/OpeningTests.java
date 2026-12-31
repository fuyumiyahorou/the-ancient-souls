package dev.theancientsouls;

import dev.theancientsouls.materials.AssemblyInputs;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.trauma.Trauma;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class OpeningTests {
    private static ItemStack craft(GameTestHelper test, int width, ItemStack... ingredients) {
        var level = test.getLevel();
        var input = CraftingInput.of(width, ingredients.length / width, List.of(ingredients));
        return level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level)
                .map(recipe -> recipe.value().assemble(input, level.registryAccess())).orElse(ItemStack.EMPTY);
    }

    private static FakePlayer survivor(GameTestHelper test) {
        var player = AssemblyInputs.artisan(test, "opening");
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(test.absolutePos(new BlockPos(2, 1, 2)).getCenter());
        return player;
    }

    @GameTest(template = "empty")
    public static void blankCobbleRoundTrip(GameTestHelper test) {
        var blank = Materials.STONE_BLANK.get();
        for (var cobble : List.of(Items.COBBLESTONE, Items.MOSSY_COBBLESTONE, Items.COBBLED_DEEPSLATE, Items.BLACKSTONE)) {
            var out = craft(test, 1, cobble.getDefaultInstance());
            test.assertTrue(out.is(blank) && out.getCount() == 4, "wrong split " + cobble);
            var merged = craft(test, 2, out.split(1), out.split(1), out.split(1), out.split(1));
            test.assertTrue(merged.is(Items.COBBLESTONE) && merged.getCount() == 1 && out.isEmpty(),
                    "wrong merge " + cobble);
        }
        for (var other : List.of(Items.STONE, Items.COBBLESTONE_SLAB, Items.COBBLESTONE_WALL, Items.DEEPSLATE))
            test.assertTrue(!craft(test, 1, other.getDefaultInstance()).is(blank), "unsupported split " + other);
        var named = Items.COBBLESTONE.getDefaultInstance();
        named.set(DataComponents.CUSTOM_NAME, Component.literal("Named"));
        test.assertTrue(!craft(test, 1, named).is(blank), "lost modified cobble");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void toolGrassFiberKeepsSeeds(GameTestHelper test) {
        var p = survivor(test);
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(2, 1, 3));
        // GearPolicy strips gameplay enchantments from retired vanilla tools.
        var silk = Equipment.create("pickaxe", "iron");
        var silkTouch = level.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolderOrThrow(net.minecraft.world.item.enchantment.Enchantments.SILK_TOUCH);
        silk.enchant(silkTouch, 1);
        test.assertTrue(silk.getEnchantmentLevel(silkTouch) == 1, "inactive silk-touch fixture");
        for (var grass : List.of(Blocks.SHORT_GRASS, Blocks.TALL_GRASS)) {
            for (var tool : List.of(ItemStack.EMPTY, new ItemStack(Items.STICK), new ItemStack(Items.SHEARS), silk)) {
                int rolls = tool.is(Items.STICK) ? 256 : 16;
                int fibers = 0;
                for (int i = 0; i < rolls; i++) {
                    var drops = new java.util.ArrayList<ItemEntity>();
                    var seeds = new ItemEntity(level, pos.getX(), pos.getY(), pos.getZ(), new ItemStack(Items.WHEAT_SEEDS));
                    drops.add(seeds);
                    net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(
                            new net.neoforged.neoforge.event.level.BlockDropsEvent(level, pos, grass.defaultBlockState(),
                                    null, drops, p, tool));
                    test.assertTrue(drops.contains(seeds) && seeds.getItem().getCount() == 1, "vanilla seed changed");
                    for (var drop : drops) if (drop.getItem().is(Materials.PLANT_FIBER.get()))
                        fibers += drop.getItem().getCount();
                }
                test.assertTrue(tool.is(Items.STICK) ? fibers >= 145 && fibers <= 235 : fibers == (tool.isEmpty() ? rolls : 0),
                        "unexpected grass fibres " + grass + " " + tool + " " + fibers);
            }
        }
        test.succeed();
    }

    @GameTest(template = "site")
    public static void surfacePatches(GameTestHelper test) {
        var level = test.getLevel();
        var feature = level.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE)
                .get(ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID, "surface_forage"));
        var anchor = test.absolutePos(new BlockPos(12, 9, 12));
        var center = anchor.offset(8 - (anchor.getX() & 15), 0, 8 - (anchor.getZ() & 15));
        var random = RandomSource.create(41078);
        var generator = level.getChunkSource().getGenerator();
        var surface = BlockPos.betweenClosed(center.offset(-4, 0, -4), center.offset(4, 0, 4));
        for (Block floor : List.of(Blocks.GRASS_BLOCK, Blocks.SAND, Blocks.SNOW_BLOCK, Blocks.PACKED_ICE)) {
            for (var pos : surface) {
                level.setBlock(pos.below(2), Blocks.STONE.defaultBlockState(), 2);
                level.setBlock(pos.below(), floor.defaultBlockState(), 2);
            }
            boolean stones = false, branches = false, timber = floor == Blocks.GRASS_BLOCK;
            for (int i = 0; i < 64 && !(stones && branches && timber); i++) {
                for (var pos : surface) level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
                test.assertTrue(feature.place(level, generator, random, center), "patch rejected " + floor);
                test.assertTrue(!feature.place(level, generator, random, center), "replaced an existing deposit");
                for (var pos : surface) {
                    var state = level.getBlockState(pos);
                    stones |= state.is(Materials.LOOSE_STONES.get());
                    branches |= state.is(Materials.DRY_BRANCHES.get());
                    timber |= state.is(floor == Blocks.SAND ? Blocks.ACACIA_LOG : Blocks.SPRUCE_LOG);
                }
            }
            test.assertTrue(stones && branches && timber, "missing surface resource on " + floor);
        }
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void firstAxeAndPick(GameTestHelper test) {
        var p = survivor(test);
        var inventory = p.getInventory();
        var level = test.getLevel();
        var target = new BlockPos(3, 1, 2);
        var absolute = test.absolutePos(target);
        test.setBlock(target.below(), Blocks.SNOW_BLOCK);
        for (var pile : List.of(Materials.LOOSE_STONES, Materials.DRY_BRANCHES,
                Materials.LOOSE_STONES, Materials.DRY_BRANCHES)) {
            test.setBlock(target, pile.get());
            test.assertTrue(p.gameMode.destroyBlock(absolute), "cannot gather by hand");
            for (var entity : level.getEntitiesOfClass(ItemEntity.class, new AABB(absolute).inflate(0.5))) {
                inventory.add(entity.getItem().copy());
                entity.discard();
            }
            inventory.selected = 8;
        }
        var stone = Materials.STONE_BLANK.get();
        var fiber = Materials.PLANT_FIBER.get();
        test.assertTrue(inventory.countItem(stone) == 4 && inventory.countItem(Items.STICK) == 4
                && inventory.countItem(fiber) == 0, "wrong yield from two pairs of deposits");
        test.setBlock(target.below(), Blocks.DIRT);
        for (int i = 0; i < 6; i++) {
            test.setBlock(target, Blocks.SHORT_GRASS);
            test.assertTrue(p.gameMode.destroyBlock(absolute), "cannot gather grass by hand");
            for (var entity : level.getEntitiesOfClass(ItemEntity.class, new AABB(absolute).inflate(0.5))) {
                if (entity.getItem().is(fiber)) inventory.add(entity.getItem().copy());
                entity.discard();
            }
        }
        test.assertTrue(inventory.countItem(fiber) == 6, "short grass did not supply one fibre per harvest");
        var blanks = inventory.getItem(inventory.findSlotMatchingItem(new ItemStack(stone)));
        var sticks = inventory.getItem(inventory.findSlotMatchingItem(new ItemStack(Items.STICK)));
        var fibers = inventory.getItem(inventory.findSlotMatchingItem(new ItemStack(fiber)));
        var table = craft(test, 2, blanks.split(1), sticks.split(1), fibers.split(1), ItemStack.EMPTY);
        test.assertTrue(table.is(Materials.ASSEMBLY_TABLE.get().asItem()), "cannot make 2x2 assembly table");
        test.setBlock(target, Materials.ASSEMBLY_TABLE.get());
        var axe = craft(test, 1, blanks.split(1));
        var pick = craft(test, 2, blanks.split(1), blanks.split(1));
        for (var head : List.of(axe, pick)) {
            test.assertTrue(Equipment.isHead(head), "recipe bypassed assembly");
            inventory.setItem(inventory.selected, head);
            AssemblyInputs.tool(test, target, p);
            test.assertTrue(Equipment.parts(p.getMainHandItem()).size() == 3, "assembly failed");
            inventory.selected--;
        }
        sticks = inventory.getItem(inventory.findSlotMatchingItem(new ItemStack(Items.STICK)));
        fibers = inventory.getItem(inventory.findSlotMatchingItem(new ItemStack(fiber)));
        test.assertTrue(blanks.isEmpty() && sticks.getCount() == 1 && fibers.getCount() == 3,
                "wrong ingredient cost");
        test.assertTrue(inventory.getItem(7).isCorrectToolForDrops(Blocks.IRON_ORE.defaultBlockState()),
                "first pick cannot harvest iron");
        test.assertTrue(craft(test, 2, fibers.split(1), fibers.split(1), fibers.split(1), ItemStack.EMPTY)
                .is(Trauma.BANDAGE.get()), "cannot dress wounds with the remaining fiber");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void specialTimber(GameTestHelper test) {
        var p = survivor(test);
        var pos = new BlockPos(3, 1, 2);
        var at = test.absolutePos(pos);
        var axe = Equipment.create("axe", "stone");
        for (var wood : List.of(Blocks.SPRUCE_LOG, Blocks.ACACIA_LOG, Blocks.STRIPPED_MANGROVE_WOOD,
                Blocks.CHERRY_LOG, Blocks.CRIMSON_STEM, Blocks.STRIPPED_WARPED_HYPHAE,
                Blocks.BAMBOO_BLOCK, Blocks.STRIPPED_BAMBOO_BLOCK)) {
            test.setBlock(pos, wood);
            var broken = axe.copy();
            broken.setDamageValue(broken.getMaxDamage() - 1);
            for (var wrong : List.of(ItemStack.EMPTY, new ItemStack(Items.IRON_AXE), broken)) {
                p.getInventory().setItem(0, wrong);
                test.assertTrue(!p.gameMode.destroyBlock(at), "axe gate bypassed on " + wood);
            }
            p.getInventory().setItem(0, axe);
            test.assertTrue(p.gameMode.destroyBlock(at), "stone axe rejected on " + wood);
            var timber = test.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(at).inflate(.5))
                    .stream().filter(e -> e.getItem().is(wood.asItem())).findFirst().orElseThrow();
            var planks = craft(test, 1, timber.getItem());
            timber.discard();
            test.assertTrue(craft(test, 2, planks, planks, planks, planks).is(Items.CRAFTING_TABLE),
                    "missing table recipe for " + wood);
        }
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void alternativeMaterials(GameTestHelper test) {
        var flint = new ItemStack(Items.FLINT);
        var bamboo = new ItemStack(Items.BAMBOO);
        var thread = new ItemStack(Items.STRING);
        for (Item shaft : List.of(Items.STICK, Items.BONE, Items.BAMBOO)) {
            for (Item binding : List.of(Items.STRING, Items.LEATHER, Materials.PLANT_FIBER.get())) {
                var table = craft(test, 2, flint, new ItemStack(shaft), new ItemStack(binding), ItemStack.EMPTY);
                test.assertTrue(table.is(Materials.ASSEMBLY_TABLE.get().asItem()), "missing alternative table");
            }
        }
        var drill = craft(test, 2, bamboo, bamboo, thread, ItemStack.EMPTY);
        test.assertTrue(craft(test, 2, drill, bamboo, bamboo, thread).is(Items.CAMPFIRE), "bamboo campfire");
        var used = Equipment.parts(Equipment.create("axe", "stone"));
        test.assertTrue(craft(test, 2, flint, used.get(1), thread, ItemStack.EMPTY).isEmpty()
                && craft(test, 2, flint, bamboo, used.get(2), ItemStack.EMPTY).isEmpty()
                && craft(test, 2, bamboo, bamboo, used.get(2), ItemStack.EMPTY).isEmpty(), "consumed fittings");
        bamboo.set(DataComponents.CUSTOM_NAME, Component.literal("keepsake"));
        test.assertTrue(craft(test, 2, drill, bamboo, bamboo, thread).isEmpty(), "consumed named handle");
        for (Item crop : List.of(Items.CACTUS, Items.SUGAR_CANE, Items.KELP)) {
            var fibers = craft(test, 2, new ItemStack(crop), new ItemStack(crop));
            test.assertTrue(fibers.is(Materials.PLANT_FIBER.get()) && fibers.getCount() == 2, "fiber from " + crop);
            var yarn = craft(test, 2, fibers.split(1), fibers.split(1));
            var wool = craft(test, 2, yarn, yarn, yarn, yarn);
            var plank = new ItemStack(Items.SPRUCE_PLANKS);
            test.assertTrue(craft(test, 3, wool, wool, wool, plank, plank, plank).is(Items.WHITE_BED),
                    "bed without sheep from " + crop);
        }
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void equalAlloyYield(GameTestHelper test) {
        var copper = new ItemStack(Items.COPPER_INGOT);
        var steel = Materials.STEEL_INGOT.toStack();
        var bronzeBlend = craft(test, 2, copper, copper, copper, Materials.TIN_INGOT.toStack());
        var iron = new ItemStack(Items.IRON_INGOT);
        var charcoal = new ItemStack(Items.CHARCOAL);
        var shell = test.getLevel().registryAccess().registryOrThrow(Registries.ITEM).getOptional(
                ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID, "rock_shell")).orElseThrow();
        var steelBlend = craft(test, 3, iron, iron, charcoal, iron, iron, charcoal,
                ItemStack.EMPTY, new ItemStack(shell), ItemStack.EMPTY);
        var emberBlend = craft(test, 3, steel, steel, Materials.EMBER_CORE.toStack(), steel, steel,
                Materials.FLAME_GLAND.toStack(), ItemStack.EMPTY, Materials.FROST_FLUX.toStack(), ItemStack.EMPTY);
        test.assertTrue(bronzeBlend.getCount() == 4 && steelBlend.getCount() == 4 && emberBlend.getCount() == 4,
                "alloy inputs and yields diverged");
        smelt(test, bronzeBlend, Materials.BRONZE_INGOT.get());
        smelt(test, steelBlend, Materials.STEEL_INGOT.get());
        smelt(test, emberBlend, Materials.EMBER_STEEL_INGOT.get());
        test.succeed();
    }

    private static void smelt(GameTestHelper test, ItemStack blend, Item expected) {
        var level = test.getLevel();
        var input = new SingleRecipeInput(blend.copyWithCount(1));
        var recipes = level.getRecipeManager();
        var normal = recipes.getRecipeFor(RecipeType.SMELTING, input, level).orElseThrow().value();
        var fast = recipes.getRecipeFor(RecipeType.BLASTING, input, level).orElseThrow().value();
        var ingot = normal.assemble(input, level.registryAccess());
        test.assertTrue(ingot.is(expected) && ingot.getCount() == 1
                && ItemStack.matches(ingot, fast.assemble(input, level.registryAccess())), "different yield for " + blend);
    }
}
