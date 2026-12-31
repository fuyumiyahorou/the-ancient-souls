package dev.theancientsouls.ecology;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/** Find a dry gallery in the current chunk. Set the den flush into its stone floor. */
final class DenFeature extends Feature<NoneFeatureConfiguration> {
    DenFeature() { super(NoneFeatureConfiguration.CODEC); }

    @Override public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        var level = context.level();
        if (level.getLevel().dimension() != Level.OVERWORLD) return false;
        var top = context.origin();
        if (SpawnRefuge.excludesDen(level.getLevel(), (top.getX() & ~15) + 8, (top.getZ() & ~15) + 8)) return false;
        var random = context.random();
        int ceiling = Math.min(level.getMaxBuildHeight() - 1, top.getY());
        int bottom = Math.max(level.getMinBuildHeight() + 1, ceiling - 104);
        var point = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 6; i++) {
            int x = (top.getX() & ~15) + 3 + random.nextInt(10);
            int z = (top.getZ() & ~15) + 3 + random.nextInt(10);
            int clearance = -1;
            for (int y = ceiling; y >= bottom; y--) {
                var state = level.getBlockState(point.set(x, y, z));
                if (state.isAir()) {
                    if (clearance >= 0) clearance++;
                    continue;
                }
                if (!state.is(BlockTags.BASE_STONE_OVERWORLD)) {
                    clearance = -1;
                    continue;
                }
                if (clearance >= 3 && clearance <= 18 && inset(level, point.immutable(), random)) return true;
                clearance = 0;
            }
        }
        return false;
    }

    static boolean inset(WorldGenLevel level, BlockPos floor, RandomSource random) {
        if (level.getBiome(floor.above()).is(Biomes.DEEP_DARK)) return false;
        // Validate first. Never erase ore, fluids, a block entity or the player's passage.
        for (var p : BlockPos.betweenClosed(floor.offset(-1, 0, -1), floor.offset(1, 0, 1))) {
            var state = level.getBlockState(p);
            if (!state.is(BlockTags.BASE_STONE_OVERWORLD) || state.hasBlockEntity()
                    || !state.getFluidState().isEmpty() || !level.isEmptyBlock(p.above())
                    || !level.isEmptyBlock(p.above(2))) return false;
        }
        if (!level.setBlock(floor, RockDen.BLOCK.get().defaultBlockState(), Block.UPDATE_CLIENTS)) return false;
        for (var p : BlockPos.betweenClosed(floor.offset(-1, 0, -1), floor.offset(1, 0, 1))) {
            if (p.equals(floor)) continue;
            boolean diagonal = p.getX() != floor.getX() && p.getZ() != floor.getZ();
            if (diagonal && random.nextBoolean()) continue;
            var ring = diagonal ? Blocks.TUFF : Blocks.COBBLED_DEEPSLATE;
            level.setBlock(p, ring.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        // Broken bedding planes radiate out of the nest. Replace only exposed
        // natural rock and leave every walking lane and sightline open.
        for (int x=-3;x<=3;x++) for (int z=-3;z<=3;z++) {
            int a=Math.abs(x), b=Math.abs(z);
            if (Math.max(a,b)<2 || a+b>4 || a!=b && a*b!=0 && x*z>0) continue;
            var pos=floor.offset(x,0,z);
            if ((pos.getX()>>4)!=(floor.getX()>>4) || (pos.getZ()>>4)!=(floor.getZ()>>4)) continue;
            var state=level.getBlockState(pos);
            if (!state.is(BlockTags.BASE_STONE_OVERWORLD) || state.hasBlockEntity()
                    || !state.getFluidState().isEmpty() || !level.isEmptyBlock(pos.above())) continue;
            var seam=a+b==3?Blocks.GRANITE:a==b?Blocks.TUFF:Blocks.ANDESITE;
            level.setBlock(pos,seam.defaultBlockState(),Block.UPDATE_CLIENTS);
        }
        // Chunk generation does not call Block.onPlace. Queue the first check in the protochunk.
        level.scheduleTick(floor, RockDen.BLOCK.get(), 40 + random.nextInt(80));
        return true;
    }
}
