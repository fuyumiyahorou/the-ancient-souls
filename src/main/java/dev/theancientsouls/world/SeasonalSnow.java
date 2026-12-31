package dev.theancientsouls.world;

import com.mojang.serialization.Codec;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import java.util.Arrays;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import net.neoforged.neoforge.registries.RegisterEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Sparse ownership of layers added by seasonal rain-to-snow conversion, local to their chunk. */
public final class SeasonalSnow {
    private static final AttachmentType<IntOpenHashSet> LAYERS = AttachmentType
            .<IntOpenHashSet>builder(() -> new IntOpenHashSet())
            .serialize(Codec.INT_STREAM.xmap(s -> new IntOpenHashSet(s.toArray()),
                    set -> Arrays.stream(set.toIntArray())), set -> !set.isEmpty()).build();

    private SeasonalSnow() {}

    public static void register(RegisterEvent event) {
        event.register(NeoForgeRegistries.Keys.ATTACHMENT_TYPES,
                ResourceLocation.fromNamespaceAndPath(MOD_ID, "seasonal_snow"), () -> LAYERS);
    }

    private static int key(BlockPos pos) {
        return (pos.getY() << 8) | ((pos.getX() & 15) << 4) | (pos.getZ() & 15);
    }

    private static LevelChunk loaded(ServerLevel level, BlockPos pos) {
        return level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
    }

    private static boolean owned(LevelChunk chunk, BlockPos pos) {
        var tracked = chunk.getExistingDataOrNull(LAYERS);
        return tracked != null && tracked.contains(key(pos));
    }

    // An external change, including adding another layer, hands the entire stack back to vanilla.
    public static void forget(ServerLevel level, BlockPos pos) {
        if (level.dimension() != Level.OVERWORLD) return;
        var chunk = loaded(level, pos);
        if (chunk == null) return;
        var tracked = chunk.getExistingDataOrNull(LAYERS);
        if (tracked != null && tracked.remove(key(pos))) chunk.setUnsaved(true);
    }

    private static void replace(ServerLevel level, LevelChunk chunk, BlockPos pos, BlockState next) {
        if (level.setBlockAndUpdate(pos, next) && chunk.getBlockState(pos) == next) {
            chunk.getData(LAYERS).add(key(pos));
            chunk.setUnsaved(true);
        }
    }

    // Called at the original precipitation sample, only when snow accumulation is enabled.
    public static void fall(ServerLevel level, Biome biome, BlockPos pos) {
        if (level.dimension() != Level.OVERWORLD || !Climate.winterFlurries(level.getDayTime(), biome.getBaseTemperature())
                || biome.getPrecipitationAt(pos) != Biome.Precipitation.RAIN || level.isOutsideBuildHeight(pos)
                || !level.isAreaLoaded(pos, 1) || level.getBrightness(LightLayer.BLOCK, pos) >= 10) return;
        var chunk = loaded(level, pos);
        if (chunk == null) return;
        var current = chunk.getBlockState(pos);
        if (current.isAir()) {
            var snow = Blocks.SNOW.defaultBlockState();
            if (snow.canSurvive(level, pos)) replace(level, chunk, pos, snow);
        } else if (current.is(Blocks.SNOW) && owned(chunk, pos)) {
            int depth = current.getValue(SnowLayerBlock.LAYERS);
            if (depth >= Math.min(8, level.getGameRules().getInt(GameRules.RULE_SNOW_ACCUMULATION_HEIGHT))) return;
            var next = current.setValue(SnowLayerBlock.LAYERS, depth + 1);
            Block.pushEntitiesUp(current, next, level, pos);
            replace(level, chunk, pos, next);
        }
    }

    // Reuse vanilla's snow random ticks. No loaded-chunk list, date change scan or extra timer.
    public static void thaw(ServerLevel level, BlockPos pos, BlockState state) {
        if (level.dimension() != Level.OVERWORLD) return;
        var chunk = loaded(level, pos);
        if (chunk == null || !owned(chunk, pos) || chunk.getBlockState(pos) != state || !level.isAreaLoaded(pos, 1)) return;
        var biome = level.getBiome(pos).value();
        if (biome.getPrecipitationAt(pos) == Biome.Precipitation.SNOW
                || Climate.winterFlurries(level.getDayTime(), biome.getBaseTemperature())) return;
        int depth = state.getValue(SnowLayerBlock.LAYERS);
        if (depth == 1) level.removeBlock(pos, false);
        else replace(level, chunk, pos, state.setValue(SnowLayerBlock.LAYERS, depth - 1));
    }
}
