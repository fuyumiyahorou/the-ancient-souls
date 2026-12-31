package dev.theancientsouls;

import dev.theancientsouls.materials.AssemblyInputs;
import dev.theancientsouls.ecology.RockBeast;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.materials.Materials;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class MetalRoutesTests {
    private static final BlockPos AT = new BlockPos(2,1,2);

    private static FakePlayer start(GameTestHelper test) {
        var player = AssemblyInputs.artisan(test,"traveller");
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(test.absolutePos(AT.south()).getBottomCenter());
        player.setItemInHand(InteractionHand.MAIN_HAND,Equipment.create("pickaxe","stone"));
        test.setBlock(AT.below(),Blocks.STONE);
        return player;
    }

    private static ItemStack smelt(GameTestHelper test, ItemStack raw) {
        var world = test.getLevel();
        var input = new SingleRecipeInput(raw);
        return world.getRecipeManager().getRecipeFor(RecipeType.SMELTING,input,world).orElseThrow(()->new IllegalStateException("Missing smelting recipe for "+raw))
                .value().assemble(input,world.registryAccess());
    }

    private static void assemble(GameTestHelper test, FakePlayer player, ItemStack one, ItemStack two, String kind) {
        var world = test.getLevel();
        var ingredients = CraftingInput.of(1,2,List.of(one,two));
        var blade = world.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,ingredients,world).orElseThrow(()->new IllegalStateException("Missing blade recipe for "+one+" and "+two))
                .value().assemble(ingredients,world.registryAccess());
        var expected = Equipment.parts(Equipment.create("sword",kind)).getFirst();
        test.assertTrue(ItemStack.matches(blade,expected),"wrong blade " + blade);
        test.setBlock(AT,Materials.ASSEMBLY_TABLE.get());
        // The menu transfers the live stack by splitting it. Keep the recipe output for comparison.
        player.setItemInHand(InteractionHand.MAIN_HAND,blade.copy());
        player.getInventory().add(new ItemStack(Items.STICK));
        player.getInventory().add(Materials.PLANT_FIBER.toStack());
        var menu=AssemblyInputs.open(test,AT,player);
        AssemblyInputs.shift(player,0,1,2);
        test.assertTrue(ItemStack.matches(menu.stationInputs().getItem(0),blade)
                && menu.stationInputs().getItem(1).is(Items.STICK) && menu.stationInputs().getItem(2).isEmpty()
                && menu.stationInputs().getItem(3).is(Materials.PLANT_FIBER.get())
                && !menu.clickMenuButton(player,menu.confirmationRequest()),"accepted sword without guard");
        player.closeContainer();
        test.assertTrue(ItemStack.matches(player.getMainHandItem(),blade) && player.getInventory().countItem(Items.STICK)==1
                && player.getInventory().countItem(Materials.PLANT_FIBER.get())==1
                && player.getInventory().countItem(blade.getItem())==1 && menu.stationInputs().isEmpty(),
                "incomplete sword did not refund exactly one of each deposited part");
        var fittings = CraftingInput.of(2,1,List.of(Materials.STONE_BLANK.toStack(),new ItemStack(Items.STRING)));
        var guard = world.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,fittings,world)
                .orElseThrow(()->new IllegalStateException("Missing stone guard recipe"))
                .value().assemble(fittings,world.registryAccess());
        test.assertTrue(ItemStack.matches(guard, Equipment.guard("stone")), "wrong sword guard recipe");
        player.getInventory().add(guard);
        menu=AssemblyInputs.open(test,AT,player);
        AssemblyInputs.shift(player,0,1,3,2);
        int request=menu.confirmationRequest();
        test.assertTrue(menu.clickMenuButton(player,request) && !menu.clickMenuButton(player,request)
                && menu.stationInputs().isEmpty(), "complete sword refused or duplicated");
        player.closeContainer();
        var sword = player.getMainHandItem();
        test.assertTrue(Equipment.isEquipment(sword) && Equipment.parts(sword).size()==4
                && Equipment.parts(sword).getFirst().is(expected.getItem()) && Equipment.isGuard(Equipment.parts(sword).get(3))
                && Equipment.skillGap(player,sword) > 0 && player.getInventory().countItem(Items.STICK)==0
                && player.getInventory().countItem(Materials.PLANT_FIBER.get())==0
                && player.getInventory().countItem(blade.getItem())==0
                && player.getInventory().countItem(Equipment.guard("stone").getItem())==0
                && player.getInventory().countItem(sword.getItem())==1, "could not use a metal weapon from " + kind);
        test.succeed();
    }

    private static void collect(GameTestHelper test, Item material, ItemStack stack) {
        var area = new AABB(test.absolutePos(AT)).inflate(1);
        for (var drop : test.getLevel().getEntitiesOfClass(ItemEntity.class,area,e -> e.getItem().is(material))) {
            stack.grow(drop.getItem().getCount());
            drop.discard();
        }
    }

    @GameTest(template="empty")
    public static void minedIron(GameTestHelper test) {
        var player = start(test);
        var raw = new ItemStack(Items.RAW_IRON,0);
        for (int i=0; i<2; i++) {
            test.setBlock(AT,Blocks.IRON_ORE);
            test.assertTrue(player.gameMode.destroyBlock(test.absolutePos(AT)),"could not mine");
            collect(test,Items.RAW_IRON,raw);
        }
        test.assertTrue(raw.getCount()>=2,"missing raw ore");
        assemble(test,player,smelt(test,raw.split(1)),smelt(test,raw.split(1)),"iron");
    }

    @GameTest(template="empty")
    public static void huntedCopper(GameTestHelper test) {
        var player = start(test);
        var world = test.getLevel();
        var shell = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID,"rock_shell"));
        var stock = new ItemStack(shell,0);
        for (int i=0; i<2 && stock.getCount()<2; ++i) {
            var beast = RockBeast.TYPE.get().create(world);
            beast.setPos(test.absolutePos(AT).getBottomCenter());
            world.addFreshEntity(beast);
            beast.hurt(world.damageSources().playerAttack(player),100);
            collect(test,shell,stock);
        }
        test.assertTrue(stock.getCount()>=2,"missing scutes");
        assemble(test,player,smelt(test,stock.split(1)),smelt(test,stock.split(1)),"copper");
    }

    private static ItemStack loot(GameTestHelper test, String chest, Item wanted) {
        var at = test.absolutePos(AT.east());
        test.setBlock(AT.east(),Blocks.BARREL);
        var barrel = (BarrelBlockEntity)test.getLevel().getBlockEntity(at);
        barrel.setLootTable(ResourceKey.create(Registries.LOOT_TABLE,
                ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID,"chests/"+chest)),77113L);
        for (int i=0; i<barrel.getContainerSize(); ++i) {
            if (barrel.getItem(i).is(wanted)) {
                var got = barrel.removeItem(i,1);
                barrel.clearContent();
                test.setBlock(AT.east(),Blocks.AIR);
                return got;
            }
        }
        throw new IllegalStateException("No guaranteed " + wanted + " in " + chest);
    }

    @GameTest(template="empty")
    public static void recoveredFrostIron(GameTestHelper test) {
        var player = start(test);
        var raw = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID,"raw_frost_iron"));
        var flux = smelt(test,loot(test,"snow_tomb",raw));
        var recovered = loot(test,"tomb_ossuary",Materials.FROST_FLUX.get());
        test.assertTrue(ItemStack.matches(flux,recovered),"recovered and refined flux differ");
        var steel = Materials.STEEL_INGOT;
        var grid = CraftingInput.of(3,3,List.of(steel.toStack(),flux,steel.toStack(),new ItemStack(Items.SNOWBALL),
                ItemStack.EMPTY,Materials.FROST_MARROW.toStack(),steel.toStack(),ItemStack.EMPTY,steel.toStack()));
        var world = test.getLevel();
        var blend = world.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,grid,world).orElseThrow(()->new IllegalStateException("Missing alloy recipe for "+grid.items()))
                .value().assemble(grid,world.registryAccess());
        test.assertTrue(blend.is(Materials.FROST_IRON_BLEND.get()) && blend.getCount()==4,"missing frost iron blend");
        var first = smelt(test,blend.split(1));
        var second = smelt(test,blend.split(1));
        test.assertTrue(first.is(Materials.FROST_IRON_INGOT.get()) && ItemStack.matches(first,second)
                && blend.getCount()==2,"white steel output");
        assemble(test,player,first,second,"frost_iron");
    }
}
