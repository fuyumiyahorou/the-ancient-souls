package dev.theancientsouls.materials;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.equipment.GearPolicy;
import dev.theancientsouls.trauma.Trauma;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Saddleable;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierCraftTests {
    private static ItemStack craft(GameTestHelper test, int width, ItemStack... stacks) {
        var level = test.getLevel();
        var input = CraftingInput.of(width, stacks.length / width, List.of(stacks));
        return level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level)
            .map(r -> r.value().assemble(input, level.registryAccess())).orElse(ItemStack.EMPTY);
    }

    @GameTest(template = "empty")
    public static void relightDryHearth(GameTestHelper test) {
        var level = test.getLevel();
        var player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "tas-fire"));
        player.setGameMode(GameType.SURVIVAL);
        var pos = test.absolutePos(new BlockPos(1, 1, 1));
        var hit = new BlockHitResult(pos.getCenter(), Direction.UP, pos, false);
        var item = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID, "fire_drill"));
        for (var fire : List.of(Blocks.CAMPFIRE, Blocks.SOUL_CAMPFIRE)) {
            var stack = new ItemStack(item, 2);
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            var use = new UseOnContext(player, InteractionHand.MAIN_HAND, hit);
            var dry = fire.defaultBlockState().setValue(CampfireBlock.LIT, false)
                    .setValue(CampfireBlock.FACING, Direction.WEST);
            level.setBlock(pos, dry.setValue(CampfireBlock.WATERLOGGED, true), Block.UPDATE_CLIENTS);
            test.assertTrue(!item.useOn(use).consumesAction() && stack.getCount() == 2, "wet hearth consumed drill");
            level.setBlock(pos, dry, Block.UPDATE_CLIENTS);
            test.assertTrue(item.useOn(use).consumesAction() && stack.getCount() == 1
                    && level.getBlockState(pos) == dry.setValue(CampfireBlock.LIT, true), "could not relight " + fire);
            test.assertTrue(!item.useOn(use).consumesAction() && stack.getCount() == 1, "charged twice");
        }
        test.succeed();
    }

    private static ItemStack device(GameTestHelper test, ItemStack core, Item product) {
        var gap = ItemStack.EMPTY;
        if (product == Items.DISPENSER) {
            var c = new ItemStack(Items.COBBLESTONE);
            return craft(test, 3, c,c,c, c,core,c, c,new ItemStack(Items.REDSTONE),c);
        }
        var bait = product == Items.CARROT_ON_A_STICK ? Items.CARROT : Items.WARPED_FUNGUS;
        return craft(test, 2, core, gap, gap, new ItemStack(bait));
    }

    private static void gather(GameTestHelper test, FakePlayer player, Block block, int count) {
        var pos = new BlockPos(3, 1, 2);
        var at = test.absolutePos(pos);
        for (int i = 0; i < count; i++) {
            test.setBlock(pos, block);
            test.assertTrue(player.gameMode.destroyBlock(at), "cannot gather " + block);
            for (var drop : test.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(at).inflate(.5))) {
                test.assertTrue(player.getInventory().add(drop.getItem().copy()), "overflow gathering " + block);
                drop.discard();
            }
        }
    }

    private static ItemStack stock(FakePlayer player, Item item) {
        var inventory = player.getInventory();
        int slot = inventory.findSlotMatchingItem(new ItemStack(item));
        if (slot < 0) throw new IllegalStateException("missing resource " + item);
        return inventory.getItem(slot);
    }

    @GameTest(template = "empty", batch = "frontier_craft")
    public static void dryCampWithoutSheep(GameTestHelper test) {
        var player = AssemblyInputs.artisan(test, "drycamp");
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(test.absolutePos(new BlockPos(2, 1, 2)).getCenter());
        test.setBlock(3, 0, 2, Blocks.SAND);
        var inventory = player.getInventory();
        inventory.selected = 8;
        gather(test, player, Materials.DRY_BRANCHES.get(), 11);
        test.assertTrue(inventory.countItem(Items.STICK) == 22 && inventory.countItem(Materials.PLANT_FIBER.get()) == 0,
                "dry branches should only yield sticks");
        gather(test, player, Blocks.DEAD_BUSH, 33);
        int sticksBefore = inventory.countItem(Items.STICK);
        gather(test, player, Materials.LOOSE_STONES.get(), 2);
        var sticks = stock(player, Items.STICK);
        var fiber = stock(player, Materials.PLANT_FIBER.get());
        var stone = stock(player, Materials.STONE_BLANK.get());
        var table = craft(test, 2, stone.split(1), sticks.split(1), fiber.split(1), ItemStack.EMPTY);
        test.assertTrue(table.is(Materials.ASSEMBLY_TABLE.asItem()), "no assembly table");
        var bench = new BlockPos(2, 1, 3);
        test.setBlock(bench, Materials.ASSEMBLY_TABLE.get());
        inventory.setItem(8, craft(test, 1, stone.split(1)));
        AssemblyInputs.tool(test, bench, player);
        test.assertTrue(Equipment.isEquipment(player.getMainHandItem()), "axe assembly");
        gather(test, player, Blocks.ACACIA_LOG, 2);
        var logs = stock(player, Items.ACACIA_LOG);
        var boards = craft(test, 1, logs.split(1));
        test.assertTrue(craft(test, 2, boards.split(1), boards.split(1), boards.split(1), boards.split(1))
            .is(Items.CRAFTING_TABLE), "no crafting table");
        inventory.selected = 7;
        inventory.setItem(7, craft(test, 2, stone.split(1), stone.split(1)));
        AssemblyInputs.tool(test, bench, player);
        sticks = stock(player, Items.STICK);
        fiber = stock(player, Materials.PLANT_FIBER.get());
        test.assertTrue(player.getMainHandItem().isCorrectToolForDrops(Blocks.IRON_ORE.defaultBlockState()), "no pick");
        var drill = craft(test, 2, sticks.split(1), sticks.split(1), fiber.split(1), ItemStack.EMPTY);
        test.assertTrue(craft(test, 2, drill, sticks.split(1), sticks.split(1), fiber.split(1))
            .is(Items.CAMPFIRE), "no fuel-free start");
        test.assertTrue(craft(test, 2, fiber.split(1), fiber.split(1), fiber.split(1), ItemStack.EMPTY)
            .is(Trauma.BANDAGE.get()), "no first aid");
        var wool = new ItemStack[3];
        for (int i = 0; i < wool.length; i++) {
            var yarn = new ItemStack[4];
            for (int j = 0; j < yarn.length; j++) yarn[j] = craft(test, 2, fiber.split(1), fiber.split(1));
            wool[i] = craft(test, 2, yarn);
        }
        boards = craft(test, 1, logs.split(1));
        test.assertTrue(craft(test, 3, wool[0], wool[1], wool[2], boards.split(1), boards.split(1), boards.split(1))
            .is(Items.WHITE_BED), "no bed from local fiber");
        test.assertTrue(fiber.getCount() == 1 && inventory.countItem(Items.STICK) == sticksBefore - 7 && boards.getCount() == 1
            && logs.isEmpty() && stone.isEmpty(), "dry camp cost changed");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "frontier_craft")
    public static void plainDeviceCores(GameTestHelper test) {
        var stick = new ItemStack(Items.STICK);
        var thread = new ItemStack(Items.STRING);
        var gap = ItemStack.EMPTY;
        var rod = craft(test, 3, gap,gap,stick, gap,stick,thread, stick,gap,thread);
        var bow = craft(test, 3, gap,stick,thread, stick,gap,thread, gap,stick,thread);
        for (var product : List.of(Items.DISPENSER, Items.CARROT_ON_A_STICK, Items.WARPED_FUNGUS_ON_A_STICK)) {
            var core = product == Items.DISPENSER ? bow : rod;
            test.assertTrue(Fittings.isCore(core) && device(test, core, product).is(product),
                "no usable core recipe for " + product);
            var named = core.copy();
            named.set(DataComponents.CUSTOM_NAME, Component.literal("Keep"));
            var worn = core.copy();
            worn.setDamageValue(1);
            var fitted = Fittings.assemble(List.of(core.copy(), stick.copy(), thread.copy()));
            var legacy = new ItemStack(product == Items.DISPENSER ? Items.BOW : Items.FISHING_ROD);
            for (var invalid : List.of(worn, named, fitted, legacy))
                test.assertTrue(!invalid.isEmpty() && device(test, invalid, product).isEmpty(),
                    "consumed reserved component or weapon in " + product + " " + invalid);
        }
        for (var holder : test.getLevel().getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING)) {
            if (!holder.id().getNamespace().equals("minecraft")) continue;
            for (var ingredient : holder.value().getIngredients()) {
                var variants = ingredient.getItems();
                if (variants.length == 0) continue;
                test.assertTrue(java.util.Arrays.stream(variants).anyMatch(i -> !GearPolicy.disabled(i)),
                    "crafting requires disabled equipment " + holder.id());
            }
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "frontier_craft")
    public static void spentLureReturnsCore(GameTestHelper test) {
        for (var product : List.of(Items.CARROT_ON_A_STICK, Items.WARPED_FUNGUS_ON_A_STICK)) {
            var rider = test.makeMockPlayer(GameType.SURVIVAL);
            var lure = device(test, Fittings.core("fishing_rod"), product);
            test.assertTrue(lure.is(product), "missing riding lure");
            lure.setDamageValue(lure.getMaxDamage() - 1);
            rider.setItemInHand(InteractionHand.MAIN_HAND, lure);
            var mount = product == Items.CARROT_ON_A_STICK
                ? test.spawn(EntityType.PIG, 2, 1, 2) : test.spawn(EntityType.STRIDER, 2, 1, 2);
            ((Saddleable)mount).equipSaddle(new ItemStack(Items.SADDLE), null);
            test.assertTrue(rider.startRiding(mount, true) && rider.getControlledVehicle() == mount,
                "could not control mount");
            var result = lure.use(test.getLevel(), rider, InteractionHand.MAIN_HAND);
            test.assertTrue(result.getResult().consumesAction() && lure.isEmpty()
                && ItemStack.matches(result.getObject(), Fittings.core("fishing_rod"))
                && device(test, result.getObject(), product).is(product), "spent lure yielded a disabled rod");
            rider.stopRiding();
            mount.discard();
        }
        test.succeed();
    }

    /** Spend actual plank counts. Bamboo needs two blocks for a table and four for a table and bed. */
    @GameTest(template = "empty", batch = "frontier_craft")
    public static void allTimberFamilies(GameTestHelper test) {
        var player = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "timber"));
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(test.absolutePos(new BlockPos(2, 1, 2)).getCenter());
        var target = new BlockPos(3, 1, 2);
        var at = test.absolutePos(target);
        for (String family : List.of("oak","spruce","birch","jungle","acacia","dark_oak","mangrove","cherry",
                "crimson","warped","bamboo")) {
            var forms = switch (family) {
                case "bamboo" -> List.of("block");
                case "crimson", "warped" -> List.of("stem", "hyphae");
                default -> List.of("log", "wood");
            };
            for (String form : forms) for (String prefix : List.of("", "stripped_")) {
                var log = BuiltInRegistries.BLOCK.get(ResourceLocation.withDefaultNamespace(prefix + family + "_" + form));
                var plank = BuiltInRegistries.ITEM.get(ResourceLocation.withDefaultNamespace(family + "_planks"));
                var axe = Equipment.create("axe", "stone");
                int yield = family.equals("bamboo") ? 2 : 4;
                var boards = new ItemStack(plank, 0);
                test.setBlock(target, log);
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                test.assertTrue(!player.gameMode.destroyBlock(at), "empty hand felled " + log);
                player.setItemInHand(InteractionHand.MAIN_HAND, axe);
                for (int i = 0; i < 8 / yield; i++) {
                    test.setBlock(target, log);
                    test.assertTrue(player.gameMode.destroyBlock(at), "starter axe rejected " + log);
                    var timber = test.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(at).inflate(.5))
                        .stream().filter(e -> e.getItem().is(log.asItem())).findFirst().orElseThrow();
                    var batch = craft(test, 1, timber.getItem());
                    timber.discard();
                    test.assertTrue(batch.is(plank) && batch.getCount() == yield, "wrong plank count " + log);
                    boards.grow(batch.getCount());
                }
                test.assertTrue(craft(test, 2, boards.split(1), boards.split(1), boards.split(1), boards.split(1))
                    .is(Items.CRAFTING_TABLE), "cannot build workbench " + log);
                var wool = new ItemStack(Items.WHITE_WOOL, 3);
                test.assertTrue(craft(test, 3, wool.split(1), wool.split(1), wool.split(1),
                    boards.split(1), boards.split(1), boards.split(1)).is(Items.WHITE_BED)
                    && boards.getCount() == 1, "cannot build bed " + log);
            }
        }
        test.succeed();
    }
}
