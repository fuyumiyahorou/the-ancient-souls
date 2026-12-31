package dev.theancientsouls.ecology;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.GearPolicy;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.world.AetherCavern;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class AetherOreTests {
    @GameTest(template = "site", batch = "aether_ore")
    public static void toolsFortuneAndSilk(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(9, 5, 9));
        var ore = Materials.AETHER_ORE.get().defaultBlockState();
        level.setBlock(pos, ore, 2);
        // Vanilla's tool component describes the mining tier. LegacyToolMixin separately
        // disables the assembled vanilla item, including its harvest and enchantment effects.
        var legacy = new ItemStack(Items.STONE_PICKAXE);
        var tier = legacy.get(DataComponents.TOOL);
        test.assertTrue(tier != null && tier.isCorrectForDrops(ore), "ore must be in the stone mining tier");
        test.assertTrue(GearPolicy.disabled(legacy) && !legacy.isCorrectToolForDrops(ore),
            "legacy stone pick bypassed the equipment policy");
        var wood = Equipment.create("pickaxe", "wooden");
        var stone = Equipment.create("pickaxe", "stone");
        test.assertTrue(!wood.isEmpty() && !wood.isCorrectToolForDrops(ore), "wooden assembly harvested aether ore");
        test.assertTrue(stone.isCorrectToolForDrops(ore), "modular stone pick could not harvest aether ore");
        var crystal = Block.getDrops(ore, level, pos, null, null, stone);
        test.assertTrue(crystal.size() == 1 && crystal.getFirst().is(Materials.AETHER_CRYSTAL.get())
            && crystal.getFirst().getCount() == 1, "ordinary ore loot");

        var registry = level.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        var silk = stone.copy();
        silk.enchant(registry.getHolderOrThrow(Enchantments.SILK_TOUCH), 1);
        var intact = Block.getDrops(ore, level, pos, null, null, silk);
        test.assertTrue(intact.size() == 1 && intact.getFirst().is(Materials.AETHER_ORE.asItem())
            && intact.getFirst().getCount() == 1, "silk touch must preserve the block");

        var fortune = stone.copy();
        fortune.enchant(registry.getHolderOrThrow(Enchantments.FORTUNE), 3);
        boolean bonus = false;
        for (int attempt = 0; attempt < 48; attempt++) {
            var drops = Block.getDrops(ore, level, pos, null, null, fortune);
            test.assertTrue(drops.size() == 1 && drops.getFirst().is(Materials.AETHER_CRYSTAL.get())
                && drops.getFirst().getCount() >= 1, "fortune changed the reward type");
            bonus |= drops.getFirst().getCount() > 1;
        }
        test.assertTrue(bonus, "fortune never increased aether crystal yield");
        test.succeed();
    }

    @GameTest(template = "site", batch = "aether_ore")
    public static void looseOreAndSilkReplayStayQuiet(GameTestHelper test) {
        var level = test.getLevel();
        var block = new BlockPos(9, 5, 9);
        var pos = test.absolutePos(block);
        var ore = Materials.AETHER_ORE.get().defaultBlockState();
        test.setBlock(block, Materials.AETHER_ORE.get());
        test.assertTrue(Chimeskate.crystal(ore) && !AetherCavern.oreSite(level.getChunkAt(pos), pos)
            && Ecology.encounter(level, pos, ore) == Ecology.Encounter.NONE,
            "an unmarked ore block counted as natural cavern ore");

        // Silk Touch returns the ore item; placing that same item must mark its new origin.
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Materials.AETHER_ORE.asItem()));
        var replay = block.east(2);
        var absolute = test.absolutePos(replay);
        test.setBlock(replay.below(), Blocks.END_STONE);
        test.setBlock(replay, Blocks.AIR);
        test.useBlock(replay.below(), player, new BlockHitResult(absolute.below().getCenter(),
            Direction.UP, absolute.below(), false));
        test.assertBlockPresent(Materials.AETHER_ORE.get(), replay);
        test.assertTrue(Ecology.isPlaced(level, absolute)
            && Ecology.encounter(level, absolute, ore) == Ecology.Encounter.NONE,
            "hand-placed silk ore was replayed as a cavern alert");
        test.succeed();
    }
}
