package dev.theancientsouls.check;

import dev.theancientsouls.ecology.RedcragDrake;
import dev.theancientsouls.landmarks.DrakeDen;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Sample all rolls near spawn. Keep the targeted historical ridge separate from prevalence estimates. */
final class DenSurvey {
    private static final String TAG = "tas_den_survey";
    private static final boolean RIDGE = Boolean.getBoolean("tas.denRidge");
    private static final ChunkPos KNOWN_SURFACE = new ChunkPos(49,152);
    private static final int SIDE = 9, CELLS = SIDE * SIDE, BATCH = 9;
    private static final TicketType<ChunkPos> TICKET =
            TicketType.create("tas_save_check:dens", Comparator.comparingLong(ChunkPos::toLong), 1250);
    private static final List<Direction> MOUTHS = List.of(Direction.SOUTH, Direction.NORTH, Direction.EAST);
    private static CompletableFuture<Boolean> pending;
    private static DenSurvey survey;

    static boolean tick(Minecraft mc, boolean reopen) {
        if (pending != null) {
            if (!pending.isDone()) return false;
            if (pending.join()) return true;
        }
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        pending = server.submit(() -> {
            var player = server.getPlayerList().getPlayer(id);
            expect(player != null && player.serverLevel() == server.overworld(), "missing den observer");
            if (survey == null) survey = new DenSurvey(player, reopen);
            return survey.advance(player);
        });
        return false;
    }

    private final ServerLevel level;
    private final long seed;
    private final boolean reopen;
    private final String context;
    private final List<ChunkPos> samples = new ArrayList<>();
    private final Set<ChunkPos> mountains = new HashSet<>(), caves = new HashSet<>();
    private final CompoundTag snapshot = new CompoundTag();
    private CompletableFuture<?> diskCheck;
    private int next, diskChecked, requested = -1, lastTick = -1;
    private int commonCandidates, commonChunks, surfaceGuards, deepGuards, vacantRolls;
    private int high, openings, surfaceStructures, deepStructures, displaced;

    private DenSurvey(ServerPlayer player, boolean reopen) {
        this.reopen = reopen;
        level = player.serverLevel();
        seed = level.getSeed();
        expect(seed == Long.getLong("tas.seedNumber", 77113L) && level.dimension() == Level.OVERWORLD
                && level.getDifficulty() == Difficulty.HARD, "wrong den world or difficulty");
        player.setGameMode(GameType.SPECTATOR);
        var spawn = level.getSharedSpawnPos();
        var origin = region(RIDGE ? KNOWN_SURFACE : new ChunkPos(spawn));
        context = " area=" + (RIDGE ? "ridge" : "spawn") + " seed=" + seed + " reopen=" + reopen + " preset="
                + level.getChunkSource().getGenerator().getClass().getSimpleName();
        // Snake through complete 6x6 regions. Each has one roll per kind, sometimes in the same chunk.
        for (int row = 0; row < SIDE; row++) for (int col = 0; col < SIDE; col++) {
            int rx = origin.x + ((row & 1) == 0 ? col : SIDE - 1 - col) - SIDE / 2;
            int rz = origin.z + row - SIDE / 2;
            int surface = 0, deep = 0;
            for (int u = 0; u < 6; u++) for (int v = 0; v < 6; v++) {
                var pos = new ChunkPos(6 * rx + u, 6 * rz + v);
                boolean a = DrakeDen.candidate(seed, pos.x, pos.z, false);
                boolean b = DrakeDen.candidate(seed, pos.x, pos.z, true);
                if (!a && !b) continue;
                expect(u > 0 && u < 5 && v > 0 && v < 5, "roll in den region margin " + pos);
                if (a) surface++;
                if (b) deep++;
                if (a && b) commonCandidates++;
                samples.add(pos);
            }
            expect(surface == 1 && deep == 1, "unexpected den rolls in region " + rx + "," + rz);
            samples.add(new ChunkPos(6 * rx, 6 * rz + 3)); // Fixed negative control on the west boundary.
        }
        var plan = new CompoundTag();
        plan.putLong("seed", seed);
        plan.putLong("origin", origin.toLong());
        plan.putString("generator", level.getChunkSource().getGenerator().getClass().getName());
        plan.putInt("cells", CELLS);
        plan.putInt("surfaceCandidates", CELLS);
        plan.putInt("deepCandidates", CELLS);
        plan.putInt("controls", CELLS);
        plan.putInt("checkedChunks", samples.size());
        plan.putLongArray("chunks", samples.stream().mapToLong(ChunkPos::toLong).toArray());
        snapshot.put("plan", plan);
        if (reopen) expect(plan.equals(player.getPersistentData().getCompound(TAG).getCompound("plan")),
                "missing or changed den sampling plan");
        System.out.println("TAS_DEN_PLAN" + context + " spawnX=" + spawn.getX() + " spawnZ=" + spawn.getZ()
                + " cells=" + CELLS + " surfaceCandidates=" + CELLS + " deepCandidates=" + CELLS
                + " controls=" + CELLS + " chunks=" + samples.size());
    }

    private static ChunkPos region(ChunkPos pos) {
        return new ChunkPos(Math.floorDiv(pos.x, 6), Math.floorDiv(pos.z, 6));
    }

    // Check every saved FULL chunk before requesting any survey tickets. A missing file must never
    // be repaired by normal generation and then mistaken for a successful persistence check.
    private boolean diskReady() {
        if (diskCheck != null) {
            if (!diskCheck.isDone()) return false;
            diskCheck.join();
            diskCheck = null;
        }
        if (diskChecked == samples.size()) return true;
        int end = Math.min(diskChecked + BATCH, samples.size());
        var reads = new ArrayList<CompletableFuture<Void>>();
        for (var pos : samples.subList(diskChecked, end)) {
            reads.add(level.getChunkSource().chunkMap.read(pos).thenAccept(result -> {
                expect(result.isPresent(), "missing saved den chunk " + pos);
                var tag = result.orElseThrow();
                expect(tag.getInt("xPos") == pos.x && tag.getInt("zPos") == pos.z
                        && ChunkStatus.byName(tag.getString("Status")) == ChunkStatus.FULL,
                        "incomplete saved den chunk " + pos);
            }));
        }
        diskCheck = CompletableFuture.allOf(reads.toArray(CompletableFuture<?>[]::new));
        diskChecked = end;
        return false;
    }

    private boolean advance(ServerPlayer player) {
        int now = level.getServer().getTickCount();
        if (lastTick == now) return false;
        lastTick = now;
        if (reopen && !diskReady()) return false;
        var source = level.getChunkSource();
        var batch = samples.subList(next, Math.min(next + BATCH, samples.size()));
        // Keep at most nine FULL tickets. Wait for tracked entities even for expected empty sites.
        if (requested < 0) {
            for (var pos : batch) source.addRegionTicket(TICKET, pos, 0, pos);
            requested = now;
            return false;
        }
        boolean release = true;
        try {
            expect(now - requested < 1200, "den batch timeout " + batch);
            for (var pos : batch) {
                if (source.getChunkNow(pos.x, pos.z) == null || !level.areEntitiesLoaded(pos.toLong())) {
                    release = false;
                    return false;
                }
            }
            for (var pos : batch) inspect(source.getChunkNow(pos.x, pos.z));
            next += batch.size();
            requested = -1;
            if (next < samples.size()) return false;
            if (reopen) expect(snapshot.equals(player.getPersistentData().getCompound(TAG)),
                    "den sample, marker, biome or resident changed on reopen");
            else player.getPersistentData().put(TAG, snapshot);
            int both = (int) mountains.stream().filter(caves::contains).count();
            System.out.println("TAS_DEN_SUMMARY" + context + " cells=" + CELLS + " areaChunks=" + CELLS * 36
                    + " checkedChunks=" + next + " controls=" + CELLS + " surfaceCandidates=" + CELLS
                    + " deepCandidates=" + CELLS + " sharedCandidates=" + commonCandidates
                    + " surfaceFound=" + mountains.size() + " deepFound=" + caves.size()
                    + " bothTypes=" + (!mountains.isEmpty() && !caves.isEmpty()) + " bothCells=" + both
                    + " bothChunks=" + commonChunks + " surfaceGuards=" + surfaceGuards + " deepGuards=" + deepGuards
                    + " rolledButVacant=" + vacantRolls + " surfaceStructures=" + surfaceStructures
                    + " deepStructures=" + deepStructures + " surfacePost94=" + high + " deepPostOpening=" + openings
                    + " originalAnchor=" + (mountains.size()-displaced) + " adjustedAnchor=" + displaced
                    + " verifiedOnReopen=" + (reopen ? next : 0));
            return true;
        } finally {
            if (release) for (var pos : batch) source.removeRegionTicket(TICKET, pos, 0, pos);
        }
    }

    private void inspect(LevelChunk chunk) {
        var pos = chunk.getPos();
        boolean surface = DrakeDen.candidate(seed, pos.x, pos.z, false);
        boolean deep = DrakeDen.candidate(seed, pos.x, pos.z, true);
        boolean structure = chunk.hasAnyStructureReferences();
        // These are observations after decoration, not an attempted reconstruction of rejected layouts.
        int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, 8, 8) + 1;
        var top = pos.getMiddleBlockPosition(y);
        int mouthY = 0;
        if (deep) for (int h = -10; h >= -48; h--) {
            if (opening(pos.getMiddleBlockPosition(h), 6) != null) {
                mouthY = h;
                break;
            }
        }
        if (surface && y >= 94) high++;
        if (deep && mouthY != 0) openings++;
        if (surface && structure) surfaceStructures++;
        if (deep && structure) deepStructures++;
        String a = "none", b = "none";
        for (var at : chunk.getBlockEntitiesPos()) {
            if (!chunk.getBlockState(at).is(Blocks.BARREL)
                    || !(chunk.getBlockEntity(at) instanceof BarrelBlockEntity barrel)) continue;
            var marker = barrel.getPersistentData().getString(DrakeDen.MARKER);
            if (marker.isEmpty()) continue;
            boolean underground = marker.equals("deep");
            expect((underground ? deep : marker.equals("surface") && surface) && !structure,
                    "den outside candidate or in structure " + at);
            var center = at.offset(-4,0,-2);
            var delta = center.subtract(pos.getMiddleBlockPosition(at.getY()));
            int dx = delta.getX(), dz = delta.getZ();
            boolean shifted = dx != 0 || dz != 0;
            expect(at.equals(DrakeDen.supplies(center)) && (underground ? !shifted
                    : dx >= -2 && dx <= 1 && dz >= -2 && dz <= 1), "off-center den " + at);
            if (!underground) {
                if (shifted) displaced++;
                System.out.println("TAS_DEN_ANCHOR" + context + " cell=" + region(pos) + " chunk=" + pos
                        + " center=" + center.toShortString() + " shift=" + delta.toShortString()
                        + " mode=" + (shifted ? "adjacent" : "original"));
                if (shifted) snapshot.putLong("offset_" + pos.toLong(),center.asLong());
                for (var probeAt : BlockPos.betweenClosed(center.offset(-6,-2,-3),center.offset(0,1,3))) {
                    var state = chunk.getBlockState(probeAt);
                    expect(!state.is(net.minecraft.tags.BlockTags.LOGS) && !state.is(net.minecraft.tags.BlockTags.LEAVES)
                            && !state.ignitedByLava(level,probeAt,Direction.UP),"unsafe den vent " + probeAt);
                }
                for (int x=-5;x<=5;x++) for (int z=-5;z<=5;z++) {
                    if (Math.abs(x)+Math.abs(z)>7) continue;
                    var base = center.offset(x,-3,z);
                    expect(new ChunkPos(base).equals(pos) && chunk.getBlockState(base).isFaceSturdy(level,base,Direction.UP),
                            "unsupported shelf " + base);
                }
                if (shifted) expect(chunk.getBlockState(center.offset(-4,3,-2)).is(Blocks.RED_SANDSTONE),
                        "missing red crown " + center);
            }
            expect((underground ? caves : mountains).add(region(pos)), "duplicate den " + at);
            var result = verify(center, underground);
            if (underground) b = result;
            else a = result;
        }
        if (!a.equals("none") && !b.equals("none")) commonChunks++;
        if (RIDGE && seed==77113L && pos.equals(KNOWN_SURFACE) && !Boolean.getBoolean("tas.ranges"))
            expect(a.startsWith("95,") && !a.endsWith(",empty"), "missing historical natural den or resident " + a);
        snapshot.putString(Long.toString(pos.toLong()), a + "/" + b);
        var probe = DrakeDen.inspectSurface(level,chunk);
        var why = probe.reason();
        expect((why == DrakeDen.SurfaceReason.NOT_CANDIDATE) == !surface
                && (why == DrakeDen.SurfaceReason.EXISTING) == !a.equals("none")
                && (why == DrakeDen.SurfaceReason.STRUCTURE) == (surface && structure),
                "inconsistent surface diagnosis " + pos + " " + probe);
        String obstruction = probe.obstacle() == null ? "none" :
                net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(chunk.getBlockState(probe.obstacle()).getBlock()).toString();
        System.out.println("TAS_DEN_SAMPLE" + context + " cx=" + pos.x + " cz=" + pos.z + " surface=" + surface
                + " deep=" + deep + " structure=" + structure + " postSurfaceY=" + y + " biome=" + biome(top)
                + " postCheck=" + why + " feetY=" + (probe.feet()==null ? "none" : probe.feet().getY())
                + " obstruction=" + obstruction + " postLipY=" + (mouthY == 0 ? "none" : mouthY) + " surfaceSite=" + a + " deepSite=" + b);
    }

    private String biome(BlockPos at) {
        return level.getBiome(at).unwrapKey().orElseThrow().location().toString();
    }

    private Direction opening(BlockPos center, int from) {
        for (var side : MOUTHS) {
            boolean clear = true;
            for (int i = 7; i >= from; i--) {
                var at = center.relative(side, i);
                if (!level.isEmptyBlock(at) || !level.isEmptyBlock(at.above())
                        || !level.getBlockState(at.below()).isFaceSturdy(level, at.below(), Direction.UP)) {
                    clear = false;
                    break;
                }
            }
            if (clear) return side;
        }
        return null;
    }

    private String verify(BlockPos center, boolean deep) {
        int y = center.getY();
        expect(deep ? y >= -48 && y <= -10 && !level.getBiome(center).is(Biomes.DEEP_DARK) : y >= 94,
                "den outside generation band " + center);
        var mouth = deep ? opening(center, 1) : null;
        expect(!deep || mouth != null, "sealed deep den " + center);
        expect(level.getBlockState(center.offset(-3, -2, 0)).is(Blocks.LAVA)
                && level.getBlockState(center.offset(2, 1, -3)).is(Blocks.BONE_BLOCK), "den incomplete " + center);
        var residents = level.getEntitiesOfClass(RedcragDrake.class, new AABB(center).inflate(24),
                drake -> drake.nest().equals(center));
        var pos = new ChunkPos(center);
        boolean roll = DrakeDen.occupied(seed, pos.x, pos.z, deep);
        expect(residents.size() <= (roll ? 1 : 0), "unexpected residents " + center);
        String guard = "empty";
        if (!residents.isEmpty()) {
            var drake = residents.getFirst();
            expect(drake.isAlive() && drake.denWatcher() == deep && drake.isPersistenceRequired(),
                    "bad resident " + center);
            guard = drake.getUUID().toString();
            if (deep) deepGuards++;
            else surfaceGuards++;
        } else if (roll) vacantRolls++; // Generation can fail to insert the resident. Never infer one from the roll.
        System.out.println("TAS_DEN_FOUND" + context + " kind=" + (deep ? "deep" : "surface")
                + " x=" + center.getX() + " y=" + y + " z=" + center.getZ() + " biome=" + biome(center)
                + " mouth=" + (deep ? mouth : "open") + " roll=" + roll + " guard=" + guard);
        return y + "," + biome(center) + "," + guard;
    }
}
