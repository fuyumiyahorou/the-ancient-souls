package dev.theancientsouls.ecology;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.chunk.status.ChunkPyramid;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static net.minecraft.world.InteractionHand.MAIN_HAND;
import static net.minecraft.world.InteractionHand.OFF_HAND;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MistkirinTests {
    private static final String BATCH = "mistkirin";
    private static final BlockPos CENTER = new BlockPos(9, 5, 9);

    private static Mistkirin spirit(GameTestHelper test, BlockPos pos) {
        var spirit = Mistkirin.TYPE.get().create(test.getLevel());
        spirit.setPos(pos.getBottomCenter());
        spirit.setOnGround(true);
        return spirit;
    }

    private static Player visitor(GameTestHelper test, BlockPos pos) {
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        player.setPos(pos.getBottomCenter());
        player.setShiftKeyDown(true);
        player.setItemInHand(MAIN_HAND, new ItemStack(Items.POPPY, 3));
        return player;
    }

    private static void checkSize(GameTestHelper test, Mistkirin kirin, boolean foal) {
        var view = kirin.getBoundingBoxForCulling();
        test.assertTrue(kirin.isBaby() == foal && kirin.getBbWidth() == (foal ? 1.1F : 1.75F)
                && kirin.getBbHeight() == (foal ? 1.65F : 2.8F) && kirin.getEyeHeight() == (foal ? 1.42F : 2.4F)
                && kirin.getMaxHealth() == (foal ? 20 : 30),
                "wrong body or eye height for foal=" + foal);
        test.assertTrue(view.getXsize() >= (foal ? 3 : 7) && view.getZsize() >= (foal ? 3 : 7)
                && view.maxY >= kirin.getY() + (foal ? 2 : 4.3), "antlers or tail outside view bounds");
    }

    @GameTest(template = "site", batch = BATCH)
    public static void naturalAgeSelection(GameTestHelper test) {
        var pos = test.absolutePos(CENTER);
        var world = test.getLevel();
        var difficulty = world.getCurrentDifficultyAt(pos);
        for (var reason : List.of(MobSpawnType.NATURAL, MobSpawnType.CHUNK_GENERATION, MobSpawnType.COMMAND)) {
            // Exercise both sides of the age roll with fixed entity RNG, independent of the world seed.
            for (long seed : new long[]{0, 4096}) {
                var kirin = spirit(test, pos);
                kirin.getRandom().setSeed(seed);
                EventHooks.finalizeMobSpawn(kirin, world, difficulty, reason, null);
                checkSize(test, kirin, seed == 4096 && reason != MobSpawnType.COMMAND);
                test.assertTrue(kirin.getHealth() == kirin.getMaxHealth(), "new spirit spawned injured");
            }
        }
        test.succeed();
    }

    @GameTest(template = "site", batch = BATCH)
    public static void legacyFoalAndAdultBlessing(GameTestHelper test) {
        var pos = test.absolutePos(CENTER);
        var kirin = spirit(test, pos);
        checkSize(test, kirin, false);
        kirin.setHealth(10);
        var old = kirin.saveWithoutId(new CompoundTag());
        old.remove("MythGrowingTicks");
        kirin = spirit(test, pos);
        kirin.load(old);
        checkSize(test, kirin, true);
        test.assertTrue(kirin.getHealth() == 10, "migration changed a wounded foal's health");
        var visitor = visitor(test, pos.east(2));
        test.assertTrue(visitor.interactOn(kirin, MAIN_HAND).consumesAction() && kirin.blessing()
                && visitor.hasEffect(MobEffects.MOVEMENT_SPEED), "legacy foal lost flower interaction");
        var saved = kirin.saveWithoutId(new CompoundTag());
        test.assertTrue(saved.getInt("MythGrowingTicks") == 24000, "legacy migration skipped growth");
        saved.putInt("MythGrowingTicks", 42);
        var reloaded = spirit(test, pos);
        reloaded.load(saved);
        checkSize(test, reloaded, true);
        test.assertTrue(reloaded.getHealth() == 10 && reloaded.saveWithoutId(new CompoundTag()).getInt("MythGrowingTicks") == 42,
                "reloading changed health or reset growth");
        reloaded.setBaby(false);
        checkSize(test, reloaded, false);
        test.assertTrue(reloaded.getHealth() == 15, "growth did not preserve health fraction");
        var friend = visitor(test, pos.north(2));
        test.assertTrue(!friend.interactOn(reloaded, MAIN_HAND).consumesAction()
                && friend.getMainHandItem().getCount() == 3, "growing up reset the blessing cooldown");
        kirin = spirit(test, pos);
        kirin.load(reloaded.saveWithoutId(new CompoundTag()));
        checkSize(test, kirin, false);
        test.assertTrue(kirin.getHealth() == 15, "adult reload changed health");
        test.succeed();
    }

    @GameTest(template = "site", batch = BATCH, timeoutTicks = 170)
    public static void growthWaitsForBlessingAndRoom(GameTestHelper test) {
        var world = test.getLevel();
        var pos = test.absolutePos(CENTER);
        for (var at : BlockPos.betweenClosed(pos.offset(-2, -1, -2), pos.offset(2, -1, 2)))
            world.setBlock(at, Blocks.GRASS_BLOCK.defaultBlockState(), 2);
        var young = spirit(test, pos);
        young.setBaby(true);
        var saved = young.saveWithoutId(new CompoundTag());
        saved.putInt("MythGrowingTicks", 1);
        var kirin = spirit(test, pos);
        kirin.load(saved);
        kirin.setNoAi(true);
        test.assertTrue(world.addFreshEntity(kirin) && visitor(test, pos.east(2)).interactOn(kirin, MAIN_HAND).consumesAction(),
                "foal could not begin a blessing");
        test.runAfterDelay(30, () -> {
            test.assertTrue(kirin.isBaby() && kirin.blessing(), "grew in the middle of the bow");
            world.setBlock(pos.above(2), Blocks.STONE.defaultBlockState(), 2);
        });
        test.runAfterDelay(95, () -> {
            test.assertTrue(kirin.isBaby() && !kirin.blessing() && world.noCollision(kirin),
                    "foal grew into the low ceiling");
            world.setBlock(pos.above(2), Blocks.AIR.defaultBlockState(), 2);
        });
        test.runAfterDelay(140, () -> {
            checkSize(test, kirin, false);
            test.assertTrue(world.noCollision(kirin) && !visitor(test, pos.north(2)).interactOn(kirin, MAIN_HAND).consumesAction(),
                    "maturation caused a collision or reset the blessing cooldown");
            kirin.discard();
            test.succeed();
        });
    }

    @GameTest(template = "site", batch = BATCH)
    public static void highGrassAndBiome(GameTestHelper test) {
        var world = test.getLevel();
        var type = Mistkirin.TYPE.get();
        var biomes = world.registryAccess().registryOrThrow(Registries.BIOME);
        for (var key : List.of(Biomes.MEADOW, Biomes.CHERRY_GROVE, Biomes.PLAINS, Biomes.DEEP_DARK)) {
            var entries = biomes.getOrThrow(key).getMobSettings().getMobs(MobCategory.CREATURE).unwrap();
            boolean listed = entries.stream().anyMatch(e -> e.type == type && e.minCount == 1 && e.maxCount == 1);
            test.assertTrue(listed == (key.equals(Biomes.MEADOW) || key.equals(Biomes.CHERRY_GROVE)), "spawn list " + key);
        }
        var pos = test.absolutePos(CENTER).atY(120);
        var floor = world.getBlockState(pos.below());
        var roof = world.getBlockState(pos.above(3));
        var shoulder = pos.east().above(2);
        var crown = pos.north(2).above(3);
        var oldShoulder = world.getBlockState(shoulder);
        var oldCrown = world.getBlockState(crown);
        var one = spirit(test, pos.east(3));
        try {
            world.setBlock(pos.below(), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
            test.assertTrue(SpawnPlacements.checkSpawnRules(type, world, MobSpawnType.NATURAL, pos, world.random),
                    "open grassy slope rejected");
            world.setBlock(pos.above(3), Blocks.STONE.defaultBlockState(), 2);
            test.assertTrue(!Mistkirin.naturalSite(world, pos), "covered grass accepted");
            world.setBlock(pos.above(3), roof, 2);
            world.setBlock(shoulder, Blocks.STONE.defaultBlockState(), 2);
            test.assertTrue(!Mistkirin.naturalSite(world, pos), "adult shoulders inside rock");
            world.setBlock(shoulder, oldShoulder, 2);
            world.setBlock(crown, Blocks.CHERRY_LEAVES.defaultBlockState(), 2);
            test.assertTrue(!Mistkirin.naturalSite(world, pos), "antlers inside low canopy");
            world.setBlock(crown, oldCrown, 2);
            world.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 2);
            test.assertTrue(!Mistkirin.naturalSite(world, pos), "bare rock accepted");
            world.setBlock(pos.below(), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
            test.assertTrue(world.addFreshEntity(one) && !Mistkirin.naturalSite(world, pos), "local density cap bypassed");
        } finally {
            one.discard();
            world.setBlock(pos.below(), floor, 2);
            world.setBlock(pos.above(3), roof, 2);
            world.setBlock(shoulder, oldShoulder, 2);
            world.setBlock(crown, oldCrown, 2);
        }
        test.succeed();
    }

    @GameTest(template = "site", batch = BATCH)
    public static void generationStaysInItsChunk(GameTestHelper test) {
        var world = test.getLevel();
        var center = new ChunkPos(-25117, 29342);
        var pos = center.getBlockAt(13, 100, 2);
        var edge = pos.east();
        var outside = pos.east(3);
        var chunk = new ProtoChunk(center, UpgradeData.EMPTY, world,
                world.registryAccess().registryOrThrow(Registries.BIOME), null);
        chunk.setBlockState(pos.below(), Blocks.GRASS_BLOCK.defaultBlockState(), false);
        chunk.setBlockState(edge.below(), Blocks.GRASS_BLOCK.defaultBlockState(), false);
        chunk.setBlockState(pos.south().atY(78), Blocks.GRASS_BLOCK.defaultBlockState(), false);
        chunk.setPersistedStatus(ChunkStatus.LIGHT);
        var holder = new GenerationChunkHolder(center) {
            @Override public int getTicketLevel() { return 33; }
            @Override public int getQueueLevel() { return 0; }
            @Override public ChunkAccess getChunkIfPresentUnchecked(ChunkStatus status) { return chunk; }
        };
        var cache = StaticCache2D.<GenerationChunkHolder>create(center.x, center.z, 0, (x, z) -> holder);
        var region = new WorldGenRegion(world, cache, ChunkPyramid.GENERATION_PYRAMID.getStepTo(ChunkStatus.SPAWN), chunk);
        test.assertTrue(!Mistkirin.naturalSite(world, pos) && !Mistkirin.naturalSite(region, outside)
                && !Mistkirin.naturalSite(region, edge) && !Mistkirin.naturalSite(region, pos.south().atY(79)),
                "unavailable, overhanging or low site accepted");
        test.assertTrue(SpawnPlacements.checkSpawnRules(Mistkirin.TYPE.get(), region, MobSpawnType.CHUNK_GENERATION,
                pos, region.getRandom()), "central grass missing");
        test.assertTrue(region.addFreshEntity(spirit(test, pos)) && !Mistkirin.naturalSite(region, pos),
                "ignored pending spirit");
        test.assertTrue(!world.hasChunkAt(pos) && !world.hasChunkAt(outside), "spawn loaded a remote live chunk");
        test.succeed();
    }

    @GameTest(template = "site", batch = BATCH)
    public static void giftAndCooldownSurviveReload(GameTestHelper test) {
        var pos = test.absolutePos(CENTER);
        var first = spirit(test, pos);
        var player = visitor(test, pos.east(2));
        var flowers = player.getMainHandItem();
        player.setShiftKeyDown(false);
        test.assertTrue(!player.interactOn(first, MAIN_HAND).consumesAction(), "standing gift accepted");
        player.setShiftKeyDown(true);
        player.setItemInHand(OFF_HAND, new ItemStack(Items.WITHER_ROSE));
        test.assertTrue(!player.interactOn(first, OFF_HAND).consumesAction() && !first.blessing(), "harmful flower accepted");
        player.setPos(pos.east(6).getBottomCenter());
        test.assertTrue(!player.interactOn(first, MAIN_HAND).consumesAction(), "remote offering accepted");
        player.setPos(pos.east(2).getBottomCenter());
        test.assertTrue(player.interactOn(first, MAIN_HAND).consumesAction() && first.blessing()
                && flowers.getCount() == 2, "first offering did not consume exactly one flower");
        var speed = player.getEffect(MobEffects.MOVEMENT_SPEED);
        test.assertTrue(speed != null && speed.getDuration() == 800 && speed.getAmplifier() == 0, "incorrect tailwind");
        player.removeEffect(MobEffects.MOVEMENT_SPEED);
        var other = spirit(test, pos);
        test.assertTrue(!player.interactOn(other, MAIN_HAND).consumesAction() && flowers.getCount() == 2,
                "clearing speed and switching spirits bypassed player cooldown");
        var saved = new CompoundTag();
        first.addAdditionalSaveData(saved);
        var loaded = spirit(test, pos);
        loaded.readAdditionalSaveData(saved);
        var friend = visitor(test, pos.north(2));
        test.assertTrue(!loaded.blessing() && !friend.interactOn(loaded, MAIN_HAND).consumesAction()
                && friend.getMainHandItem().getCount() == 3, "reload replayed the gift or reset spirit cooldown");
        saved.putLong("MistkirinReady", test.getLevel().getGameTime());
        loaded.readAdditionalSaveData(saved);
        test.assertTrue(friend.interactOn(loaded, MAIN_HAND).consumesAction(), "expired cooldown did not release");
        test.succeed();
    }

    @GameTest(template = "site", batch = BATCH)
    public static void shareOnlyInSight(GameTestHelper test) {
        var world = test.getLevel();
        var pos = test.absolutePos(CENTER);
        var friend = new FakePlayer(world, new GameProfile(UUID.randomUUID(), "mist-traveller"));
        friend.setGameMode(GameType.SURVIVAL);
        friend.setPos(pos.east(5).getBottomCenter());
        world.addNewPlayer(friend);
        try {
            var wall = pos.east(2).above();
            world.setBlock(wall, Blocks.STONE.defaultBlockState(), 2);
            world.setBlock(wall.above(), Blocks.STONE.defaultBlockState(), 2);
            test.assertTrue(visitor(test, pos.north(2)).interactOn(spirit(test, pos), MAIN_HAND).consumesAction()
                    && !friend.hasEffect(MobEffects.MOVEMENT_SPEED), "tailwind reached through a wall");
            world.setBlock(wall, Blocks.AIR.defaultBlockState(), 2);
            world.setBlock(wall.above(), Blocks.AIR.defaultBlockState(), 2);
            test.assertTrue(visitor(test, pos.west(5)).interactOn(spirit(test, pos.west(4)), MAIN_HAND).consumesAction()
                    && !friend.hasEffect(MobEffects.MOVEMENT_SPEED), "tailwind reached beyond eight blocks");
            test.assertTrue(visitor(test, pos.south(2)).interactOn(spirit(test, pos), MAIN_HAND).consumesAction()
                    && friend.hasEffect(MobEffects.MOVEMENT_SPEED), "visible companion missed the blessing");
            friend.removeEffect(MobEffects.MOVEMENT_SPEED);
            test.assertTrue(visitor(test, pos.south(2)).interactOn(spirit(test, pos), MAIN_HAND).consumesAction()
                    && !friend.hasEffect(MobEffects.MOVEMENT_SPEED), "passive recipient bypassed cooldown");
        } finally {
            world.removePlayerImmediately(friend, Entity.RemovalReason.DISCARDED);
        }
        test.succeed();
    }

    @GameTest(template = "site", batch = BATCH)
    public static void startledSpiritFlees(GameTestHelper test) {
        var world = test.getLevel();
        var pos = test.absolutePos(CENTER);
        for (var at : BlockPos.betweenClosed(pos.offset(-8, -1, -8), pos.offset(8, -1, 8)))
            world.setBlock(at, Blocks.GRASS_BLOCK.defaultBlockState(), 2);
        var spirit = spirit(test, pos);
        var attacker = visitor(test, pos.west(2));
        test.assertTrue(!spirit.shouldDropLoot() && !spirit.shouldDropExperience() && !spirit.canBeLeashed()
                && !spirit.canAttack(attacker), "spirit can be farmed or attack");
        test.assertTrue(spirit.hurt(world.damageSources().playerAttack(attacker), 1)
                && !attacker.interactOn(spirit, MAIN_HAND).consumesAction()
                && attacker.getMainHandItem().getCount() == 3, "frightened spirit took a gift");
        spirit.customServerAiStep();
        var escape = spirit.getNavigation().getTargetPos();
        test.assertTrue(spirit.getTarget() == null && escape != null && !spirit.getNavigation().isDone()
                && escape.getX() > pos.getX(), "spirit retaliated or failed to flee");
        var saved = new CompoundTag();
        spirit.addAdditionalSaveData(saved);
        var loaded = spirit(test, pos);
        loaded.readAdditionalSaveData(saved);
        test.assertTrue(!attacker.interactOn(loaded, MAIN_HAND).consumesAction(), "reload erased fear");
        test.succeed();
    }
}
