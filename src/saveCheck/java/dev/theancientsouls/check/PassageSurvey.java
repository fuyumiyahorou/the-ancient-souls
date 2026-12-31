package dev.theancientsouls.check;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomSupport;

import static dev.theancientsouls.check.SaveCheck.expect;
import static net.minecraft.world.level.block.Blocks.*;

/** Read final generated chunks only. Neither invoke the feature nor insert test blocks. */
final class PassageSurvey {
    private static final TagKey<Biome> HABITAT = TagKey.create(Registries.BIOME,
            ResourceLocation.fromNamespaceAndPath("the_ancient_souls", "wild_passages"));
    private enum Kind { ISLAND, RIFT, RIVER, GLACIER }
    private static final int LIMIT = 12;
    private static final List<ChunkPos> candidates = new ArrayList<>();
    private static CompletableFuture<Boolean> work;
    private static int index, next, misses;

    static boolean tick(Minecraft mc) {
        if (work != null) {
            if (!work.isDone()) return false;
            if (work.join()) return true;
            work = null;
        }
        if (mc.screen != null) return false;
        var server = mc.getSingleplayerServer();
        work = server.submit(() -> inspect(server));
        return false;
    }

    private static boolean inspect(MinecraftServer server) {
        var kind = Kind.values()[index];
        var level = server.getLevel(kind == Kind.ISLAND ? Level.END : kind == Kind.RIFT ? Level.NETHER : Level.OVERWORLD);
        expect(level != null && level.getSeed() == Long.getLong("tas.seedNumber", 77113L)
                && SaveCheck.WORLD_LABEL.equals(server.getWorldData().getLevelName()), "unexpected passage save");
        if (candidates.isEmpty()) shortlist(level, kind);
        BlockPos found = null;
        if (next < candidates.size()) {
            var pos = candidates.get(next++);
            var chunk = level.getChunk(pos.x, pos.z);
            found = find(chunk, kind);
            if (found == null) {
                var biome = chunk.getNoiseBiome(pos.x * 4 + 2, kind == Kind.RIFT ? 16 : 25, pos.z * 4 + 2);
                System.out.println("TAS_PASSAGE_MISS kind=" + kind + " chunk=" + pos + " biome="
                        + biome.unwrapKey().orElseThrow().location() + " structures=" + chunk.hasAnyStructureReferences()
                        + " blockEntities=" + chunk.getBlockEntitiesPos().size());
            }
            if (found == null && next < candidates.size()) return false;
        }
        System.out.println("TAS_PASSAGE seed=" + level.getSeed() + " kind=" + kind + " candidates=" + candidates.size()
                + " checked=" + next + " walk=" + (found == null ? "not_found" : found.toShortString()));
        if (found == null) misses++;
        candidates.clear();
        next = 0;
        if (++index < Kind.values().length) return false;
        expect(misses == 0, "passage search missed " + misses + " habitat(s) within bounded sample");
        return true;
    }

    // Only use noise, not generated chunks, for the shortlist. A hit rate here is not a global frequency.
    private static void shortlist(ServerLevel level, Kind kind) {
        int probes = 0;
        for (int r = kind == Kind.ISLAND ? 72 : 1; r <= 192; r++) {
            for (int d = -r; d < r; d++) for (int side = 0; side < 4; side++) {
                int x = switch (side) { case 0 -> d; case 1 -> r; case 2 -> -d; default -> -r; };
                int z = switch (side) { case 0 -> -r; case 1 -> d; case 2 -> r; default -> -d; };
                var pos = new ChunkPos(x, z);
                if ((RandomSupport.mixStafford13(level.getSeed() ^ pos.toLong() ^ 0x524946545741594CL) & 7) != 0) continue;
                var biome = level.getUncachedNoiseBiome(x * 4 + 2, kind == Kind.ISLAND || kind == Kind.RIFT ? 16 : 25, z * 4 + 2);
                if (!biome.is(HABITAT)) continue;
                if (kind == Kind.RIVER && biome.value().getBaseTemperature() <= .25f
                        || kind == Kind.GLACIER && biome.value().getBaseTemperature() > .25f) continue;
                if (flat(level, pos, kind)) candidates.add(pos);
                if (++probes >= 128 || candidates.size() >= LIMIT) return;
            }
        }
    }

    private static boolean flat(ServerLevel level, ChunkPos pos, Kind kind) {
        var source = level.getChunkSource();
        var generator = source.getGenerator();
        int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE;
        for (int x : new int[]{1, 8, 14}) for (int z : new int[]{1, 8, 14}) {
            if (x != 8 && z != 8) continue;
            int bx = pos.getMinBlockX() + x, bz = pos.getMinBlockZ() + z;
            int height;
            if (kind == Kind.RIFT) {
                var column = generator.getBaseColumn(bx, bz, level, source.randomState());
                height = 115;
                while (height >= 37 && (!column.getBlock(height).is(NETHERRACK)
                        || !column.getBlock(height + 1).isAir() || !column.getBlock(height + 4).isAir())) height--;
                if (height < 37) return false;
            } else {
                height = generator.getBaseHeight(bx, bz, Heightmap.Types.WORLD_SURFACE_WG, level, source.randomState());
                if (height < (kind == Kind.ISLAND ? 48 : 68)) return false;
            }
            min = Math.min(min, height);
            max = Math.max(max, height);
            if (max - min > 3) return false;
        }
        return true;
    }

    private record Axis(ChunkPos p, int y, int turn, int shift) {
        BlockPos at(int x, int z, int dy) {
            z += shift;
            return switch (turn) {
                case 0 -> p.getBlockAt(x, y + dy, z);
                case 1 -> p.getBlockAt(15 - z, y + dy, x);
                case 2 -> p.getBlockAt(15 - x, y + dy, 15 - z);
                default -> p.getBlockAt(z, y + dy, 15 - x);
            };
        }
    }

    private static BlockPos find(LevelChunk chunk, Kind kind) {
        for (int shift = -3; shift <= 3; shift += 3)
        for (int turn = 0; turn < 4; turn++) for (int y = 31; y <= 236; y++) {
            var axis = new Axis(chunk.getPos(), y, turn, shift);
            if (!signature(chunk, axis, kind)) continue;
            walk(chunk, axis, 7);
            if (kind == Kind.RIFT) walk(chunk, axis, 9);
            return axis.at(1, 7, 5);
        }
        return null;
    }

    private static boolean signature(LevelChunk chunk, Axis axis, Kind kind) {
        if (kind == Kind.ISLAND) {
            boolean crystal = false;
            for (int x = 5; x <= 10; x++) {
                if (!chunk.getBlockState(axis.at(x, 7, 1)).isAir()
                        || !chunk.getBlockState(axis.at(x, 7, 4)).is(END_STONE)) return false;
                crystal |= chunk.getBlockState(axis.at(x, 6, 1)).is(AMETHYST_BLOCK);
            }
            return crystal;
        }
        for (int x = 2; x <= 13; x++) {
            var bed = chunk.getBlockState(axis.at(x, 5, -1));
            var surface = chunk.getBlockState(axis.at(x, 5, 0));
            if (!bed.is(kind == Kind.RIFT ? BLACKSTONE : kind == Kind.GLACIER ? PACKED_ICE : CLAY)
                    || !(kind == Kind.RIFT ? surface.is(LAVA) : surface.is(WATER) || surface.is(ICE))) return false;
        }
        return true;
    }

    private static void walk(LevelChunk chunk, Axis axis, int lane) {
        for (int x = 1; x <= 14; x++) {
            var floor = axis.at(x, lane, Math.max(0, Math.max(5 - x, x - 10)));
            var level = chunk.getLevel();
            expect(chunk.getBlockState(floor).isCollisionShapeFullBlock(level, floor), "no footing " + floor);
            for (int h = 1; h <= 3; h++) {
                var p = floor.above(h);
                var state = chunk.getBlockState(p);
                expect(state.getFluidState().isEmpty() && state.getCollisionShape(level, p).isEmpty(), "blocked " + p);
            }
        }
    }
}
