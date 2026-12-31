package dev.theancientsouls.check;

import dev.theancientsouls.ecology.Ecology;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.world.AetherCavern;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Find a naturally decorated outer island, photograph both approaches, mine one seam block, and audit the saved site. */
final class AetherSurvey {
    private static final boolean AUDIT = Boolean.getBoolean("tas.aetherAudit");
    private static final String SITE = "tas_aether_center";
    private static final String MINED = "tas_aether_mined";
    private static final List<ChunkPos> CANDIDATES = new ArrayList<>();
    private static int phase, ticks, cursor, loaded;
    private static BlockPos center;
    private static CompletableFuture<Boolean> job;
    private static CompletableFuture<Void> screenshot;

    private AetherSurvey() {}

    static boolean tick(Minecraft mc) {
        if (job != null) {
            if (!job.isDone()) return false;
            if (job.join()) { phase++; ticks = 0; }
            job = null;
        }
        if (phase == 5) return true;
        var server = mc.getSingleplayerServer();
        var playerId = mc.player.getUUID();
        if (phase == 0) {
            if (++ticks < 18) return false;
            if (ticks == 18) {
                mc.options.setCameraType(CameraType.FIRST_PERSON);
                mc.options.hideGui = true;
                mc.options.gamma().set(.92);
                mc.options.fov().set(64);
                mc.getWindow().setWindowed(1440, 810);
                mc.getToasts().clear();
            }
            job = server.submit(() -> find(server.getPlayerList().getPlayer(playerId)));
        } else if (phase == 1 || phase == 3) {
            int scene = phase == 1 ? 0 : 1;
            expect(++ticks < 360, "End view timed out " + scene + " at " + center);
            if (mc.level.dimension() != Level.END || !mc.level.getChunkSource().hasChunk(center.getX() >> 4, center.getZ() >> 4)
                    || ticks < 100) return false;
            if (screenshot == null) {
                var saved = new CompletableFuture<Void>();
                screenshot = saved;
                String name = "aether_" + (scene == 0 ? "entrance" : "interior") + (AUDIT ? "_audit" : "") + ".png";
                Screenshot.grab(mc.gameDirectory, name, mc.getMainRenderTarget(), message -> {
                    if (message.getContents() instanceof TranslatableContents translatable
                            && translatable.getKey().equals("screenshot.success")) saved.complete(null);
                    else saved.completeExceptionally(new IllegalStateException(message.getString()));
                });
                return false;
            }
            if (!screenshot.isDone()) return false;
            screenshot.join();
            screenshot = null;
            phase++;
            ticks = 0;
        } else if (phase == 2) {
            job = server.submit(() -> inside(server.getPlayerList().getPlayer(playerId)));
        } else if (phase == 4) {
            job = server.submit(() -> mineOrAudit(server.getPlayerList().getPlayer(playerId)));
        }
        return false;
    }

    private static boolean find(ServerPlayer player) {
        expect(player != null, "missing observer");
        var end = player.server.getLevel(Level.END);
        expect(end != null, "missing End dimension");
        if (AUDIT) {
            expect(player.getPersistentData().contains(SITE) && player.getPersistentData().contains(MINED),
                "no previous cavern survey");
            center = BlockPos.of(player.getPersistentData().getLong(SITE));
            expect(center.equals(AetherCavern.center(end.getChunkAt(center))), "saved cavern marker changed");
            expect(end.isEmptyBlock(BlockPos.of(player.getPersistentData().getLong(MINED))), "mined ore was regenerated");
        } else {
            if (CANDIDATES.isEmpty()) candidates(end.getSeed());
            // Limit each server task to 32 inexpensive probes and one actual generation request.
            int stop = Math.min(cursor + 32, CANDIDATES.size());
            while (cursor < stop) {
                var chunkPos = CANDIDATES.get(cursor++);
                if (!likely(end, chunkPos)) continue;
                var chunk = end.getChunk(chunkPos.x, chunkPos.z);
                loaded++;
                center = AetherCavern.center(chunk);
                if (center != null) break;
                if (loaded % 12 == 0)
                    System.out.println("TAS_CHECK_AETHER_SEARCH chunks=" + loaded + " cursor=" + cursor);
                expect(loaded < 96, "no natural cavern among 96 suitable End chunks");
                break;
            }
            expect(center != null || cursor < CANDIDATES.size(), "no cavern candidate in the outer End");
            if (center == null) return false;
            player.getPersistentData().putLong(SITE, center.asLong());
        }
        int remaining = countOre(end);
        expect(remaining == (AUDIT ? 13 : 14), "wrong number of original ore blocks " + remaining);
        player.setGameMode(GameType.SPECTATOR);
        end.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, end.getServer());
        // The lip and the staircase are visible from above; pitch is positive toward the floor.
        if (AUDIT) player.teleportTo(end, center.getX() - 10.5, center.getY() + 16,
            center.getZ() + 14.5, -148, 32);
        else player.teleportTo(end, center.getX() - 3.5, center.getY() + 10.2,
            center.getZ() + 7.5, 180, 48);
        System.out.println("TAS_CHECK_AETHER_FOUND seed=" + end.getSeed() + " center=" + center
            + " " + (AUDIT ? "reload" : "first") + " generated=" + loaded + " ore=" + remaining);
        return true;
    }

    private static int countOre(ServerLevel end) {
        var chunk = end.getChunkAt(center);
        int count = 0;
        for (var at : BlockPos.betweenClosed(center.offset(1, 0, -6), center.offset(6, 2, 5))) {
            if (!chunk.getBlockState(at).is(Materials.AETHER_ORE.get())) continue;
            expect(AetherCavern.oreSite(chunk, at), "unmarked ore at " + at);
            count++;
        }
        return count;
    }

    private static void candidates(long seed) {
        // Deterministic outer-island search; candidate() rejects the central island itself.
        for (int radius = 65; radius <= 160; radius++) {
            for (int offset = -radius; offset <= radius; offset++) {
                add(seed, offset, radius);
                add(seed, offset, -radius);
                if (Math.abs(offset) < radius) {
                    add(seed, radius, offset);
                    add(seed, -radius, offset);
                }
            }
        }
    }

    private static void add(long seed, int x, int z) {
        if (AetherCavern.candidate(seed, x, z)) CANDIDATES.add(new ChunkPos(x, z));
    }

    private static boolean likely(ServerLevel end, ChunkPos pos) {
        var source = end.getChunkSource();
        int x = pos.getMiddleBlockX(), z = pos.getMiddleBlockZ();
        var generator = source.getGenerator();
        var noise = source.randomState();
        var biome = generator.getBiomeSource().getNoiseBiome(QuartPos.fromBlock(x), 0, QuartPos.fromBlock(z), noise.sampler());
        if (!biome.is(Biomes.END_HIGHLANDS) && !biome.is(Biomes.END_MIDLANDS)) return false;
        // Look for an unbroken roof before paying to decorate an island's edge.
        var surface = Heightmap.Types.WORLD_SURFACE_WG;
        int lip = generator.getBaseHeight(x - 4, z + 7, surface, end, noise);
        return lip >= 40 && lip <= 88
            && generator.getBaseHeight(x + 7, z - 7, surface, end, noise) >= lip - 2
            && generator.getBaseHeight(x - 7, z - 7, surface, end, noise) >= lip - 2
            && generator.getBaseColumn(x, z, end, noise).getBlock(lip - 15).is(Blocks.END_STONE);
    }

    private static boolean inside(ServerPlayer player) {
        var end = player.server.getLevel(Level.END);
        expect(end != null && center.equals(AetherCavern.center(end.getChunkAt(center))), "cavern changed before inner view");
        expect(end.isEmptyBlock(center.offset(2, 0, 3)), "inner standing point blocked");
        if (AUDIT) player.teleportTo(end, center.getX() + 1.6, center.getY() + .1,
            center.getZ() - 1.1, -164, 4);
        else player.teleportTo(end, center.getX() + 2.5, center.getY() + .1,
            center.getZ() + 3.5, -172, -4);
        return true;
    }

    private static boolean mineOrAudit(ServerPlayer player) {
        var end = player.server.getLevel(Level.END);
        expect(end != null && center.equals(AetherCavern.center(end.getChunkAt(center))), "cavern marker lost");
        var ore = center.offset(2, 1, -5);
        expect(AetherCavern.oreSite(end.getChunkAt(ore), ore), "ore coordinate lost cavern origin");
        if (AUDIT) {
            expect(ore.equals(BlockPos.of(player.getPersistentData().getLong(MINED)))
                && end.isEmptyBlock(ore), "mined seam restored on reload");
            System.out.println("TAS_CHECK_AETHER_AUDIT center=" + center + " ore_empty=true");
            return true;
        }
        expect(end.getBlockState(ore).is(Materials.AETHER_ORE.get()), "mining seam missing");
        expect(Ecology.encounter(end, ore, end.getBlockState(ore)) == Ecology.Encounter.CRYSTAL,
            "natural seam did not qualify as a crystal encounter");
        var stand = center.offset(2, 0, -2);
        expect(end.isEmptyBlock(stand) && end.isEmptyBlock(stand.above())
            && end.getBlockState(stand.below()).is(Blocks.END_STONE), "natural mining stance blocked");
        var pick = Equipment.create("pickaxe", "stone");
        var drops = Block.getDrops(end.getBlockState(ore), end, ore, null, player, pick);
        expect(pick.isCorrectToolForDrops(end.getBlockState(ore))
            && drops.stream().anyMatch(stack -> stack.is(Materials.AETHER_CRYSTAL.get())), "ore loot or tool invalid");
        player.setGameMode(GameType.SURVIVAL);
        player.teleportTo(end, stand.getX() + .5, stand.getY(), stand.getZ() + .5, 180, 0);
        player.setItemInHand(InteractionHand.MAIN_HAND, pick);
        expect(player.gameMode.destroyBlock(ore) && end.isEmptyBlock(ore), "player could not mine natural ore");
        int crystals = end.getEntitiesOfClass(ItemEntity.class, new AABB(ore).inflate(2)).stream()
            .map(ItemEntity::getItem).filter(stack -> stack.is(Materials.AETHER_CRYSTAL.get()))
            .mapToInt(ItemStack::getCount).sum();
        expect(crystals > 0 && countOre(end) == 13, "mining changed the wrong ore count or dropped no crystal");
        player.getPersistentData().putLong(MINED, ore.asLong());
        player.setGameMode(GameType.SPECTATOR);
        System.out.println("TAS_CHECK_AETHER_MINED center=" + center + " crystals=" + crystals);
        return true;
    }
}
