package dev.theancientsouls.landmarks;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.landmarks.FrontierRuin.*;
import static net.minecraft.world.level.block.Blocks.*;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public class FrontierRuinTests {
    @GameTest(template = "den_site", batch = "frontier_ruins")
    public static void frontierRoutes(GameTestHelper test) {
        try (var pressure = new dev.theancientsouls.expedition.DelveBattlePressure(test.getLevel())) {
            frontierRoutesAtBasePressure(test);
        }
    }

    private static void frontierRoutesAtBasePressure(GameTestHelper test) {
        var level = test.getLevel();
        var access = level.registryAccess();
        var features = access.registryOrThrow(Registries.PLACED_FEATURE);
        var biomes = access.registryOrThrow(Registries.BIOME);
        var point = test.absolutePos(new BlockPos(16, 9, 16));
        var center = point.offset(8 - (point.getX() & 15), 0, 8 - (point.getZ() & 15));
        for (String id : List.of(CITY, CROSSING)) {
            boolean ocean = id.equals(CITY);
            var feature = features.get(ResourceLocation.fromNamespaceAndPath(MOD_ID, id));
            for (var biome : List.of(Biomes.DEEP_OCEAN, Biomes.OCEAN, Biomes.SMALL_END_ISLANDS, Biomes.END_HIGHLANDS)) {
                int step = GenerationStep.Decoration.SURFACE_STRUCTURES.ordinal();
                var stages = biomes.getOrThrow(biome).getGenerationSettings().features();
                boolean included = step < stages.size() && stages.get(step).stream().anyMatch(f -> f.value() == feature);
                test.assertTrue(feature != null && included == biome.equals(ocean ? Biomes.DEEP_OCEAN : Biomes.SMALL_END_ISLANDS),
                        "wrong biome for " + id + " " + biome);
            }
            var ruin = new FrontierRuin(id);
            var rng = RandomSource.create(152);
            for (var pos : BlockPos.betweenClosed(center.offset(-6,-5,-6), center.offset(6,8,6)))
                level.setBlock(pos, (!ocean ? AIR : pos.getY() <= center.getY() - 2 ? GRAVEL : WATER).defaultBlockState(), 2);
            var obstruction = center.offset(6, 4, 6);
            level.setBlock(obstruction, CHEST.defaultBlockState(), 2);
            test.assertTrue(!ruin.build(level, center, rng) && level.getBlockState(obstruction).is(CHEST)
                    && level.getBlockState(center.west(5)).is(ocean ? WATER : AIR), "partial write on blocked site");
            level.setBlock(obstruction, (ocean ? WATER : AIR).defaultBlockState(), 2);
            test.assertTrue(ruin.build(level, center, rng) && !ruin.build(level, center, rng), "failed or duplicate build");
            if (ocean) {
                test.assertTrue(level.getBlockState(center.offset(0,8,-3)).is(SEA_LANTERN)
                        && level.getBlockState(center.offset(3,2,5)).is(SEA_LANTERN), "missing hall or side arcade");
                for (int z = -3; z <= 6; z++) for (int y = 1; y <= 2; y++)
                    test.assertTrue(level.getBlockState(center.offset(0,y,z)).is(WATER), "sealed arcade");
                for (int x : new int[]{-4, 4})
                    test.assertTrue(level.getBlockState(center.offset(x,1,0)).is(BUBBLE_COLUMN), "no breathing spot");
            } else {
                test.assertTrue(level.getBlockState(center.offset(0,8,-5)).is(END_ROD)
                        && level.getBlockState(center.offset(-4,-5,-4)).is(SEA_LANTERN), "broken gallery keel");
                test.assertTrue(level.isEmptyBlock(center), "no broken span");
                for (int x = -4; x <= 4; x++) walk(test, center.offset(x,0,-4));
                for (int x : new int[]{-4,4}) for (int z = -4; z <= 0; z++) walk(test, center.offset(x,0,z));
            }
            var at = ocean ? center.north(4).above() : center.east(5).above();
            var barrel = (BarrelBlockEntity)level.getBlockEntity(at);
            test.assertTrue(barrel.getPersistentData().getString(MARK).equals(id)
                    && barrel.getPersistentData().getLong(ANCHOR) == at.asLong()
                    && barrel.getLootTable().location().getPath().equals("chests/" + id)
                    && Landmarks.challengeOrigin(level, at) == null, "invalid cache or boss trigger");
            barrel.unpackLootTable(null);
            test.assertTrue(!barrel.isEmpty(), "empty destination");
            barrel.clearContent();
        }
        test.succeed();
    }

    private static void walk(GameTestHelper test, BlockPos pos) {
        var level = test.getLevel();
        test.assertTrue(level.getBlockState(pos).isSolidRender(level, pos)
                && level.isEmptyBlock(pos.above()) && level.isEmptyBlock(pos.above(2)), "blocked detour " + pos);
    }
}
