package dev.theancientsouls.world;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.materials.Materials;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class AetherCavernTests {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID, "aether_cavern");

    @GameTest(template = "empty", batch = "aether_caverns")
    public static void candidatesAndBiomeGate(GameTestHelper test) {
        var level = test.getLevel();
        var placed = level.registryAccess().registryOrThrow(Registries.PLACED_FEATURE);
        test.assertTrue(placed.containsKey(ID), "missing cavern placed feature");
        var feature = placed.get(ID);
        var biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
        int step = GenerationStep.Decoration.TOP_LAYER_MODIFICATION.ordinal();
        for (var key : List.of(Biomes.END_HIGHLANDS, Biomes.END_MIDLANDS, Biomes.END_BARRENS)) {
            var steps = biomes.getOrThrow(key).getGenerationSettings().features();
            boolean listed = step < steps.size() && steps.get(step).stream()
                .anyMatch(holder -> holder.value() == feature);
            test.assertTrue(listed == !key.equals(Biomes.END_BARRENS), "wrong cavern biome " + key);
        }
        for (long seed : new long[]{77113L, -9137L, 1L}) {
            for (int rx = 24; rx < 32; rx++) for (int rz = 24; rz < 32; rz++) {
                int sites = 0;
                for (int dx = 0; dx < 4; dx++) for (int dz = 0; dz < 4; dz++) {
                    int cx = rx * 4 + dx, cz = rz * 4 + dz;
                    if (!AetherCavern.candidate(seed, cx, cz)) continue;
                    test.assertTrue((dx == 1 || dx == 2) && (dz == 1 || dz == 2), "candidate touched a region edge");
                    sites++;
                }
                test.assertTrue(sites == 1, "not one candidate in distant four-chunk region");
            }
        }
        test.assertTrue(!AetherCavern.candidate(77113L, 0, 0)
            && !AetherCavern.candidate(77113L, 1, 1), "central End island was eligible");
        test.succeed();
    }

    private static BlockPos rock(GameTestHelper test) {
        var level = test.getLevel();
        var within = test.absolutePos(new BlockPos(16, 8, 16));
        var center = within.offset(8 - (within.getX() & 15), 0, 8 - (within.getZ() & 15));
        for (var pos : BlockPos.betweenClosed(center.offset(-7, -5, -7), center.offset(7, 13, 7))) {
            level.setBlock(pos, (pos.getY() <= center.getY() + 9 ? Blocks.END_STONE : Blocks.AIR).defaultBlockState(), 2);
        }
        return center;
    }

    @GameTest(template = "den_site", batch = "aether_caverns")
    public static void fitAndNonDestructiveRefusal(GameTestHelper test) {
        var level = test.getLevel();
        var center = rock(test);
        test.assertTrue(AetherCavern.center(level.getChunkAt(center)) == null, "unmarked rock reports a cavern");
        test.assertTrue(!AetherCavern.build(level, center.east()), "off-center cavity accepted");
        level.setBlock(center.below(5), Blocks.AIR.defaultBlockState(), 2);
        test.assertTrue(!AetherCavern.build(level, center) && level.isEmptyBlock(center.below(5)),
            "a void under the floor was filled");
        level.setBlock(center.below(5), Blocks.END_STONE.defaultBlockState(), 2);
        for (var blocked : List.of(center.below(5), center.above(6), center.offset(-4, 8, 5), center.offset(0, 2, 0))) {
            level.setBlock(blocked, Blocks.CHEST.defaultBlockState(), 2);
            test.assertTrue(!AetherCavern.build(level, center)
                && level.getBlockState(blocked).is(Blocks.CHEST)
                && AetherCavern.center(level.getChunkAt(center)) == null,
                "fit changed a protected block " + blocked);
            level.setBlock(blocked, Blocks.END_STONE.defaultBlockState(), 2);
        }
        var wet = center.offset(2, 1, -5);
        level.setBlock(wet, Blocks.WATER.defaultBlockState(), 2);
        test.assertTrue(!AetherCavern.build(level, center) && level.getBlockState(wet).is(Blocks.WATER),
            "fluid pocket was overwritten");
        level.setBlock(wet, Blocks.END_STONE.defaultBlockState(), 2);
        test.assertTrue(AetherCavern.build(level, center), "solid natural rock was refused");
        test.assertTrue(center.equals(AetherCavern.center(level.getChunkAt(center))), "missing cavern marker");
        for (int z = 7; z >= -3; z--) walkable(test, center.offset(-4, z + 3, z));
        for (int x = -3; x <= 2; x++) walkable(test, center.offset(x, 0, -3));
        for (int y = 5; y <= 7; y++)
            test.assertTrue(level.getBlockState(center.above(y)).is(Blocks.END_STONE), "thin vault");
        for (int y = 1; y <= 5; y++)
            test.assertTrue(level.getBlockState(center.below(y)).is(Blocks.END_STONE), "floor breach");
        test.assertTrue(level.getBlockState(center.offset(1, 4, -1)).is(Blocks.AMETHYST_CLUSTER),
            "missing hanging cluster");
        test.assertTrue(!AetherCavern.build(level, center), "same rock received a second cavern");
        test.succeed();
    }

    private static void walkable(GameTestHelper test, BlockPos feet) {
        var level = test.getLevel();
        test.assertTrue(level.getBlockState(feet.below()).is(Blocks.END_STONE) && level.isEmptyBlock(feet)
            && level.isEmptyBlock(feet.above()) && level.isEmptyBlock(feet.above(2)), "blocked stair " + feet);
    }

    @GameTest(template = "den_site", batch = "aether_caverns")
    public static void chamberOreMiningAndOldChunk(GameTestHelper test) {
        var level = test.getLevel();
        var center = rock(test);
        test.assertTrue(AetherCavern.build(level, center), "cavern build failed");
        var ore = center.offset(2, 1, -5);
        test.assertTrue(level.getBlockState(ore).is(Materials.AETHER_ORE.get()), "visible ore anchor missing");
        int count = 0;
        for (var at : BlockPos.betweenClosed(center.offset(-7, -5, -7), center.offset(7, 9, 7)))
            if (level.getBlockState(at).is(Materials.AETHER_ORE.get())) count++;
        test.assertTrue(count == 14 && AetherCavern.oreSite(level.getChunkAt(center), ore)
            && !AetherCavern.oreSite(level.getChunkAt(center), center), "incorrect seam or marking " + count);
        var stand = center.offset(2, 0, -2);
        test.assertTrue(level.isEmptyBlock(stand) && level.isEmptyBlock(stand.above())
            && level.getBlockState(stand.below()).is(Blocks.END_STONE), "mining position blocked");
        var pick = Equipment.create("pickaxe", "stone");
        var state = level.getBlockState(ore);
        var drops = Block.getDrops(state, level, ore, null, null, pick);
        test.assertTrue(pick.isCorrectToolForDrops(state) && drops.stream().anyMatch(s -> s.is(Materials.AETHER_CRYSTAL.get())),
            "stone pick did not release aether crystal");
        test.assertTrue(level.destroyBlock(ore, false) && level.isEmptyBlock(ore), "seam could not be excavated");
        var configured = level.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE).get(ID);
        test.assertTrue(configured != null && !configured.place(level, level.getChunkSource().getGenerator(),
            RandomSource.create(77113L), center), "old live chunk was retrofitted");
        test.assertTrue(center.equals(AetherCavern.center(level.getChunkAt(center))) && level.isEmptyBlock(ore),
            "revisit changed marker or restored mined ore");
        test.succeed();
    }
}
