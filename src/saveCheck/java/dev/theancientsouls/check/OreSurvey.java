package dev.theancientsouls.check;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.fml.ModList;

/** Paired natural-world ore counts. The control JVM has no gameplay mod on its classpath. */
final class OreSurvey {
    private static final int PER_ZONE = 16;
    private static final TicketType<ChunkPos> TICKET =
        TicketType.create("tas_save_check:ores", Comparator.comparingLong(ChunkPos::toLong), 1250);
    private static CompletableFuture<Boolean> pending;
    private static OreSurvey survey;

    static boolean tick(Minecraft mc) {
        if (pending != null) {
            if (!pending.isDone()) return false;
            if (pending.join()) return true;
        }
        var server = mc.getSingleplayerServer();
        UUID id = mc.player.getUUID();
        pending = server.submit(() -> {
            if (survey == null) survey = new OreSurvey(server, id);
            return survey.advance(server);
        });
        return false;
    }

    private enum Zone {
        PLAIN(56), CANYON(56), HIGHLAND(112), SNOW(112), NETHER(64), END(64);
        final int probe;
        Zone(int probe) { this.probe = probe; }
        boolean includes(Holder<Biome> biome) {
            return switch (this) {
                case PLAIN -> biome.is(Biomes.PLAINS) || biome.is(Biomes.FOREST) || biome.is(Biomes.BIRCH_FOREST);
                case CANYON -> biome.is(BiomeTags.IS_BADLANDS);
                case HIGHLAND -> biome.is(BiomeTags.IS_MOUNTAIN) && !cold(biome);
                case SNOW -> biome.is(BiomeTags.IS_MOUNTAIN) && cold(biome);
                case NETHER -> biome.is(BiomeTags.IS_NETHER);
                case END -> biome.is(BiomeTags.IS_END);
            };
        }
    }

    private static boolean cold(Holder<Biome> b) {
        return b.is(Biomes.FROZEN_PEAKS) || b.is(Biomes.JAGGED_PEAKS) || b.is(Biomes.SNOWY_SLOPES) || b.is(Biomes.GROVE);
    }

    private record Site(ServerLevel world, Zone zone, ChunkPos pos) {}
    private final List<Site> sites = new ArrayList<>();
    private final Random random;
    private final long seed;
    private final String mode;
    private final Block tin, frost;
    private final BiomeManager forecast;
    private int tries, next, lastTick = -1, ticketAt;
    private boolean ticket;
    private Scan scan;

    private OreSurvey(MinecraftServer server, UUID id) {
        ServerLevel world = server.overworld();
        seed = world.getSeed();
        mode = System.getProperty("tas.saveCheck");
        boolean mod = ModList.get().isLoaded("the_ancient_souls");
        SaveCheck.expect(mode.equals(mod ? "ores" : "orebase") && seed == Long.getLong("tas.seedNumber", 77113L),
            "ore profile or seed mismatch");
        tin = ore("tin_ore", mod);
        frost = ore("frost_iron_ore", mod);
        var player = server.getPlayerList().getPlayer(id);
        SaveCheck.expect(player != null && player.serverLevel() == world, "ore player missing");
        player.setGameMode(GameType.SPECTATOR);
        random = new Random(seed ^ 0x51a1e5L);
        forecast = world.getBiomeManager().withDifferentSource(world::getUncachedNoiseBiome);
    }

    private static Block ore(String name, boolean expected) {
        var id = ResourceLocation.fromNamespaceAndPath("the_ancient_souls", name);
        Block block = BuiltInRegistries.BLOCK.getOptional(id).orElse(null);
        SaveCheck.expect((block != null) == expected, "unexpected registry " + id);
        return block;
    }

    // Shortlist by biome alone, without a chunk request or access to ore counts. The two JVMs
    // use the same PRNG sequence regardless of how many ticks the bounded search takes.
    private void locate(MinecraftServer server) {
        var zone = Zone.values()[sites.size() / PER_ZONE];
        long until = System.nanoTime() + 2_000_000L;
        for (int i = 0; i < 64 && System.nanoTime() < until; i++) {
            SaveCheck.expect(++tries <= 100000, "no contiguous ore sample for " + zone);
            var start = new ChunkPos(random.nextInt(1536) - 768, random.nextInt(1536) - 768);
            if (!zone.includes(forecast.getBiome(start.getMiddleBlockPosition(zone.probe)))) continue;
            var candidate = new ArrayList<Site>(PER_ZONE);
            for (int z = -2; z <= 2 && candidate.size() < PER_ZONE; z++) {
                for (int x = -2; x <= 2 && candidate.size() < PER_ZONE; x++) {
                    var pos = new ChunkPos(start.x + (z % 2 == 0 ? x : -x), start.z + z);
                    if (zone.includes(forecast.getBiome(pos.getMiddleBlockPosition(zone.probe))))
                        candidate.add(new Site(server.overworld(), zone, pos));
                }
            }
            if (candidate.size() != PER_ZONE || candidate.stream().anyMatch(c ->
                    sites.stream().anyMatch(s -> s.pos.equals(c.pos)))) continue;
            sites.addAll(candidate);
            System.out.println("TAS_ORE_ZONE " + mode + " " + seed + " " + zone + " near " + start + " tries=" + tries);
            tries = 0;
            if (zone == Zone.SNOW) {
                sites.add(new Site(server.getLevel(Level.NETHER), Zone.NETHER, new ChunkPos(76, -92)));
                sites.add(new Site(server.getLevel(Level.END), Zone.END, new ChunkPos(2, 1)));
            }
            break;
        }
    }

    private boolean advance(MinecraftServer server) {
        int tick = server.getTickCount();
        if (tick == lastTick) return false;
        lastTick = tick;
        if (sites.size() < 4 * PER_ZONE) {
            locate(server);
            return false;
        }
        Site site = sites.get(next);
        var cache = site.world.getChunkSource();
        ChunkPos pos = site.pos;
        // getChunkFuture on the server thread can enter managedBlock. A zero-radius ticket
        // requests one FULL chunk without waiting or enabling entity ticking.
        if (!ticket) {
            cache.addRegionTicket(TICKET, pos, 0, pos);
            ticketAt = tick;
            ticket = true;
            return false;
        }
        boolean release = true;
        try {
            SaveCheck.expect(tick - ticketAt < 1200, "ore chunk not ready " + pos);
            LevelChunk chunk = cache.getChunkNow(pos.x, pos.z);
            if (chunk != null && scan == null) scan = new Scan(site, chunk);
            if (chunk == null || !scan.read(chunk)) {
                release = false;
                return false;
            }
            scan.report(chunk);
            scan = null;
            if (++next != sites.size()) return false;
            System.out.println("TAS_ORE_DONE " + mode + " " + seed + " " + next);
            return true;
        } finally {
            if (release) {
                cache.removeRegionTicket(TICKET, pos, 0, pos);
                ticket = false;
            }
        }
    }

    private final class Scan {
        private final Site site;
        private final BiomeManager biomes;
        private final String biome;
        private final Rare tinStats = new Rare("tin", -16, 64);
        private final Rare frostStats = new Rare("frost", 64, 160);
        private int section, copper, iron, copperBand, ironBand;

        Scan(Site site, LevelChunk chunk) {
            this.site = site;
            // Read the generated chunk's actual biome palette. At a fuzzy biome boundary
            // sample neighbouring quart cells via noise, never by synchronously loading them.
            biomes = site.world.getBiomeManager().withDifferentSource((x, y, z) ->
                (x >> 2) == site.pos.x && (z >> 2) == site.pos.z
                    ? chunk.getNoiseBiome(x, y, z) : site.world.getUncachedNoiseBiome(x, y, z));
            var center = biomes.getBiome(site.pos.getMiddleBlockPosition(site.zone.probe));
            biome = center.unwrapKey().orElseThrow().location().toString();
            SaveCheck.expect(site.zone.includes(center), "unexpected " + biome + " at " + site.pos);
        }

        boolean read(LevelChunk chunk) {
            int end = Math.min(section + 6, chunk.getSectionsCount());
            long until = System.nanoTime() + 2_000_000L;
            do {
                int baseY = chunk.getMinBuildHeight() + 16 * section;
                var data = chunk.getSection(section++);
                if (data.hasOnlyAir()) continue;
                for (int dy = 0; dy < 16; dy++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                    int y = baseY + dy;
                    var block = data.getBlockState(x, dy, z).getBlock();
                    if (block == Blocks.COPPER_ORE || block == Blocks.DEEPSLATE_COPPER_ORE) {
                        copper++;
                        if (y >= 16 && y <= 96) copperBand++;
                    } else if (block == Blocks.IRON_ORE || block == Blocks.DEEPSLATE_IRON_ORE) {
                        iron++;
                        if (y >= 80 && y <= 192) ironBand++;
                    } else if (block == tin) tinStats.add(site.pos.getBlockAt(x, y, z));
                    else if (block == frost) frostStats.add(site.pos.getBlockAt(x, y, z));
                }
            } while (section < end && System.nanoTime() < until);
            return section == chunk.getSectionsCount();
        }

        void report(LevelChunk chunk) {
            System.out.printf(Locale.ROOT, "TAS_ORE %s,%d,%s,%s,%d,%d,%d,%s,%d,%d,%d,%d,%d,%d,%s,%s%n",
                mode, seed, site.world.dimension().location(), site.zone, site.pos.x, site.pos.z,
                site.zone.probe, biome, chunk.getMinBuildHeight(), chunk.getMaxBuildHeight() - 1,
                copper, iron, copperBand, ironBand, tinStats.csv(), frostStats.csv());
        }

        private final class Rare {
            final String name;
            final int low, high;
            int total, min = Integer.MAX_VALUE, max = Integer.MIN_VALUE, outsideHeight, outsideBiome, unexplained;

            Rare(String name, int low, int high) {
                this.name = name;
                this.low = low;
                this.high = high;
            }

            boolean allowed(BlockPos at) {
                var b = biomes.getBiome(at);
                return this == frostStats ? cold(b) : b.is(BiomeTags.IS_OVERWORLD);
            }

            void add(BlockPos at) {
                int y = at.getY();
                total++;
                min = Math.min(min, y);
                max = Math.max(max, y);
                boolean height = y >= low && y <= high, biomeOk = allowed(at);
                if (!height) outsideHeight++;
                if (!biomeOk) outsideBiome++;
                if (height && biomeOk && site.world.dimension() == Level.OVERWORLD) return;
                boolean nearby = possibleOrigin(at);
                if (!nearby) unexplained++;
                System.out.println("TAS_ORE_EDGE " + seed + " " + name + " " + site.world.dimension().location()
                    + " " + at.toShortString() + " " + biomes.getBiome(at).unwrapKey().orElseThrow().location()
                    + " nearby_origin_possible=" + nearby);
            }

            // Placement filters apply to the vein origin. Size 4/6 OreFeature spheres can
            // extend below the lower bound and across a biome seam. This checks only a
            // necessary spatial condition, not proof of the origin of an individual block.
            boolean possibleOrigin(BlockPos at) {
                if (site.world.dimension() != Level.OVERWORLD) return false;
                int span = this == frostStats ? 0 : 1;
                for (int y = Math.max(low, at.getY()); y <= Math.min(high, at.getY() + 3); y++)
                    for (int z = -span; z <= span + 1; z++) for (int x = -span; x <= span + 1; x++)
                        if (allowed(new BlockPos(at.getX()+x, y, at.getZ()+z))) return true;
                return false;
            }

            String csv() {
                return total + "," + (total == 0 ? "" : min) + "," + (total == 0 ? "" : max)
                    + "," + outsideHeight + "," + outsideBiome + "," + unexplained;
            }
        }
    }
}
