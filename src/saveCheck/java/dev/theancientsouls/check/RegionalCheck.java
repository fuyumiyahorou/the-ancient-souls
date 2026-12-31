package dev.theancientsouls.check;

import dev.theancientsouls.world.RegionalBiomeSource;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.BackupConfirmScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Two independent client launches against the same isolated Great Ranges world. */
final class RegionalCheck {
    private record Region(ResourceKey<Level> dimension, String name, String feature, Block block) {
        ResourceKey<Biome> key() {
            return ResourceKey.create(Registries.BIOME, ResourceLocation.fromNamespaceAndPath("the_ancient_souls", name));
        }
    }

    private static final List<Region> REGIONS = List.of(
            new Region(Level.OVERWORLD, "frostwood", "rime_boulder", Blocks.PACKED_ICE),
            new Region(Level.NETHER, "ember_crags", "ember_needles", Blocks.BASALT),
            new Region(Level.END, "luminous_heights", "prism_bloom", Blocks.AMETHYST_CLUSTER));
    private static final List<ChunkPos> candidates = new ArrayList<>();
    private static CompletableFuture<Boolean> work;
    private static int index, next;

    // SaveCheck has already verified the test directory and the disposable save name.
    static boolean confirmFixture(Minecraft mc) {
        if (!(mc.screen instanceof BackupConfirmScreen screen)
                || !(screen.getTitle().getContents() instanceof TranslatableContents title)
                || !title.getKey().equals("selectWorld.backupQuestion.experimental")) return false;
        for (var child : screen.children()) {
            if (child instanceof Button button && button.getMessage().getContents() instanceof TranslatableContents label
                    && label.getKey().equals("selectWorld.backupJoinSkipButton")) {
                button.onPress();
                return true;
            }
        }
        throw new IllegalStateException("Unexpected experimental world dialog");
    }

    static boolean tick(Minecraft mc, boolean reopen) {
        if (work != null) {
            if (!work.isDone()) return false;
            if (work.join()) return true;
            work = null;
        }
        if (mc.screen != null) return false;
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        work = server.submit(() -> inspect(server.getPlayerList().getPlayer(id), reopen));
        return false;
    }

    private static boolean inspect(ServerPlayer player, boolean reopen) {
        Region region = REGIONS.get(index);
        var server = player.serverLevel().getServer();
        expect(SaveCheck.WORLD_LABEL.equals(server.getWorldData().getLevelName()), "foreign save");
        ServerLevel level = server.getLevel(region.dimension);
        expect(level != null && level.getSeed() == Long.getLong("tas.seedNumber", 77113L)
                && level.getChunkSource().getGenerator().getBiomeSource() instanceof RegionalBiomeSource,
                "wrong generation settings " + region.name);
        var data = player.getPersistentData();
        String tag = "tas_region_" + region.name;
        LevelChunk chunk;
        BlockPos at;
        long marker = 60001L + index;
        if (reopen) {
            expect(data.contains(tag), "missing position " + region.name);
            at = BlockPos.of(data.getLong(tag));
            chunk = level.getChunkAt(at);
            expect(chunk.getInhabitedTime() >= marker, "regenerated chunk " + at);
        } else {
            if (candidates.isEmpty()) shortlist(level, region);
            expect(next < candidates.size(), "no matching terrain " + region.name);
            var pos = candidates.get(next++);
            chunk = level.getChunk(pos.x, pos.z);
            at = findTerrain(chunk, region);
            if (at == null) return false;
            // A persisted chunk marker distinguishes actual reads from deterministic regeneration.
            chunk.setInhabitedTime(marker);
            chunk.setUnsaved(true);
            data.putLong(tag, at.asLong());
        }
        expect(matches(chunk, region, at), "terrain or biome changed " + at);
        var biome = chunk.getNoiseBiome(at.getX() >> 2, at.getY() >> 2, at.getZ() >> 2);
        var feature = level.registryAccess().registryOrThrow(Registries.PLACED_FEATURE)
                .get(ResourceLocation.fromNamespaceAndPath("the_ancient_souls", region.feature));
        expect(feature != null && biome.value().getGenerationSettings().hasFeature(feature), "missing " + region.feature);
        System.out.println("TAS_REGION seed=" + level.getSeed() + " reopen=" + reopen + " biome=" + region.name
                + " feature=" + region.feature + " block=" + chunk.getBlockState(at) + " pos=" + at.toShortString()
                + " chunksChecked=" + (reopen ? 1 : next) + " marker=" + chunk.getInhabitedTime());
        candidates.clear();
        next = 0;
        return ++index == REGIONS.size();
    }

    // Only probe the noise router in this phase. Prefer the interior of the parent patch.
    private static void shortlist(ServerLevel level, Region region) {
        var source = level.getChunkSource().getGenerator().getBiomeSource();
        var sampler = level.getChunkSource().randomState().sampler();
        var key = region.key();
        for (int r = 72; r <= 1024 && candidates.size() < 12; r += 8) {
            for (int d = -r; d < r; d += 8) {
                for (int side = 0; side < 4; side++) {
                    int x = switch (side) { case 0 -> d; case 1 -> r; case 2 -> -d; default -> -r; };
                    int z = switch (side) { case 0 -> -r; case 1 -> d; case 2 -> r; default -> -d; };
                    int qx = 4 * x + 2, qz = 4 * z + 2;
                    if (source.getNoiseBiome(qx, 16, qz, sampler).is(key)
                            && source.getNoiseBiome(qx - 2, 16, qz - 2, sampler).is(key)
                            && source.getNoiseBiome(qx + 1, 16, qz + 1, sampler).is(key)) {
                        candidates.add(new ChunkPos(x, z));
                        if (candidates.size() == 12) return;
                    }
                }
            }
        }
    }

    private static BlockPos findTerrain(LevelChunk chunk, Region region) {
        var pos = chunk.getPos();
        for (var at : BlockPos.betweenClosed(pos.getMinBlockX(), 28, pos.getMinBlockZ(),
                pos.getMaxBlockX(), region.dimension == Level.NETHER ? 122 : 192, pos.getMaxBlockZ())) {
            if (matches(chunk, region, at)) return at.immutable();
        }
        return null;
    }

    private static boolean matches(LevelChunk chunk, Region region, BlockPos at) {
        if (!chunk.getBlockState(at).is(region.block)
                || !chunk.getNoiseBiome(at.getX() >> 2, at.getY() >> 2, at.getZ() >> 2).is(region.key())) return false;
        if (region.dimension == Level.END) return chunk.getBlockState(at.below()).is(Blocks.AMETHYST_BLOCK);
        if (region.dimension == Level.NETHER) {
            if (!chunk.getBlockState(at.above()).isAir()) return false;
            for (int dy = 1; dy < 8; dy++) if (!chunk.getBlockState(at.below(dy)).is(Blocks.BASALT)) return false;
        }
        return true;
    }
}
