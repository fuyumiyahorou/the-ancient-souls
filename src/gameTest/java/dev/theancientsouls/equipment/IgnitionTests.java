package dev.theancientsouls.equipment;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static net.minecraft.world.InteractionHand.MAIN_HAND;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class IgnitionTests {
    private static ItemStack fit(GameTestHelper test) {
        var level = test.getLevel();
        var input = CraftingInput.of(2, 1, List.of(new ItemStack(Items.FLINT), new ItemStack(Items.IRON_INGOT)));
        var core = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level).orElseThrow()
                .value().assemble(input, level.registryAccess());
        test.assertTrue(ItemStack.matches(core, Fittings.core("flint_and_steel"))
                && ItemStack.matches(core, GearPolicy.replacement(new ItemStack(Items.FLINT_AND_STEEL)))
                && Honing.supply(core) == Items.FLINT, "wrong striker recipe, repair material or loot replacement");
        var tool = EquipmentTemplate.FLINT_AND_STEEL.assemble(List.of(core, new ItemStack(Items.STICK), new ItemStack(Items.STRING)));
        test.assertTrue(tool.getItem() instanceof FireStriker && Equipment.level(tool) > 0, "striker assembly failed");
        return tool;
    }

    private static ItemStack worn(GameTestHelper test) {
        var stack = fit(test);
        Fittings.wear(stack, 64, test.getLevel(), null);
        test.assertTrue(Equipment.broken(stack) && stack.getCount() == 1, "exhaustion lost the core");
        return stack;
    }

    private static FakePlayer player(GameTestHelper test, BlockPos pos) {
        var player = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "tas-striker"));
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(pos.south(2).getBottomCenter());
        return player;
    }

    private static void click(FakePlayer player, BlockPos pos, ItemStack tool) {
        player.setItemInHand(MAIN_HAND, tool);
        var hit = new BlockHitResult(pos.getCenter(), Direction.UP, pos, false);
        player.gameMode.useItemOn(player, player.serverLevel(), tool, MAIN_HAND, hit);
    }

    @GameTest(template = "site", batch = "fitted_ignition")
    public static void repairedPortalStriker(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(6, 2, 6));
        var player = player(test, pos);
        for (int x=-1; x<=2; x++) for (int y=0; y<=4; y++)
            level.setBlockAndUpdate(pos.offset(x,y,0), (x==-1 || x==2 || y==0 || y==4
                    ? Blocks.OBSIDIAN : Blocks.AIR).defaultBlockState());
        var exhausted = worn(test);
        click(player, pos, new ItemStack(Items.FLINT_AND_STEEL));
        click(player, pos, exhausted);
        test.assertTrue(level.isEmptyBlock(pos.above()), "disabled striker ignited portal");
        var quote = AnvilRepairs.options(exhausted, new ItemStack(Items.FLINT)).getFirst();
        test.assertTrue(quote.index() == 0 && quote.units() == 1 && quote.after() == 32
                && Equipment.broken(exhausted), "striker repair did not isolate the spent core");
        click(player, pos, quote.result());
        test.assertTrue(level.getBlockState(pos.above()).is(Blocks.NETHER_PORTAL)
                && level.getBlockState(pos.east().above(3)).is(Blocks.NETHER_PORTAL)
                && Equipment.parts(quote.result()).getFirst().getDamageValue() == 33, "portal or repair wear failed");
        test.succeed();
    }

    @GameTest(template = "site", batch = "fitted_ignition")
    public static void primingAndCreeper(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(6, 2, 6));
        var player = player(test, pos);
        level.setBlockAndUpdate(pos, Blocks.TNT.defaultBlockState());
        var creeper = EntityType.CREEPER.create(level);
        creeper.setPos(pos.east().getBottomCenter());
        for (var invalid : List.of(new ItemStack(Items.FLINT_AND_STEEL), worn(test))) {
            click(player, pos, invalid);
            player.interactOn(creeper, MAIN_HAND);
            test.assertTrue(level.getBlockState(pos).is(Blocks.TNT) && !creeper.isIgnited(), "inactive ignition source worked");
        }
        var tool = fit(test);
        click(player, pos, tool);
        var explosives = level.getEntitiesOfClass(PrimedTnt.class, new AABB(pos).inflate(1));
        explosives.forEach(PrimedTnt::discard);
        test.assertTrue(level.isEmptyBlock(pos) && explosives.size() == 1 && tool.getDamageValue() == 1, "TNT priming count or wear");
        player.interactOn(creeper, MAIN_HAND);
        test.assertTrue(creeper.isIgnited() && Equipment.parts(tool).stream().allMatch(p -> p.getDamageValue() == 2),
                "creeper ignition or per-part wear failed");
        test.succeed();
    }

    @GameTest(template = "site", batch = "fitted_ignition")
    public static void oldAndNewDispensers(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(6, 2, 6));
        var target = pos.east();
        level.setBlockAndUpdate(target.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos, Blocks.DISPENSER.defaultBlockState().setValue(DispenserBlock.FACING, Direction.EAST));
        var source = new BlockSource(level, pos, level.getBlockState(pos), (DispenserBlockEntity)level.getBlockEntity(pos));
        for (var tool : List.of(worn(test), new ItemStack(Items.FLINT_AND_STEEL), fit(test))) {
            level.setBlockAndUpdate(target, Blocks.AIR.defaultBlockState());
            var before = tool.copy();
            var result = DispenserBlock.DISPENSER_REGISTRY.get(tool.getItem()).dispense(source, tool);
            if (Equipment.broken(before)) {
                test.assertTrue(level.isEmptyBlock(target) && ItemStack.matches(before, result), "spent striker worked");
            } else {
                test.assertTrue(level.getBlockState(target).is(Blocks.FIRE) && result.getDamageValue() == 1
                        && Equipment.parts(result).stream().allMatch(part -> part.getDamageValue() == 1),
                        "working dispenser failed or wore incorrectly: " + before);
            }
        }
        test.succeed();
    }
}
