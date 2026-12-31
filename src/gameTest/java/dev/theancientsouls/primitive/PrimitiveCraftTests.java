package dev.theancientsouls.primitive;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.materials.Materials;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static net.minecraft.world.InteractionHand.MAIN_HAND;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class PrimitiveCraftTests {
    private static Item item(String name) {
        return BuiltInRegistries.ITEM.getOptional(ResourceLocation.fromNamespaceAndPath(MOD_ID, name)).orElseThrow();
    }

    private static FakePlayer player(GameTestHelper test, BlockPos pos) {
        var player = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "tas-potter"));
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(pos.south(2).getBottomCenter());
        player.setShiftKeyDown(true);
        return player;
    }

    private static boolean click(FakePlayer player, BlockPos pos, Direction side) {
        var hit = new BlockHitResult(pos.getCenter(), side, pos, false);
        return player.gameMode.useItemOn(player, player.serverLevel(), player.getMainHandItem(), MAIN_HAND, hit).consumesAction();
    }

    private static void advance(FakePlayer player, int ticks) {
        for (int i = 0; i < ticks; i++) {
            player.tickCount++;
            PrimitiveCraft.tick(new PlayerTickEvent.Post(player));
        }
    }

    @GameTest(template = "site", batch = "primitive_craft")
    public static void stoneworkKeepsHandAndInventoryBalanced(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(8, 4, 8));
        level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
        var p = player(test, pos);
        var blanks = new ItemStack(Materials.STONE_BLANK.get(), 3);
        p.setItemInHand(MAIN_HAND, blanks);
        test.assertTrue(click(p, pos, Direction.UP), "no axe attempt");
        advance(p, 19);
        p.setShiftKeyDown(false);
        advance(p, 1);
        test.assertTrue(blanks.getCount() == 3 && p.getInventory().countItem(PrimitiveCraft.ROUGH_AXE.get()) == 0,
                "interrupted knapping consumed stone");
        p.setShiftKeyDown(true);
        for (int i = 1; i < 36; i++) p.getInventory().setItem(i, new ItemStack(Items.STONE, 64));
        click(p, pos, Direction.UP);
        advance(p, 20);
        test.assertTrue(blanks.getCount() == 3, "full pack charged for a missing edge");
        p.getInventory().setItem(1, ItemStack.EMPTY);
        click(p, pos, Direction.UP);
        advance(p, 8);
        click(p, pos, Direction.UP);
        advance(p, 12);
        test.assertTrue(blanks.getCount() == 2 && p.getInventory().countItem(PrimitiveCraft.ROUGH_AXE.get()) == 1,
                "repeat restarted or duplicated axe");
        click(p, pos, Direction.NORTH);
        advance(p, 30);
        test.assertTrue(p.getMainHandItem().is(PrimitiveCraft.ROUGH_PICK.get()), "two stones did not form a pick blank");
        click(p, pos, Direction.UP);
        advance(p, 40);
        var pick = p.getMainHandItem();
        test.assertTrue(pick.is(item("stone_pickaxe_head")) && Equipment.isHead(pick), "pick is not a real part");
        p.setItemInHand(MAIN_HAND, p.getInventory().removeItemNoUpdate(1));
        click(p, pos, Direction.UP);
        advance(p, 40);
        test.assertTrue(p.getMainHandItem().is(item("stone_axe_head")), "wrong axe part");
        test.succeed();
    }

    @GameTest(template = "site", batch = "primitive_craft")
    public static void grindingReservesBothProducts(GameTestHelper test) {
        var pos = test.absolutePos(new BlockPos(8, 4, 8));
        test.getLevel().setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
        var p = player(test, pos);
        var inv = p.getInventory();
        for (int i=1;i<36;i++) inv.setItem(i,new ItemStack(Items.STONE,64));
        p.setItemInHand(MAIN_HAND,PrimitiveCraft.ROUGH_PICK.toStack());
        p.setItemInHand(InteractionHand.OFF_HAND,Materials.PLANT_FIBER.toStack());
        test.assertTrue(click(p,pos,Direction.UP),"grind not started");
        advance(p,39);
        test.assertTrue(p.getMainHandItem().is(PrimitiveCraft.ROUGH_PICK.get())
                && p.getOffhandItem().is(Materials.PLANT_FIBER.get()),"charged before completion");
        advance(p,1);
        test.assertTrue(p.getMainHandItem().is(item("stone_pickaxe_head"))
                && p.getOffhandItem().is(Equipment.FIELD_PATCH.get()),"last pair did not fit both hands");
        p.setItemInHand(MAIN_HAND,new ItemStack(PrimitiveCraft.ROUGH_AXE.get(),2));
        p.setItemInHand(InteractionHand.OFF_HAND,new ItemStack(Materials.PLANT_FIBER.get(),2));
        inv.setItem(1,ItemStack.EMPTY);
        test.assertTrue(click(p,pos,Direction.UP),"missing axe attempt");
        advance(p,40);
        test.assertTrue(p.getMainHandItem().getCount()==2 && p.getOffhandItem().getCount()==2
                && inv.getItem(1).isEmpty() && inv.countItem(Equipment.FIELD_PATCH.get())==0,
                "one free slot spent two ingredients or minted a product");
        inv.setItem(2,new ItemStack(Equipment.FIELD_PATCH.get(),3));
        test.assertTrue(click(p,pos,Direction.UP),"no merge attempt");
        advance(p,40);
        advance(p,1);
        test.assertTrue(p.getMainHandItem().getCount()==1 && p.getOffhandItem().getCount()==1
                && inv.getItem(1).is(item("stone_axe_head")) && inv.getItem(2).getCount()==4,
                "both products must commit once");
        test.succeed();
    }

    @GameTest(template = "site", batch = "primitive_craft")
    public static void grindingRejectsSwitchedFiber(GameTestHelper test) {
        var pos=test.absolutePos(new BlockPos(8,4,8));
        test.getLevel().setBlockAndUpdate(pos,Blocks.COBBLESTONE.defaultBlockState());
        var p=player(test,pos);
        var fiber=Materials.PLANT_FIBER.toStack();
        p.setItemInHand(MAIN_HAND,PrimitiveCraft.ROUGH_AXE.toStack());
        p.setItemInHand(InteractionHand.OFF_HAND,fiber);
        test.assertTrue(click(p,pos,Direction.UP),"no grind attempt");
        advance(p,39);
        p.setItemInHand(InteractionHand.OFF_HAND,fiber.copy());
        advance(p,1);
        test.assertTrue(p.getMainHandItem().is(PrimitiveCraft.ROUGH_AXE.get())
                && p.getOffhandItem().is(Materials.PLANT_FIBER.get())
                && p.getInventory().countItem(Equipment.FIELD_PATCH.get())==0,"offhand swap did not cancel");
        p.getOffhandItem().set(DataComponents.CUSTOM_NAME,Component.literal("Keep me"));
        test.assertTrue(click(p,pos,Direction.UP),"ordinary grind blocked");
        advance(p,40);
        test.assertTrue(p.getMainHandItem().is(item("stone_axe_head"))
                && p.getOffhandItem().has(DataComponents.CUSTOM_NAME)
                && p.getInventory().countItem(Equipment.FIELD_PATCH.get())==0,"consumed decorated fiber");
        p.setGameMode(GameType.CREATIVE);
        p.setItemInHand(MAIN_HAND,PrimitiveCraft.ROUGH_PICK.toStack());
        p.setItemInHand(InteractionHand.OFF_HAND,fiber);
        test.assertTrue(click(p,pos,Direction.UP),"creative grind blocked");
        advance(p,40);
        test.assertTrue(p.getOffhandItem().is(Materials.PLANT_FIBER.get())
                && p.getInventory().countItem(Equipment.FIELD_PATCH.get())==0,"creative generated byproduct");
        test.succeed();
    }

    private static int harvest(GameTestHelper test, FakePlayer p, BlockPos pos, boolean tall, boolean top) {
        var level=test.getLevel();
        level.setBlockAndUpdate(pos.below(),Blocks.DIRT.defaultBlockState());
        if (tall) DoublePlantBlock.placeAt(level,Blocks.TALL_GRASS.defaultBlockState(),pos,3);
        else level.setBlockAndUpdate(pos,Blocks.SHORT_GRASS.defaultBlockState());
        test.assertTrue(p.gameMode.destroyBlock(top?pos.above():pos),"could not cut grass");
        int count=0;
        for (var drop:level.getEntitiesOfClass(ItemEntity.class,new AABB(pos).inflate(2))) {
            if (drop.getItem().is(Materials.PLANT_FIBER.get())) count+=drop.getItem().getCount();
            drop.discard();
        }
        return count;
    }

    @GameTest(template = "site", batch = "primitive_craft")
    public static void daggerHarvestsWholePlantOnce(GameTestHelper test) {
        var pos=test.absolutePos(new BlockPos(8,4,8));
        var p=player(test,pos);
        test.assertTrue(harvest(test,p,pos,false,false)==1,"hand gathering lost");
        var dagger=Equipment.create("dagger","stone");
        p.setItemInHand(MAIN_HAND,dagger);
        for (int i=0;i<3;i++) {
            int count=harvest(test,p,pos,i>0,i==2);
            test.assertTrue(count==2 && dagger.getDamageValue()==i+1,
                    "plant "+i+" produced "+count+" fiber at wear "+dagger.getDamageValue());
        }
        var silk=test.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolderOrThrow(Enchantments.SILK_TOUCH);
        dagger.enchant(silk,1);
        test.assertTrue(dagger.getEnchantmentLevel(silk)==1 && harvest(test,p,pos,false,false)==0
                && dagger.getDamageValue()==3,"silk touch harvested fiber or wore dagger");
        p.setItemInHand(MAIN_HAND,new ItemStack(Items.SHEARS));
        test.assertTrue(harvest(test,p,pos,false,false)==0,"shears harvested fiber");
        var fresh=Equipment.create("dagger","stone");
        p.setItemInHand(MAIN_HAND,fresh);
        p.setGameMode(GameType.CREATIVE);
        test.assertTrue(harvest(test,p,pos,false,false)==0 && fresh.getDamageValue()==0,"creative received fiber");
        test.succeed();
    }

    @GameTest(template = "site", batch = "primitive_craft")
    public static void interruptedPitFiringPreservesPotAndCampfire(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(8, 4, 8));
        var p = player(test, pos);
        level.setBlockAndUpdate(pos.below(), Blocks.DIRT.defaultBlockState());
        var lit = Blocks.CAMPFIRE.defaultBlockState();
        level.setBlockAndUpdate(pos, lit);
        var hearth = (CampfireBlockEntity) level.getBlockEntity(pos);
        hearth.getItems().set(0, new ItemStack(Items.BEEF));
        p.setItemInHand(MAIN_HAND, new ItemStack(item("clay_flask")));
        test.assertTrue(click(p, pos, Direction.UP), "drying not started");
        advance(p, 40);
        test.assertTrue(p.getMainHandItem().is(PrimitiveCraft.DRY_FLASK.get()), "clay did not dry");
        test.assertTrue(!click(p, pos, Direction.UP), "open fire counted as a pit");
        for (var side : Direction.Plane.HORIZONTAL) level.setBlockAndUpdate(pos.relative(side), Blocks.STONE.defaultBlockState());
        test.assertTrue(click(p, pos, Direction.UP), "pit failed to start");
        advance(p, 79);
        level.setBlockAndUpdate(pos, lit.setValue(CampfireBlock.LIT, false));
        advance(p, 1);
        test.assertTrue(p.getMainHandItem().is(PrimitiveCraft.DRY_FLASK.get()), "dead kiln charged materials");
        level.setBlockAndUpdate(pos, lit);
        click(p, pos, Direction.UP);
        advance(p, 81);
        test.assertTrue(p.getMainHandItem().is(item("flask")) && p.getInventory().countItem(item("flask")) == 1
                && p.getInventory().countItem(PrimitiveCraft.DRY_FLASK.get()) == 0
                && level.getBlockEntity(pos) == hearth && hearth.getItems().get(0).is(Items.BEEF),
                "kiln duplicated the pot or changed the campfire inventory");
        test.succeed();
    }

    @GameTest(template = "site", batch = "primitive_craft")
    public static void strippedLogToBinding(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(8, 4, 8));
        var p = player(test, pos);
        p.setItemInHand(MAIN_HAND, Equipment.create("axe", "iron"));
        for (var log : List.of(pos, pos.east())) {
            level.setBlockAndUpdate(log, Blocks.OAK_LOG.defaultBlockState());
            test.assertTrue(click(p, log, Direction.UP) && !click(p, log, Direction.UP), "stripping repeated");
        }
        PrimitiveCraft.commitBark(level);
        PrimitiveCraft.commitBark(level);
        int count = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2))
                .stream().map(ItemEntity::getItem).filter(s -> s.is(PrimitiveCraft.BARK.get())).mapToInt(ItemStack::getCount).sum();
        test.assertTrue(count == 2, "expected two bark strips, got " + count);
        var input = CraftingInput.of(2, 1, List.of(PrimitiveCraft.BARK.toStack(), PrimitiveCraft.BARK.toStack()));
        var cord = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level).orElseThrow()
                .value().assemble(input, level.registryAccess());
        test.assertTrue(cord.is(PrimitiveCraft.BARK_CORD.get()) && cord.getCount() == 1 && Equipment.isBinding(cord),
                "missing bark binding");
        var single = CraftingInput.of(1, 1, List.of(cord));
        test.assertTrue(level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, single, level).orElseThrow()
                .value().assemble(single, level.registryAccess()).is(Items.STRING), "could not unravel cord");
        test.succeed();
    }
}
