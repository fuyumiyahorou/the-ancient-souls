package dev.theancientsouls.check;

import dev.theancientsouls.delve.DelveBoss;
import dev.theancientsouls.delve.DelvePiece;
import dev.theancientsouls.delve.DelveProgress;
import dev.theancientsouls.delve.DelveSite;
import dev.theancientsouls.delve.DelveStructure;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.world.RegionalBiomeSource;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Structure starts and placements are produced by normal chunk generation on both sides of the unlock. */
public final class DelveCheck {
    private static final String KEY = "tas_save_check:delve_";
    private static final RandomSource sample = RandomSource.create(77113);
    private static CompletableFuture<Boolean> work;
    private static int step, attempts;
    private static DelveSite site;

    public static boolean tick(Minecraft mc, boolean reopen) {
        if (work != null) {
            if (!work.isDone()) return false;
            if (work.join()) return true;
            work = null;
        }
        if (mc.screen != null || mc.player.tickCount < 20) return false;
        if (!reopen && step == 12 && !Gallery.finished) {
            Gallery.tick(mc);
            return false;
        }
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        work = server.submit(() -> inspect(server.getPlayerList().getPlayer(id), reopen));
        return false;
    }

    private static boolean inspect(ServerPlayer player, boolean reopen) {
        var level = player.serverLevel();
        expect(level == level.getServer().overworld()
                && SaveCheck.WORLD_LABEL.equals(level.getServer().getWorldData().getLevelName())
                && level.getSeed() == Long.getLong("tas.seedNumber", 77113L)
                && level.getChunkSource().getGenerator().getBiomeSource() instanceof RegionalBiomeSource,
                "wrong delve fixture");
        if (step <= 3) {
            if (!start(player, step, reopen)) return false;
            attempts = 0;
        } else if (step <= 8) {
            // Generate one strip of the 5x5 structure per submission.
            var first = new ChunkPos(site.center().offset(-32, 0, -32));
            for (int i = 0; i < 5; i++) level.getChunk(first.x + step - 4, first.z + i);
        } else if (step <= 11) {
            routes(level, step - 8);
            if (step == 11) {
                var center = site.center();
                player.teleportTo(level, center.getX() + .5, center.getY(), center.getZ() + 2.5, 180, 48);
            }
        } else {
            var progress = DelveProgress.get(level);
            if (step == 12) {
                expect(++attempts <= 200, "arena chunks never entered entity ticking range");
                for (int i = 0; i <= 3; i++) if (!level.isPositionEntityTicking(site.node(1, i))) return false;
                expect(progress.mask(site, 1) == (reopen ? 7 : 0)
                        && progress.mask(site, 2) == 0 && progress.mask(site, 3) == 0, "unexpected room progress");
                expect(guards(level).isEmpty(), "leftover live encounter");
                if (!reopen) {
                    click(player, 3);
                    var direct=guards(level);
                    expect(direct.size()==1 && direct.getFirst() instanceof DelveBoss && progress.mask(site,1)==0,
                            "direct boss access");
                    direct.getFirst().discard();
                } else {
                    click(player, 0);
                    expect(guards(level).isEmpty(), "completed wing respawned");
                }
            } else if (!reopen && step <= 15) {
                int wing = step - 13;
                click(player, wing);
                var pack = guards(level);
                expect(pack.size() == (wing == 2 ? 2 : 1), "wrong guard count for wing " + wing);
                for (var mob : pack) {
                    expect(!(mob instanceof DelveBoss) && mob.hurt(player.damageSources().playerAttack(player), 10000)
                            && !mob.isAlive(), "wing guard did not fall " + mob);
                }
                expect(progress.mask(site, 1) == (2 << wing) - 1, "missing wing completion " + wing);
                System.out.println("TAS_DELVE wing=" + wing + " defeated=" + pack.size());
            } else {
                click(player, 3);
                var pack = guards(level);
                expect(pack.size() == 1 && pack.getFirst() instanceof DelveBoss boss && boss.rank() == 1
                        && boss.home().equals(site.center()), "missing or duplicate first boss " + pack);
                var data = player.getPersistentData();
                if (reopen) {
                    expect(!data.getUUID(KEY + "boss").equals(pack.getFirst().getUUID()), "stale boss identity");
                } else data.putUUID(KEY + "boss", pack.getFirst().getUUID());
                expect(progress.mask(site, 1) == 7, "incomplete boss claimed");
                System.out.println("TAS_DELVE_OK reopen=" + reopen + " mask=7 liveBoss=" + pack.getFirst().getUUID());
                return true;
            }
        }
        step++;
        return false;
    }

    private static void pressure(ServerLevel level, int stage) {
        int from = switch (stage) { case 1 -> 1; case 2 -> 2; default -> 5; };
        int to = switch (stage) { case 1 -> 1; case 2 -> 4; default -> 8; };
        for (int i = from; i <= to; i++) expect(WorldPressure.record(level, "boss", KEY + i, 3), "boss fixture");
        if (stage == 3) for (String category : List.of("special", "elite")) {
            for (int i = 1; i <= 4; i++)
                expect(WorldPressure.record(level, category, KEY + i, 3), "milestone fixture");
        }
    }

    private static boolean start(ServerPlayer player, int stage, boolean reopen) {
        var level = player.serverLevel();
        if (!reopen && stage > 0 && attempts == 0) pressure(level, stage);
        expect(WorldPressure.generationStage(level) == (reopen ? 3 : stage), "wrong pressure for start " + stage);
        var holder = level.registryAccess().registryOrThrow(Registries.STRUCTURE)
                .getHolderOrThrow(ResourceKey.create(Registries.STRUCTURE, DelveStructure.ID));
        var data = player.getPersistentData();
        String key = KEY + "start" + stage;
        if (reopen) expect(data.contains(key), "missing start " + stage);
        expect(++attempts <= 5, "no natural structure at stage " + stage);
        var pos = reopen ? new ChunkPos(data.getLong(key)) : candidate(level, holder);
        var chunk = level.getChunk(pos.x, pos.z);
        var start = chunk.getStartForStructure(holder.value());
        if (reopen && stage==0 && !data.contains(key+"entry")) {
            // Pre-0.56 fixtures deliberately visited an empty start before the first milestone.
            expect(start == null || !start.isValid(), "retrofitted an old empty chunk");
        } else {
            if (!reopen && (start == null || !start.isValid())) {
                System.out.println("TAS_DELVE rejected=" + pos + " stage=" + stage);
                return false;
            }
            expect(start != null && start.isValid() && start.getPieces().getFirst() instanceof DelvePiece,
                    "invalid natural start " + pos);
            var piece = (DelvePiece) start.getPieces().getFirst();
            site = piece.site();
            var entry = piece.entrance();
            expect(site.stage() == Math.max(1,stage) && new ChunkPos(entry).equals(pos)
                    && site.center().getX() == entry.getX() + 24 && site.center().getZ() == entry.getZ() + 24
                    && site.equals(DelveStructure.find(level, entry)), "unfrozen or missing natural site " + pos);
            for (int y = site.center().getY(); y <= entry.getY(); y++)
                expect(chunk.getBlockState(entry.atY(y)).is(Blocks.LADDER), "broken entrance shaft at " + entry.atY(y));
            if (!reopen || stage==0 || data.getBoolean(key+"stairs")) {
                int depth=entry.getY()-site.center().getY();
                expect(depth>=10 && depth<=17,"stair depth "+depth);
                for (int x=-3;x<=6;x++)
                    expect(chunk.getBlockState(entry.offset(x,x-7,2)).is(Blocks.TUFF_BRICK_STAIRS),"upper flight "+x);
                for (int x=-3;x<=depth-14;x++)
                    expect(chunk.getBlockState(entry.offset(x,-14-x,-2)).is(Blocks.TUFF_BRICK_STAIRS),"return flight "+x);
                if (!reopen) data.putBoolean(key+"stairs",true);
            }
            var located = level.getChunkSource().getGenerator().findNearestMapStructure(level,
                    HolderSet.direct(holder), entry, 0, false);
            expect(located != null && new ChunkPos(located.getFirst()).equals(pos), "locate failed " + pos);
            if (!reopen) {
                data.putLong(key + "seed", site.seed());
                data.putLong(key + "entry", entry.asLong());
            } else expect(data.getLong(key + "seed") == site.seed()
                    && data.getLong(key + "entry") == entry.asLong(), "changed layout seed or entry");
        }
        if (reopen) expect(chunk.getInhabitedTime() >= 71000 + stage, "regenerated " + pos);
        else {
            chunk.setInhabitedTime(71000 + stage);
            chunk.setUnsaved(true);
            data.putLong(key, pos.toLong());
        }
        System.out.println("TAS_DELVE reopen=" + reopen + " stage=" + stage + " chunk=" + pos
                + " attempts=" + attempts + " site=" + site);
        return true;
    }

    // Candidate selection reads placement, noise and columns only. It never calls a generation stub.
    private static ChunkPos candidate(ServerLevel level, Holder<Structure> holder) {
        var source = level.getChunkSource();
        var placements = source.getGeneratorState().getPlacementsForStructure(holder);
        expect(placements.size() == 1 && placements.getFirst() instanceof RandomSpreadStructurePlacement,
                "missing delve placement");
        var spread = (RandomSpreadStructurePlacement) placements.getFirst();
        for (int i = 0; i < 768; i++) {
            int u = (step < 2 ? 1 : -1) * (6 + sample.nextInt(30));
            int v = (step % 2 == 0 ? 1 : -1) * (6 + sample.nextInt(30));
            var pos = spread.getPotentialStructureChunk(level.getSeed(), u * spread.spacing(), v * spread.spacing());
            if (!spread.isStructureChunk(source.getGeneratorState(), pos.x, pos.z)
                    || DelveStructure.conflicts(level, pos) || DelveStructure.surfaceConflict(level,pos)) continue;
            int x = pos.getMiddleBlockX(), z = pos.getMiddleBlockZ();
            int y = ground(level, x, z);
            if (y < 66 || y > 120 || !holder.value().biomes().contains(
                    level.getUncachedNoiseBiome(x >> 2, y >> 2, z >> 2))) continue;
            if (Math.abs(ground(level, x, z - 7) - y) > 1) continue;
            boolean safe = true;
            for (int dx : new int[]{-6, 6}) for (int dz : new int[]{-5,0,5})
                if (Math.abs(ground(level, x + dx, z + dz) - y) > 3) safe = false;
            if (!safe) continue;
            for (int dx=-8;dx<=56;dx+=16) for (int dz=-8;dz<=56;dz+=16) {
                int floor=ground(level,x+dx,z+dz);
                if (floor<level.getSeaLevel() || floor<y-8 || floor>y+18) safe=false;
            }
            if (safe) return pos;
        }
        throw new IllegalStateException("no suitable noise sample for stage " + step);
    }

    private static int ground(ServerLevel level, int x, int z) {
        var source = level.getChunkSource();
        return source.getGenerator().getFirstOccupiedHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG,
                level, source.randomState());
    }

    private static void routes(ServerLevel level, int rank) {
        var center = site.floor(rank);
        var queue = new ArrayDeque<BlockPos>();
        var visited = new HashSet<BlockPos>();
        var access = center.offset(rank == 1 ? -24 : rank == 2 ? -27 : -21, 0, -24);
        if (rank > 1) for (int i = 0; i < 8; i++)
            expect(level.getBlockState(access.above(i)).is(Blocks.LADDER), "broken ladder " + access.above(i));
        queue.add(access);
        while (!queue.isEmpty()) {
            var at = queue.removeFirst();
            if (!visited.add(at)) continue;
            for (var direction : Direction.Plane.HORIZONTAL) {
                var next = at.relative(direction);
                if (visited.contains(next) || Math.abs(next.getX() - center.getX()) > 32
                        || Math.abs(next.getZ() - center.getZ()) > 32) continue;
                if (level.getBlockState(next).getCollisionShape(level, next).isEmpty()
                        && level.getBlockState(next.above()).getCollisionShape(level, next.above()).isEmpty()
                        && !level.getBlockState(next.below()).isAir()) queue.add(next);
            }
        }
        for (int wing = 0; wing < 4; wing++) {
            var node = site.node(rank, wing);
            expect(level.getBlockState(node).is(Blocks.LODESTONE) && site.equals(DelveStructure.find(level, node))
                    && visited.contains(node.above()), "missing or unreachable node " + node);
        }
        if (rank < site.stage()) expect(visited.contains(center.offset(rank == 1 ? -27 : -21, 0, -24)),
                "missing descent at floor " + rank);
        System.out.println("TAS_DELVE rank=" + rank + " reachable=" + visited.size() + " lodestones=4");
    }

    private static List<Mob> guards(ServerLevel level) {
        return level.getEntitiesOfClass(Mob.class, new AABB(site.center()).inflate(32, 5, 32),
                mob -> mob.isAlive() && mob.getTags().contains("the_ancient_souls:delve_guard"));
    }

    private static void click(ServerPlayer player, int wing) {
        var node = site.node(1, wing);
        var level = player.serverLevel();
        player.teleportTo(level, node.getX() + .5, node.getY() + 1, node.getZ() + 2.5, 180, 48);
        player.gameMode.useItemOn(player, level, player.getMainHandItem(), InteractionHand.MAIN_HAND,
                new BlockHitResult(node.getCenter().add(0, .5, 0), Direction.UP, node, false));
    }

    /** Fresh launch only. Do not alter any blocks, weather, time or lighting in the measured site. */
    private static final class Gallery {
        private record View(String file, Vec3 eye, float yaw, float pitch, BlockPos floor) {}
        private static CompletableFuture<View> setup;
        private static CompletableFuture<Void> saved;
        private static CameraType camera;
        private static boolean hidden, ready, finished;
        private static double gamma;
        private static int fov, index, ticks, stable;

        static void tick(Minecraft mc) {
            if (camera == null) {
                camera = mc.options.getCameraType();
                hidden = mc.options.hideGui;
                gamma = mc.options.gamma().get();
                fov = mc.options.fov().get();
                mc.getWindow().setWindowed(1280, 720);
                mc.options.setCameraType(CameraType.FIRST_PERSON);
                mc.options.hideGui = true;
                mc.options.gamma().set(.85);
                NeoForge.EVENT_BUS.addListener(Gallery::capture);
            }
            mc.getToasts().clear();
            if (saved != null) {
                if (!saved.isDone()) return;
                saved.join();
                saved = null;
                ticks = stable = 0;
                index++;
            }
            expect(++ticks < 360, "delve view timeout " + index);
            if (ticks == 1) {
                var server = mc.getSingleplayerServer();
                var id = mc.player.getUUID();
                setup = server.submit(() -> prepare(server.getPlayerList().getPlayer(id), index));
                return;
            }
            if (!setup.isDone()) return;
            var view = setup.join();
            if (view == null) {
                mc.options.setCameraType(camera);
                mc.options.hideGui = hidden;
                mc.options.gamma().set(gamma);
                mc.options.fov().set(fov);
                finished = true;
                return;
            }
            mc.options.fov().set(index == 0 ? 50 : 69);
            if (mc.player.getEyePosition().distanceToSqr(view.eye) > .04 || mc.level.isEmptyBlock(view.floor)) {
                ready = false;
                stable = 0;
            } else ready = ++stable >= (index == 0 ? 48 : 18);
        }

        private static void capture(RenderFrameEvent.Post event) {
            if (!ready) return;
            var mc = Minecraft.getInstance();
            if (mc.screen != null || mc.getOverlay() != null || mc.level == null) return;
            ready = false;
            var view = setup.join();
            System.out.println("TAS_DELVE_FRAME " + view);
            var result = new CompletableFuture<Void>();
            saved = result;
            Screenshot.grab(mc.gameDirectory, view.file + ".png", mc.getMainRenderTarget(), message -> {
                if (message.getContents() instanceof TranslatableContents text && text.getKey().equals("screenshot.success"))
                    result.complete(null);
                else result.completeExceptionally(new IllegalStateException(message.getString()));
            });
        }

        private static View prepare(ServerPlayer player, int shot) {
            var level = player.serverLevel();
            if (shot == 0) player.setGameMode(GameType.SPECTATOR);
            var entry = BlockPos.of(player.getPersistentData().getLong(KEY + "start3entry"));
            View view = switch (shot) {
                case 0 -> entrance(player, entry);
                case 1 -> corridor(level);
                case 2 -> room("delve_puzzle", site.center().offset(0, 0, -19), 14);
                case 3 -> room("delve_foundry", site.floor(2).offset(-24, 0, 3), -6);
                case 4 -> observatory(player);
                default -> null;
            };
            if (view == null) {
                player.setGameMode(GameType.SURVIVAL);
                var center = site.center();
                player.teleportTo(level, center.getX() + .5, center.getY(), center.getZ() + 2.5, 180, 48);
            } else player.teleportTo(level, view.eye.x, view.eye.y - player.getEyeHeight(), view.eye.z, view.yaw, view.pitch);
            return view;
        }

        private static View entrance(ServerPlayer player, BlockPos entry) {
            // Trees may remain immediately outside the lodge. Prefer an unobstructed view of the north arch.
            var level = player.serverLevel();
            var target = entry.getBottomCenter().add(0, 1.5, -3.2);
            for (double z : new double[]{-10, -8, -6}) for (int x : new int[]{-4, 4, 0}) {
                var eye = entry.getBottomCenter().add(x, 5.5, z);
                if (!level.isEmptyBlock(BlockPos.containing(eye))
                        || level.clip(new ClipContext(eye, target, ClipContext.Block.VISUAL,
                        ClipContext.Fluid.NONE, player)).getType() != HitResult.Type.MISS) continue;
                return new View("delve_entry", eye, (float)Math.toDegrees(Math.atan2(x, -z)),
                        (float)Math.toDegrees(Math.atan2(3.5, Math.hypot(x, z))), entry);
            }
            return new View("delve_entry", entry.getBottomCenter().add(0, 2, -3.5), 0, 5, entry);
        }

        private static View room(String file, BlockPos at, float pitch) {
            return new View(file, at.getBottomCenter().add(0, 1.8, 0), 180, pitch, at.below());
        }

        private static View observatory(ServerPlayer player) {
            var level = player.serverLevel();
            var center = site.floor(3).offset(-24, 0, 0);
            var eye = center.south(3).getBottomCenter().add(0, 1.6, 0);
            var lamp = center.above(3);
            var sight = level.clip(new ClipContext(eye, lamp.getCenter(), ClipContext.Block.VISUAL,
                    ClipContext.Fluid.NONE, player));
            expect(level.getBlockState(lamp).is(Blocks.PEARLESCENT_FROGLIGHT)
                    && sight.getType() == HitResult.Type.BLOCK && sight.getBlockPos().equals(lamp),
                    "observatory canopy hidden by " + sight.getBlockPos());
            return new View("delve_stars", eye, 180, -14, center.south(3).below());
        }

        private static View corridor(ServerLevel level) {
            for (int x = -28; x <= 28; x += 4) for (int z = -28; z <= 28; z += 4) {
                var at = site.center().offset(x, 0, z);
                if (!level.getBlockState(at.below()).is(Blocks.MAGENTA_GLAZED_TERRACOTTA)) continue;
                for (var d : Direction.Plane.HORIZONTAL) {
                    if (!level.getBlockState(at.relative(d, 4).below()).is(Blocks.MAGENTA_GLAZED_TERRACOTTA)
                            || !level.getBlockState(at.relative(d, 8).below()).is(Blocks.MAGENTA_GLAZED_TERRACOTTA)) continue;
                    int n = 0;
                    while (n <= 8 && level.isEmptyBlock(at.relative(d, n).above())) n++;
                    if (n > 8) return new View("delve_maze", at.getBottomCenter().add(0, 1.8, 0),
                            d.toYRot(), 6, at.below());
                }
            }
            throw new IllegalStateException("no three-marker passage");
        }
    }
}
