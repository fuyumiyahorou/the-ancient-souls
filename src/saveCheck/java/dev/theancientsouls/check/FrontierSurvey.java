package dev.theancientsouls.check;

import dev.theancientsouls.exploration.SiteMaps;
import dev.theancientsouls.landmarks.FrontierRuin;
import dev.theancientsouls.world.RegionalBiomeSource;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FeatureSorter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.RarityFilter;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.neoforged.neoforge.common.CommonHooks;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Probe noise and the registered placement roll. Only normal chunk decoration may create a ruin. */
final class FrontierSurvey {
    private static final int LIMIT = 8;
    private static final RandomSource sample = RandomSource.create(77113L);
    private static CompletableFuture<Boolean> task;
    private static int attempts;
    private static boolean ocean = true;

    static boolean tick(Minecraft mc) {
        if (task != null) {
            if (!task.isDone()) return false;
            if (task.join()) return true;
            task = null;
        }
        if (mc.screen != null) return false;
        var server = mc.getSingleplayerServer();
        task = server.submit(() -> inspect(server.getLevel(ocean ? Level.OVERWORLD : Level.END)));
        return false;
    }

    private static boolean inspect(ServerLevel level) {
        String id = ocean ? FrontierRuin.CITY : FrontierRuin.CROSSING;
        expect(SaveCheck.WORLD_LABEL.equals(level.getServer().getWorldData().getLevelName())
                && level.getSeed() == Long.getLong("tas.seedNumber", 77113L)
                && level.getChunkSource().getGenerator().getBiomeSource() instanceof RegionalBiomeSource,
                "wrong frontier fixture " + id);
        expect(++attempts <= LIMIT, "no natural " + id + " after " + LIMIT + " chunks");
        var pos = candidate(level, id);
        var chunk = level.getChunk(pos.x, pos.z);
        var center = pos.getBlockAt(8, 66, 8);
        for (var cache : chunk.getBlockEntitiesPos()) {
            if (!(level.getBlockEntity(cache) instanceof BarrelBlockEntity barrel)
                    || !id.equals(barrel.getPersistentData().getString(FrontierRuin.MARK))) continue;
            expect(barrel.getPersistentData().getLong(FrontierRuin.ANCHOR) == cache.asLong()
                    && barrel.getLootTable() != null && barrel.getLootTable().location().getPath().equals("chests/" + id),
                    "missing natural anchor or loot table " + cache);
            if (ocean) {
                center = cache.south(4).below();
                expect(level.getBiome(center).is(BiomeTags.IS_DEEP_OCEAN)
                        && center.getY() <= level.getSeaLevel() - 15
                        && chunk.getBlockState(center.east(4).above()).is(Blocks.BUBBLE_COLUMN)
                        && chunk.getBlockState(center.south().above()).is(Blocks.WATER), "bad submerged route " + cache);
            } else {
                expect(cache.equals(center.east(5).above()) && chunk.getBlockState(center).isAir()
                        && chunk.getBlockState(center.north(4)).is(Blocks.END_STONE_BRICKS)
                        && chunk.getBlockState(center.north(4).above()).isAir(), "bad suspended route " + cache);
            }
            chart(level, cache);
            barrel.unpackLootTable(null);
            expect(barrel.getLootTable() == null && !barrel.isEmpty() && barrel.countItem(
                    ocean ? Items.PRISMARINE_CRYSTALS : Items.END_STONE_BRICKS) > 0, "missing supplies " + cache);
            System.out.println("TAS_FRONTIER seed=" + level.getSeed() + " site=" + id + " attempts=" + attempts
                    + " anchor=" + cache.toShortString() + " chart=true route=true supplies=true");
            if (!ocean) return true;
            ocean = false;
            attempts = 0;
            return false;
        }
        System.out.println("TAS_FRONTIER_REJECT site=" + id + " chunk=" + pos + " references="
                + chunk.hasAnyStructureReferences() + " floor=" + level.getHeight(Heightmap.Types.OCEAN_FLOOR,
                center.getX(), center.getZ()));
        return false;
    }

    private static void chart(ServerLevel level, BlockPos cache) {
        var source = ocean ? BuiltInLootTables.SHIPWRECK_MAP : BuiltInLootTables.END_CITY_TREASURE;
        var params = new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, cache.west(48).getCenter())
                .create(LootContextParamSets.CHEST);
        var context = new LootContext.Builder(params).withQueriedLootTableId(source.location()).create(Optional.empty());
        var loot = CommonHooks.modifyLoot(source.location(), ObjectArrayList.of(Items.PAPER.getDefaultInstance()), context);
        expect(loot.stream().anyMatch(stack -> cache.equals(SiteMaps.target(stack))
                && MapItem.getSavedData(stack, level).dimension == level.dimension()), "no local chart " + cache);
    }

    private static ChunkPos candidate(ServerLevel level, String id) {
        var generator = level.getChunkSource().getGenerator();
        var ordered = FeatureSorter.buildFeaturesPerStep(List.copyOf(generator.getBiomeSource().possibleBiomes()),
                holder -> generator.getBiomeGenerationSettings(holder).features(), true);
        int step = GenerationStep.Decoration.SURFACE_STRUCTURES.ordinal();
        var key = ResourceLocation.fromNamespaceAndPath("the_ancient_souls", id);
        var placed = level.registryAccess().registryOrThrow(Registries.PLACED_FEATURE).get(key);
        int feature = ordered.get(step).features().indexOf(placed);
        expect(feature >= 0 && placed.placement().getFirst() instanceof RarityFilter, "missing placement " + key);
        var context = new PlacementContext(level, generator, Optional.of(placed));
        var random = new WorldgenRandom(new XoroshiroRandomSource(level.getSeed()));
        for (int i = 0; i < 120000; i++) {
            int cx = sample.nextInt(900) - 450, cz = sample.nextInt(900) - 450;
            if (Math.max(Math.abs(cx), Math.abs(cz)) < 72) continue;
            random.setFeatureSeed(random.setDecorationSeed(level.getSeed(), cx*16, cz*16), feature, step);
            var origin = new BlockPos(cx*16, level.getMinBuildHeight(), cz*16);
            if (placed.placement().getFirst().getPositions(context, random, origin).findAny().isEmpty()) continue;
            var biome = level.getUncachedNoiseBiome(cx*4+2, ocean ? 10 : 16, cz*4+2);
            if (ocean ? !biome.is(BiomeTags.IS_DEEP_OCEAN) : !biome.is(Biomes.SMALL_END_ISLANDS)) continue;
            if (!suitable(level, cx*16+8, cz*16+8)) continue;
            return new ChunkPos(cx, cz);
        }
        throw new IllegalStateException("no candidate for " + id);
    }

    private static boolean suitable(ServerLevel level, int x, int z) {
        var source = level.getChunkSource();
        var generator = source.getGenerator();
        if (!ocean) return generator.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG,
                level, source.randomState()) == level.getMinBuildHeight();
        int center = generator.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, source.randomState());
        if (center < 18 || center > level.getSeaLevel() - 18) return false;
        for (int dx = -6; dx <= 6; dx += 6) for (int dz = -6; dz <= 6; dz += 6) {
            if (dx == 0 && dz == 0) continue;
            int height = generator.getBaseHeight(x + dx, z + dz, Heightmap.Types.OCEAN_FLOOR_WG,
                    level, source.randomState());
            if (Math.abs(height - center) > 1) return false;
        }
        return true;
    }
}
