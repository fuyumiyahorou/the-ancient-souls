package dev.theancientsouls.check;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FeatureSorter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.RarityFilter;
import net.minecraft.world.phys.Vec3;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Observe natural decoration only. A removed rib and its intact surroundings must survive a restart. */
final class BridgeSurvey {
    private static final String SITE = "tas_bridge_site";
    private static final int LIMIT = 160;
    private static final List<ChunkPos> candidates = new ArrayList<>();
    private static int phase, ticks, index, seen;
    private static CompletableFuture<Boolean> job;
    private static CompletableFuture<Void> photo;
    private static Span span;
    private static long seed;

    private BridgeSurvey() {}

    static boolean tick(Minecraft mc, boolean reopen) {
        if (job != null) {
            if (!job.isDone()) return false;
            boolean done = job.join();
            job = null;
            if (done) {
                if (reopen || phase == 2) return true;
                phase = 1;
                ticks = 0;
            }
        }
        if (mc.screen != null) return false;
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        if (phase == 0) {
            if (++ticks < 24) return false;
            if (ticks == 24 && !reopen) {
                mc.options.setCameraType(CameraType.FIRST_PERSON);
                mc.options.hideGui = true;
                mc.options.gamma().set(1.0);
                mc.options.fov().set(61);
                mc.getWindow().setWindowed(1440, 810);
            }
            job = server.submit(() -> survey(server.getPlayerList().getPlayer(id), reopen));
        } else if (phase == 1) {
            mc.getToasts().clear();
            expect(++ticks < 600, "no rendered bridge at " + span);
            if (ticks < 100 || mc.level.dimension() != Level.NETHER
                    || !mc.level.getChunkSource().hasChunk(span.start.getX() >> 4, span.start.getZ() >> 4)
                    || !rib(mc.level.getBlockState(span.middle()), span.along.getAxis())) return false;
            if (photo == null) {
                photo = new CompletableFuture<>();
                Screenshot.grab(mc.gameDirectory, "basalt_bridge_" + seed + ".png", mc.getMainRenderTarget(), message -> {
                    if (message.getContents() instanceof TranslatableContents t && t.getKey().equals("screenshot.success"))
                        photo.complete(null);
                    else photo.completeExceptionally(new IllegalStateException(message.getString()));
                });
            } else if (photo.isDone()) {
                photo.join();
                phase = 2;
                job = server.submit(() -> remove(server.getPlayerList().getPlayer(id)));
            }
        }
        return false;
    }

    // Mirror the generator's step ordering and rarity roll, never its feature writes. A compact
    // spiral reuses neighboring decoration work. Noise probes do not request chunks.
    private static void shortlist(ServerLevel nether) {
        var generator = nether.getChunkSource().getGenerator();
        var ordered = FeatureSorter.buildFeaturesPerStep(List.copyOf(generator.getBiomeSource().possibleBiomes()),
                biome -> generator.getBiomeGenerationSettings(biome).features(), true);
        int step = GenerationStep.Decoration.TOP_LAYER_MODIFICATION.ordinal();
        var key = ResourceLocation.fromNamespaceAndPath("the_ancient_souls", "basalt_bridge");
        var placed = nether.registryAccess().registryOrThrow(Registries.PLACED_FEATURE).get(key);
        int feature = ordered.get(step).features().indexOf(placed);
        expect(feature >= 0 && placed.placement().size() == 1 && placed.placement().getFirst() instanceof RarityFilter,
                "unexpected bridge placement " + key);
        var filter = placed.placement().getFirst();
        var context = new PlacementContext(nether, generator, Optional.of(placed));
        var random = new WorldgenRandom(new XoroshiroRandomSource(seed));
        for (int r = 0; r <= 96 && candidates.size() < LIMIT; r++) {
            for (int x = -r; x <= r; x++) for (int z = -r; z <= r; z++) {
                if (Math.max(Math.abs(x), Math.abs(z)) != r) continue;
                var at = new ChunkPos(x,z);
                var origin = at.getBlockAt(0,nether.getMinBuildHeight(),0);
                random.setFeatureSeed(random.setDecorationSeed(seed, origin.getX(), origin.getZ()), feature, step);
                if (filter.getPositions(context, random, origin).findAny().isEmpty()) continue;
                if (nether.getUncachedNoiseBiome(x*4+2,8,z*4+2).is(Biomes.BASALT_DELTAS)
                        || nether.getUncachedNoiseBiome(x*4+2,17,z*4+2).is(Biomes.BASALT_DELTAS))
                    candidates.add(at);
            }
        }
        System.out.println("TAS_BRIDGE_SEARCH seed=" + seed + " feature=" + feature + " candidates=" + candidates.size());
    }

    private static boolean survey(ServerPlayer player, boolean reopen) {
        expect(player != null, "missing bridge observer");
        var nether = player.server.getLevel(Level.NETHER);
        expect(nether != null, "missing Nether");
        seed = nether.getSeed();
        if (reopen) {
            var saved = player.getPersistentData().getCompound(SITE);
            expect(saved.contains("removed") && saved.getLong("seed") == seed, "missing saved bridge site");
            span = new Span(BlockPos.of(saved.getLong("start")), saved.getBoolean("east") ? Direction.EAST : Direction.SOUTH,
                    saved.getInt("length"), saved.getInt("rise"));
            expect(span.middle().asLong() == saved.getLong("removed")
                    && span.matches(nether.getChunkAt(span.start), true), "bridge restored or banks changed " + span);
            System.out.println("TAS_BRIDGE_AUDIT seed=" + seed + " " + span + " removed=" + span.middle() + " air=true");
            return true;
        }
        if (candidates.isEmpty()) {
            player.setGameMode(GameType.SPECTATOR);
            shortlist(nether);
        }
        expect(index < candidates.size() && index < LIMIT, "no visible natural basalt bridge after " + index + " chunks");
        var pos = candidates.get(index++);
        var chunk = nether.getChunk(pos.x, pos.z);
        if (index % 16 == 0) System.out.println("TAS_BRIDGE_PROGRESS generated=" + index + " matched=" + seen);
        var ribs = new ArrayList<BlockPos>();
        chunk.findBlocks(state -> state.is(Blocks.BASALT)
                && state.getValue(RotatedPillarBlock.AXIS).isHorizontal(), (at, state) -> ribs.add(at.immutable()));
        for (var at : ribs) {
            var axis = chunk.getBlockState(at).getValue(RotatedPillarBlock.AXIS);
            var along = axis == Direction.Axis.X ? Direction.EAST : Direction.SOUTH;
            var start = at.relative(along,-1);
            if (!inside(chunk,start) || !rib(chunk.getBlockState(start),Direction.Axis.Y)) continue;
            int length = 2;
            while (length < 8 && inside(chunk,start.relative(along,length))
                    && rib(chunk.getBlockState(start.relative(along,length)),axis)) length++;
            for (int rise = 1; rise <= 3; rise++) {
                var candidate = new Span(start,along,length+1,rise);
                if (!candidate.matches(chunk,false)) continue;
                seen++;
                var eye = candidate.view(chunk);
                if (eye == null) continue;
                span = candidate;
                Vec3 view = span.center().subtract(eye);
                player.teleportTo(nether, eye.x, eye.y-player.getEyeHeight(), eye.z,
                        (float)Math.toDegrees(Math.atan2(-view.x,view.z)),
                        (float)Math.toDegrees(Math.atan2(-view.y,view.horizontalDistance())));
                System.out.println("TAS_BRIDGE_FOUND seed=" + seed + " " + span + " generated=" + index
                        + " matched=" + seen + " eye=" + eye + " supports=4 clear=3");
                return true;
            }
        }
        return false;
    }

    private static boolean inside(LevelChunk chunk, BlockPos at) {
        return chunk.getPos().x == at.getX() >> 4 && chunk.getPos().z == at.getZ() >> 4;
    }

    private static boolean rib(BlockState state, Direction.Axis axis) {
        return state.is(Blocks.BASALT) && state.getValue(RotatedPillarBlock.AXIS) == axis;
    }

    private record Span(BlockPos start, Direction along, int length, int rise) {
        BlockPos middle() { return start.relative(along,length / 2); }
        Vec3 center() { return start.getCenter().lerp(start.relative(along,length-1).getCenter(), .5).add(0,.35,0); }

        // In the deltas vanilla columns are upright. Demand the horizontal spine, both
        // vertical end columns, tapered underside, source channel and two solid landings.
        boolean matches(LevelChunk chunk, boolean removed) {
            if (length < 3 || length > 8 || rise < 1 || rise > 3) return false;
            for (int i = -2; i <= length + 1; i++) {
                var deck = start.relative(along,i);
                if (!inside(chunk,deck) || !chunk.getNoiseBiome(deck.getX() >> 2,deck.getY() >> 2,deck.getZ() >> 2)
                        .is(Biomes.BASALT_DELTAS)) return false;
                for (int dy = 1; dy <= 3; dy++) if (!chunk.getBlockState(deck.above(dy)).isAir()) return false;
                if (i < 0 || i >= length) {
                    for (int d = 0; d <= rise+1; d++) {
                        var bank = chunk.getBlockState(deck.below(d));
                        if (d == 0 && (i == -2 || i == length+1) && bank.isAir()) continue;
                        if (!bank.is(Blocks.BASALT) && !bank.is(Blocks.BLACKSTONE) && !bank.is(Blocks.NETHERRACK)) return false;
                    }
                    continue;
                }
                int edge = Math.min(i,length-1-i);
                var block = chunk.getBlockState(deck);
                if (removed && deck.equals(middle()) ? !block.isAir()
                        : !rib(block,edge == 0 ? Direction.Axis.Y : along.getAxis())) return false;
                for (int d = 1; d < rise; d++) {
                    var lower = chunk.getBlockState(deck.below(d));
                    if (d < rise-edge ? !rib(lower,Direction.Axis.Y) : !lower.isAir()) return false;
                }
                var lava = chunk.getBlockState(deck.below(rise));
                if (!lava.is(Blocks.LAVA) || !lava.getFluidState().isSource()) return false;
            }
            return true;
        }

        // Require clear sight to both ends and the middle. Prefer the open side of
        // the channel, with actual visible lava, rather than cutting away scenery.
        Vec3 view(LevelChunk chunk) {
            Vec3 forward = Vec3.atLowerCornerOf(along.getNormal());
            Vec3 right = Vec3.atLowerCornerOf(along.getClockWise().getNormal());
            Vec3 best = null;
            int bestScore = -1;
            for (int side : new int[]{1,-1}) for (double skew : new double[]{.45,-.45,0}) {
                for (double slope : new double[]{.52,.84,1.3}) {
                    double distance = (length + 2.5) * .77 / Math.sqrt(1 + slope*slope);
                    Vec3 eye = center().add(right.scale(distance*side)).add(forward.scale(distance*skew))
                            .add(0, distance*slope, 0);
                    int score = 0;
                    for (int i = 0; i < length; i++) {
                        var at = start.relative(along,i);
                        if (!clear(chunk,eye,at.getCenter().add(0,.63,0))) { score = -1; break; }
                        for (int width = 1; width <= 3; width++) {
                            var waterline = at.relative(along.getClockWise(),side*width).below(rise);
                            if (inside(chunk, waterline) && chunk.getBlockState(waterline).is(Blocks.LAVA)
                                    && clear(chunk,eye,waterline.getCenter().add(0,.52,0))) score++;
                        }
                    }
                    if (score > bestScore) { best = eye; bestScore = score; }
                }
            }
            return best;
        }
    }

    private static boolean clear(LevelChunk chunk, Vec3 eye, Vec3 target) {
        int steps = (int)Math.ceil(eye.distanceTo(target) * 5);
        for (int i = 0; i <= steps; i++) {
            var at = BlockPos.containing(eye.lerp(target,i/(double)steps));
            if (!inside(chunk,at) || !chunk.getBlockState(at).isAir()) return false;
        }
        return true;
    }

    private static boolean remove(ServerPlayer player) {
        expect(player != null && player.level().dimension() == Level.NETHER, "missing Nether observer");
        var chunk = player.serverLevel().getChunkAt(span.start);
        expect(span.matches(chunk,false), "bridge changed before removal");
        var removed = span.middle();
        var stand = removed.relative(span.along,-1);
        player.teleportTo(player.serverLevel(),stand.getX()+.5,stand.getY()+1,stand.getZ()+.5,0,45);
        player.setGameMode(GameType.CREATIVE);
        expect(player.gameMode.destroyBlock(removed) && span.matches(chunk,true), "single bridge rib removal");
        player.setGameMode(GameType.SPECTATOR);
        var saved = new CompoundTag();
        saved.putLong("seed",seed);
        saved.putLong("start",span.start.asLong());
        saved.putBoolean("east",span.along == Direction.EAST);
        saved.putInt("length",span.length);
        saved.putInt("rise",span.rise);
        saved.putLong("removed",removed.asLong());
        player.getPersistentData().put(SITE,saved);
        System.out.println("TAS_BRIDGE_REMOVED " + removed + " lava_sources=" + span.length);
        return true;
    }
}
