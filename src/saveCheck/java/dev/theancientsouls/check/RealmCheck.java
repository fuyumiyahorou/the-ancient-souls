package dev.theancientsouls.check;

import dev.theancientsouls.delve.DelveBoss;
import dev.theancientsouls.delve.DelveProgress;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.realms.RealmPiece;
import dev.theancientsouls.realms.RealmSite;
import dev.theancientsouls.realms.RealmStructure;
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
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.common.NeoForge;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Survey before travel, since first-time player dimension changes can themselves promote a world. */
public final class RealmCheck {
    private record Realm(String name, ResourceKey<Level> dimension) {}
    private static final List<Realm> REALMS = List.of(
            new Realm("tide_sanctum", Level.OVERWORLD), new Realm("ember_citadel", Level.NETHER),
            new Realm("astral_court", Level.END));
    private static final String KEY = "tas_save_check:realms_";
    private static final RealmSite[] sites = new RealmSite[3];
    private static final RandomSource random = RandomSource.create(77113);
    private static CompletableFuture<Boolean> work;
    private static int starts, attempts, region, phase, waiting;
    private static Vec3 home;
    private static boolean watching, returning;
    private static int stableHome, returnTicks;
    private static volatile int guided = -1;

    public static boolean tick(Minecraft mc, boolean reopen) {
        if (!watching) {
            NeoForge.EVENT_BUS.addListener(RealmCheck::guideMessage);
            watching = true;
        }
        if (work != null) {
            if (!work.isDone()) return false;
            returning = work.join();
            work = null;
        }
        // The server can finish a teleport before the integrated client processes respawn,
        // abilities, chunk data and the new position. Keep the local connection open through that handoff.
        if (returning) {
            expect(++returnTicks < 320, "realm return not synchronized " + mc.level.dimension()
                    + " player=" + mc.player.position() + " expected=" + home);
            if (mc.screen != null || mc.level.dimension() != Level.OVERWORLD || !mc.player.isAlive()
                    || mc.gameMode == null || mc.gameMode.getPlayerMode() != GameType.SURVIVAL
                    || mc.player.getAbilities().flying || mc.player.getAbilities().instabuild
                    || !mc.level.hasChunkAt(BlockPos.containing(home)) || mc.player.position().distanceToSqr(home) > .25) {
                stableHome = 0;
                return false;
            }
            if (++stableHome < 20) return false;
            System.out.println("TAS_REALMS_OK reopen=" + reopen + " realms=3 markers=6 living=true stable=" + stableHome
                    + " mode=survival home=" + mc.player.position());
            return true;
        }
        if (mc.screen != null || mc.player.tickCount < 10) return false;
        if (Shots.view != null && !Shots.tick(mc)) return false;
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        work = server.submit(() -> inspect(server.getPlayerList().getPlayer(id), reopen));
        return false;
    }

    private static boolean inspect(ServerPlayer player, boolean reopen) {
        var server = player.serverLevel().getServer();
        expect(SaveCheck.WORLD_LABEL.equals(server.getWorldData().getLevelName()), "foreign realm fixture");
        if (home == null) {
            expect(player.serverLevel() == server.overworld(), "fixture was not saved in the overworld");
            home = player.position();
        }
        if (starts < 6) {
            if (survey(player, reopen)) {
                starts++;
                attempts = 0;
            }
            return false;
        }
        if (region == 3) {
            if (phase == 0) {
                player.setGameMode(GameType.SPECTATOR);
                player.teleportTo(server.overworld(), home.x, home.y, home.z, 0, 0);
                phase++;
                return false;
            }
            expect(player.serverLevel() == server.overworld() && player.isAlive(), "return failed");
            player.setGameMode(GameType.SURVIVAL);
            return true;
        }
        var site = sites[region];
        var level = server.getLevel(site.dimension());
        var progress = DelveProgress.get(level);
        switch (phase) {
            case 0 -> {
                player.setGameMode(GameType.SPECTATOR);
                var entry = site.entrance();
                player.teleportTo(level, entry.getX() + .5, entry.getY() + 1, entry.getZ() - 3.5, 0, 0);
                expect(player.serverLevel() == level, "wrong realm " + site);
                waiting = 0;
            }
            case 1 -> {
                expect(++waiting < 280, "realm failed to tick " + site);
                for (int i = 0; i <= 3; i++) if (!level.isPositionEntityTicking(site.node(i))) return false;
                if (waiting < 5) return false;
                routes(level, site);
                expect(progress.mask(site) == (reopen ? 7 : 0) && guards(level, site).isEmpty(),
                        "wrong initial mask or stale guards " + site);
                if (!reopen) Shots.place(player, site, true);
            }
            case 2 -> {
                if (!reopen) Shots.place(player, site, false);
            }
            case 3 -> {
                // One different destination per realm. The six-layout route matrix lives in RealmLayoutTests.
                var button = site.center().offset(-18 + region * 2, 1, -20);
                expect(level.getBlockState(button).is(Blocks.POLISHED_BLACKSTONE_BUTTON), "missing guide button " + button);
                // A recently unloaded room can preserve the final ticks of a previous press.
                if (level.getBlockState(button).getValue(ButtonBlock.POWERED)) {
                    expect(++waiting < 360, "guide button stayed depressed " + button);
                    return false;
                }
                player.setGameMode(GameType.SURVIVAL);
                player.teleportTo(level, button.getX() + .5, button.getY() - 1, button.getZ() + 3.5, 180, 0);
                guided = -1;
                player.gameMode.useItemOn(player, level, player.getMainHandItem(), InteractionHand.MAIN_HAND,
                        new BlockHitResult(button.getCenter(), Direction.SOUTH, button, false));
                expect(level.getBlockState(button).getValue(ButtonBlock.POWERED), "guide button did not depress " + button);
                waiting = 0;
            }
            case 4 -> {
                expect(++waiting < 100, "no client response to guide " + region);
                if (guided < 0) return false;
                expect(guided == region, "wrong guide destination " + guided);
                System.out.println("TAS_REALM_GUIDE kind=" + site.kind() + " wing=" + guided
                        + " target=" + site.node(guided) + " acknowledged=true");
                click(player, site, reopen ? 0 : 3);
                var direct=guards(level,site);
                if (reopen) expect(direct.isEmpty(),"repeated wing "+site);
                else {
                    expect(direct.size()==1 && direct.getFirst() instanceof DelveBoss && progress.mask(site)==0,
                            "direct realm boss access "+site);
                    direct.getFirst().discard();
                }
            }
            case 5, 6, 7 -> {
                if (!reopen) {
                    int wing = phase - 5;
                    click(player, site, wing);
                    var pack = guards(level, site);
                    expect(pack.size() == 1 && pack.getFirst().getType() == switch (site.kind()) {
                        case 1 -> EntityType.DROWNED;
                        case 2 -> EntityType.PIGLIN_BRUTE;
                        default -> EntityType.ENDERMITE;
                    }, "unexpected guard for wing " + wing + " " + site);
                    for (var mob : pack) expect(!(mob instanceof DelveBoss)
                            && mob.hurt(player.damageSources().playerAttack(player), 10000) && !mob.isAlive(),
                            "guard did not fall " + mob);
                    expect(progress.mask(site) == (2 << wing) - 1, "missing seal " + wing);
                    System.out.println("TAS_REALM_COMBAT kind=" + site.kind() + " wing=" + wing + " kills=" + pack.size());
                }
            }
            case 8 -> {
                click(player, site, 3);
                var pack = guards(level, site);
                expect(pack.size() == 1 && pack.getFirst() instanceof DelveBoss boss
                        && boss.rank() == 4 + region && boss.home().equals(site.center())
                        && progress.mask(site) == 7, "wrong boss or claim " + pack);
                var id = pack.getFirst().getUUID();
                var key = KEY + "boss" + region;
                if (reopen) expect(!player.getPersistentData().getUUID(key).equals(id), "stale boss " + id);
                else player.getPersistentData().putUUID(key, id);
                System.out.println("TAS_REALM_COMBAT reopen=" + reopen + " mask=7 kind=" + site.kind() + " boss=" + id);
                region++;
                phase = 0;
                return false;
            }
        }
        phase++;
        return false;
    }

    private static void guideMessage(ClientChatReceivedEvent.System event) {
        String prefix = "realm.the_ancient_souls.guide.";
        if (!event.isOverlay() || !(event.getMessage().getContents() instanceof TranslatableContents title)
                || !title.getKey().equals(prefix + "follow")) return;
        for (var part : event.getMessage().getSiblings()) {
            if (part.getContents() instanceof TranslatableContents target)
                for (int wing = 0; wing < 3; wing++) if (target.getKey().equals(prefix + "wing" + wing)) guided = wing;
        }
    }

    private static void promote(ServerLevel level, int stage) {
        int first = stage == 1 ? 1 : stage == 2 ? 2 : 5;
        int last = stage == 1 ? 1 : stage == 2 ? 4 : 8;
        for (int i = first; i <= last; i++) expect(WorldPressure.record(level, "boss", KEY + i, 3), "boss fixture");
        if (stage == 3) for (String category : List.of("special", "elite")) {
            for (int i = 1; i <= 4; i++) expect(WorldPressure.record(level, category, KEY + i, 3), category);
        }
    }

    private static boolean survey(ServerPlayer player, boolean reopen) {
        int index = starts / 2;
        boolean before = starts % 2 == 0;
        var realm = REALMS.get(index);
        var level = player.serverLevel().getServer().getLevel(realm.dimension);
        expect(level != null && level.getSeed() == Long.getLong("tas.seedNumber", 77113L)
                && level.getChunkSource().getGenerator().getBiomeSource() instanceof RegionalBiomeSource,
                "wrong generation preset " + realm.name);
        if (!reopen && !before && attempts == 0) promote(level, index + 1);
        expect(WorldPressure.generationStage(level) == (reopen ? 3 : before ? index : index + 1), "wrong stage");
        var id = ResourceLocation.fromNamespaceAndPath("the_ancient_souls", realm.name);
        var holder = level.registryAccess().registryOrThrow(Registries.STRUCTURE)
                .getHolderOrThrow(ResourceKey.create(Registries.STRUCTURE, id));
        var data = player.getPersistentData();
        String key = KEY + starts;
        if (reopen) expect(data.contains(key), "missing saved candidate " + key);
        expect(++attempts <= 4, "no start for " + id);
        var pos = reopen ? new ChunkPos(data.getLong(key)) : candidate(level, holder, before);
        var chunk = level.getChunk(pos.x, pos.z);
        var start = chunk.getStartForStructure(holder.value());
        if (before) {
            expect(start == null || !start.isValid(), "early or retrofitted realm " + id);
        } else {
            if (!reopen && (start == null || !start.isValid())) {
                System.out.println("TAS_REALM_REJECT id=" + id + " chunk=" + pos);
                return false;
            }
            expect(start != null && start.isValid() && start.getPieces().getFirst() instanceof RealmPiece,
                    "missing realm piece " + id);
            var site = ((RealmPiece) start.getPieces().getFirst()).site();
            var entry = site.entrance();
            expect(site.kind() == index + 1 && site.stage() == site.kind() && site.dimension() == realm.dimension
                    && new ChunkPos(entry).equals(pos) && site.equals(RealmStructure.find(level, entry)),
                    "wrong realm site " + site);
            var located = level.getChunkSource().getGenerator().findNearestMapStructure(level, HolderSet.direct(holder),
                    entry, 0, false);
            expect(located != null && new ChunkPos(located.getFirst()).equals(pos), "locate failed " + site);
            if (reopen) expect(data.getLong(key + "seed") == site.seed() && data.getLong(key + "entry") == entry.asLong()
                    && data.getLong(key + "center") == site.center().asLong(), "layout changed " + site);
            else {
                data.putLong(key + "seed", site.seed());
                data.putLong(key + "entry", entry.asLong());
                data.putLong(key + "center", site.center().asLong());
            }
            sites[index] = site;
        }
        if (reopen) expect(chunk.getInhabitedTime() >= 79000 + starts, "chunk regenerated " + key);
        else {
            data.putLong(key, pos.toLong());
            chunk.setInhabitedTime(79000 + starts);
            chunk.setUnsaved(true);
        }
        System.out.println("TAS_REALM_START reopen=" + reopen + " id=" + id + " before=" + before
                + " attempts=" + attempts + " pos=" + pos + " site=" + sites[index]);
        return true;
    }

    private static ChunkPos candidate(ServerLevel level, Holder<Structure> holder, boolean before) {
        var state = level.getChunkSource().getGeneratorState();
        var spread = (RandomSpreadStructurePlacement) state.getPlacementsForStructure(holder).getFirst();
        var structure = (RealmStructure) holder.value();
        for (int i = 0; i < 4096; i++) {
            int u = (before ? -1 : 1) * (6 + random.nextInt(64));
            int v = random.nextInt(128) - 64;
            var pos = spread.getPotentialStructureChunk(level.getSeed(), u * spread.spacing(), v * spread.spacing());
            if (spread.isStructureChunk(state, pos.x, pos.z) && structure.biomes().contains(
                    level.getUncachedNoiseBiome(pos.x * 4 + 2, 16, pos.z * 4 + 2)) && structure.candidate(level, pos))
                return pos;
        }
        throw new IllegalStateException("no suitable realm sample " + starts);
    }

    private static void routes(ServerLevel level, RealmSite site) {
        var center = site.center();
        var entry = site.entrance();
        expect(entry.atY(center.getY()).equals(center.offset(-16, 0, -16)), "misaligned shaft " + entry);
        for (int i = 1; i <= (site.kind() == 1 ? 11 : 12); i++)
            expect(walkable(level, entry.north(i)), "blocked approach " + entry.north(i));
        var landing = entry.north(13);
        if (site.kind() == 1) {
            expect(entry.getY() == level.getSeaLevel() + 1 && level.getFluidState(landing.below(2)).is(FluidTags.WATER),
                    "missing ocean at landing " + landing);
            for (int y = 1; y <= 4; y++)
                expect(level.getBlockState(entry.north(12).below(y)).is(Blocks.LADDER), "missing boarding ladder " + y);
        } else {
            expect(walkable(level, landing) || walkable(level, landing.above()) || walkable(level, landing.below()),
                    "no dry approach " + landing);
        }
        for (int y = center.getY(); y < entry.getY(); y++) {
            var at = entry.atY(y);
            expect(level.getBlockState(at).is(Blocks.LADDER) && level.getFluidState(at).isEmpty(), "broken shaft " + at);
        }
        var queue = new ArrayDeque<BlockPos>();
        var visited = new HashSet<BlockPos>();
        var chunks = new HashSet<ChunkPos>();
        queue.add(entry.atY(center.getY()).north());
        while (!queue.isEmpty()) {
            var at = queue.removeFirst();
            if (!visited.add(at)) continue;
            chunks.add(new ChunkPos(at));
            for (var d : Direction.Plane.HORIZONTAL) {
                var next = at.relative(d);
                if (visited.contains(next) || Math.abs(next.getX() - center.getX()) > 28
                        || Math.abs(next.getZ() - center.getZ()) > 28) continue;
                if (walkable(level, next)) queue.add(next);
            }
        }
        for (int i = 0; i <= 3; i++) {
            var node = site.node(i);
            expect(visited.contains(node.above()) && level.getBlockState(node).is(Blocks.LODESTONE)
                    && site.equals(RealmStructure.find(level, node)), "missing or unreachable node " + node);
        }
        expect(chunks.size() >= 5, "route did not cross all wing chunks");
        System.out.println("TAS_REALM_ROUTE kind=" + site.kind() + " variant=" + site.variant() + " entry=" + entry
                + " reachable=" + visited.size() + " chunks=" + chunks.size() + " lodestones=4");
    }

    private static boolean walkable(ServerLevel level, BlockPos feet) {
        return level.getBlockState(feet.below()).isSolid() && level.getFluidState(feet).isEmpty()
                && level.getFluidState(feet.above()).isEmpty()
                && level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
                && level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty();
    }

    private static List<Mob> guards(ServerLevel level, RealmSite site) {
        return level.getEntitiesOfClass(Mob.class, new AABB(site.center()).inflate(28, 5, 28),
                mob -> mob.isAlive() && mob.getTags().contains("the_ancient_souls:delve_guard"));
    }

    private static void click(ServerPlayer player, RealmSite site, int wing) {
        var node = site.node(wing);
        var level = player.serverLevel();
        player.teleportTo(level, node.getX() + .5, node.getY() + 1, node.getZ() + 2.5, 180, 48);
        player.gameMode.useItemOn(player, level, player.getMainHandItem(), InteractionHand.MAIN_HAND,
                new BlockHitResult(node.getCenter().add(0, .5, 0), Direction.UP, node, false));
    }

    private static final class Shots {
        private record View(String file, ResourceKey<Level> dimension, Vec3 eye, BlockPos landmark) {}
        private static View view;
        private static CompletableFuture<Void> saved;
        private static CameraType camera;
        private static boolean hidden, ready;
        private static double gamma;
        private static int fov, ticks, stable;

        private static void place(ServerPlayer player, RealmSite site, boolean outside) {
            var center = site.center();
            var entry = site.entrance();
            var eye = outside ? entry.north(site.kind() == 2 ? 8 : 11).getBottomCenter()
                    .add(0, site.kind() == 2 ? 2 : 3.4, 0)
                    : center.offset(-5, 0, 5).getBottomCenter().add(0, 1.7, 0);
            expect(player.serverLevel().isEmptyBlock(BlockPos.containing(eye)), "blocked realm view " + eye);
            view = new View(REALMS.get(region).name + (outside ? "_entry" : "_hall"), site.dimension(),
                    eye, outside ? entry.below() : center.below());
            player.teleportTo(player.serverLevel(), eye.x, eye.y - player.getEyeHeight(), eye.z,
                    outside ? 0 : -135, outside ? 1 : site.kind() == 3 ? -25 : site.kind() == 1 ? -14 : -4);
        }

        private static boolean tick(Minecraft mc) {
            if (camera == null) {
                camera = mc.options.getCameraType();
                hidden = mc.options.hideGui;
                gamma = mc.options.gamma().get();
                fov = mc.options.fov().get();
                mc.getWindow().setWindowed(1280, 720);
                NeoForge.EVENT_BUS.addListener(Shots::capture);
            }
            if (ticks++ == 0) {
                mc.options.setCameraType(CameraType.FIRST_PERSON);
                mc.options.hideGui = true;
                mc.options.gamma().set(.9);
                mc.options.fov().set(view.file.endsWith("_entry") ? 55 : 70);
            }
            expect(ticks < 360, "realm screenshot timeout " + view);
            mc.getToasts().clear();
            if (saved != null) {
                if (!saved.isDone()) return false;
                saved.join();
                saved = null;
                view = null;
                ticks = stable = 0;
                mc.options.hideGui = hidden;
                mc.options.setCameraType(camera);
                mc.options.gamma().set(gamma);
                mc.options.fov().set(fov);
                return true;
            }
            if (mc.level.dimension() != view.dimension || mc.level.isEmptyBlock(view.landmark)
                    || mc.player.getEyePosition().distanceToSqr(view.eye) > .04) {
                ready = false;
                stable = 0;
            } else ready = ++stable >= (view.file.endsWith("_entry") ? 48 : 24);
            return false;
        }

        private static void capture(RenderFrameEvent.Post event) {
            if (!ready) return;
            var mc = Minecraft.getInstance();
            if (mc.screen != null || mc.getOverlay() != null || mc.level == null) return;
            ready = false;
            System.out.println("TAS_REALM_FRAME " + view);
            var result = new CompletableFuture<Void>();
            saved = result;
            Screenshot.grab(mc.gameDirectory, view.file + ".png", mc.getMainRenderTarget(), message -> {
                if (message.getContents() instanceof TranslatableContents text && text.getKey().equals("screenshot.success"))
                    result.complete(null);
                else result.completeExceptionally(new IllegalStateException(message.getString()));
            });
        }
    }
}
