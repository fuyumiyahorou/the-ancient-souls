package dev.theancientsouls.primitive;

import dev.theancientsouls.expedition.Visitor;
import dev.theancientsouls.materials.Materials;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class FirstLightTests {
    private static void gather(GameTestHelper t, ServerPlayer p, BlockPos pos) {
        t.assertTrue(p.getMainHandItem().isEmpty() && p.gameMode.destroyBlock(pos), "cannot harvest by hand");
        for (var drop : p.serverLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(.5))) {
            t.assertTrue(p.getInventory().add(drop.getItem().copy()), "unexpected pickup overflow");
            drop.discard();
        }
    }

    // Move real harvested ingredients into the player's 2x2 grid and take the result once.
    private static ItemStack craft(GameTestHelper t, ServerPlayer p, Item result, Item... ingredients) {
        var menu = p.inventoryMenu;
        var grid = menu.getCraftSlots();
        var inventory = p.getInventory();
        t.assertTrue(grid.isEmpty() && menu.getCarried().isEmpty(), "crafting residue");
        for (int i = 0; i < ingredients.length; i++) {
            var item = ingredients[i];
            if (item == Items.AIR) continue;
            int source = inventory.findSlotMatchingItem(item.getDefaultInstance());
            t.assertTrue(source >= 0, "missing harvested ingredient " + item);
            grid.setItem(i, inventory.removeItem(source, 1));
        }
        menu.clicked(0, 0, ClickType.PICKUP, p);
        var output = menu.getCarried();
        t.assertTrue(output.is(result) && grid.isEmpty(), "unexpected result or unconsumed ingredients for " + result);
        menu.setCarried(ItemStack.EMPTY);
        return output;
    }

    private static void place(GameTestHelper t, ServerPlayer p, BlockPos target, ItemStack light) {
        p.setItemInHand(InteractionHand.MAIN_HAND, light);
        var floor = target.below();
        var hit = new BlockHitResult(Vec3.atBottomCenterOf(target), Direction.UP, floor, false);
        t.assertTrue(p.gameMode.useItemOn(p, p.serverLevel(), light, InteractionHand.MAIN_HAND, hit).consumesAction(),
                "cannot place light");
    }

    @GameTest(template="empty", batch="first_light")
    public static void bareHandsToEightTorches(GameTestHelper t) {
        try (var visitor = new Visitor(t.getLevel(), "FirstLight")) {
            var p = visitor.p;
            var inv = p.getInventory();
            inv.selected = 8;
            var at = t.absolutePos(new BlockPos(2, 1, 2));
            var world = t.getLevel();
            p.moveTo(at.getX() + .5, at.getY(), at.getZ() + 2.5, 180, 0);
            world.setBlockAndUpdate(at.below(), Blocks.DIRT.defaultBlockState());
            for (int i = 0; i < 5; i++) {
                var block = i < 3 ? Materials.DRY_BRANCHES.get() : Blocks.SHORT_GRASS;
                world.setBlockAndUpdate(at, block.defaultBlockState());
                gather(t, p, at);
            }
            var fiber = Materials.PLANT_FIBER.get();
            int sticks = inv.countItem(Items.STICK);
            t.assertTrue(sticks >= 6 && inv.countItem(fiber) == 2 && inv.countItem(Items.COAL) == 0
                    && inv.countItem(Items.CHARCOAL) == 0, "unexpected starting resources");
            var drill = BuiltInRegistries.ITEM.getOptional(ResourceLocation.fromNamespaceAndPath(MOD_ID, "fire_drill"))
                    .orElseThrow();
            t.assertTrue(inv.add(craft(t, p, drill, Items.STICK, Items.STICK, fiber)), "drill pickup failed");
            var fire = craft(t, p, Items.CAMPFIRE, drill, fiber, Items.STICK, Items.STICK);
            place(t, p, at, fire);
            var state = world.getBlockState(at);
            t.assertTrue(state.is(Blocks.CAMPFIRE) && CampfireBlock.isLitCampfire(state)
                    && state.getLightEmission(world, at) == 15, "campfire did not light the shelter");
            gather(t, p, at);
            t.assertTrue(inv.countItem(Items.CHARCOAL) == 2 && inv.countItem(Items.CAMPFIRE) == 0,
                    "ordinary campfire failed to yield two charcoal or also returned itself");
            for (int i = 0; i < 2; i++) {
                var torches = craft(t, p, Items.TORCH, Items.CHARCOAL, Items.AIR, Items.STICK);
                t.assertTrue(torches.getCount() == 4 && inv.add(torches), "torch yield");
            }
            t.assertTrue(inv.countItem(Items.TORCH) == 8 && inv.countItem(Items.STICK) == sticks - 6
                    && inv.countItem(fiber) == 0 && inv.countItem(drill) == 0 && inv.countItem(Items.CHARCOAL) == 0,
                    "unexpected first-light materials balance");
            place(t, p, at, inv.removeItem(inv.findSlotMatchingItem(Items.TORCH.getDefaultInstance()), 1));
            var torch = world.getBlockState(at);
            t.assertTrue(torch.is(Blocks.TORCH) && torch.getLightEmission(world, at) == 14
                    && inv.countItem(Items.TORCH) == 7, "torch failed to light or duplicated");
        }
        t.succeed();
    }
}
