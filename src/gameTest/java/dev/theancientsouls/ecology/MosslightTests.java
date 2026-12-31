package dev.theancientsouls.ecology;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.materials.Materials;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.entity.item.ItemEntity;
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
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class MosslightTests {
    private static Mosslight moth(GameTestHelper test, BlockPos pos) {
        var moth = Mosslight.TYPE.get().create(test.getLevel());
        moth.setPos(pos.getBottomCenter());
        moth.setPersistenceRequired();
        return moth;
    }

    @GameTest(template = "site", batch = "mosslight_wetland")
    public static void wetlandPopulationAndLoot(GameTestHelper test) {
        var world = test.getLevel();
        var biomes = world.registryAccess().registryOrThrow(Registries.BIOME);
        for (var key : List.of(Biomes.SWAMP, Biomes.MANGROVE_SWAMP, Biomes.JUNGLE,
                Biomes.SPARSE_JUNGLE, Biomes.DESERT)) {
            boolean listed = biomes.getOrThrow(key).getMobSettings().getMobs(MobCategory.CREATURE).unwrap()
                .stream().anyMatch(e -> e.type == Mosslight.TYPE.get());
            test.assertTrue(listed == !key.equals(Biomes.DESERT), "spawn list " + key);
        }
        var pos = test.absolutePos(new BlockPos(8, 5, 8));
        world.setBlock(pos.below(), Blocks.MUD.defaultBlockState(), 2);
        world.setBlock(pos.east(), Blocks.WATER.defaultBlockState(), 2);
        world.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
        world.setBlock(pos.above(), Blocks.AIR.defaultBlockState(), 2);
        test.assertTrue(Mosslight.naturalSite(world, pos), "wetland edge missing");
        world.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 2);
        test.assertTrue(!Mosslight.naturalSite(world, pos), "spawned on stone");
        world.setBlock(pos.below(), Blocks.MUD.defaultBlockState(), 2);
        for (int i = 0; i < 3; i++) test.assertTrue(world.addFreshEntity(moth(test, pos.offset(i, 0, 0))), "missing moth");
        test.assertTrue(!Mosslight.roomForAnother(world, pos), "unbounded group");
        var victim = world.getEntitiesOfClass(Mosslight.class, new AABB(pos).inflate(2)).getFirst();
        victim.hurt(world.damageSources().genericKill(), 1000);
        int string = world.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(3)).stream()
            .map(ItemEntity::getItem).filter(s -> s.is(Items.STRING)).mapToInt(s -> s.getCount()).sum();
        test.assertTrue(string == 1 && Mosslight.roomForAnother(world, pos), "loot or density did not recover");
        test.succeed();
    }

    @GameTest(template = "site", batch = "mosslight_wetland")
    public static void generationUsesOnlyItsWetlandChunk(GameTestHelper test) {
        var world = test.getLevel();
        // This wetland exists only in the generation cache, far from the live
        // test site. North and east of the candidate are outside that cache.
        var center = new ChunkPos(1409, -1411);
        var pos = center.getBlockAt(15, 70, 0);
        var chunk = new ProtoChunk(center, UpgradeData.EMPTY, world,
            world.registryAccess().registryOrThrow(Registries.BIOME), null);
        chunk.setBlockState(pos.below(), Blocks.MUD.defaultBlockState(), false);
        chunk.setBlockState(pos.west(), Blocks.WATER.defaultBlockState(), false);
        chunk.setPersistedStatus(ChunkStatus.LIGHT);
        var holder = new GenerationChunkHolder(center) {
            @Override public int getTicketLevel() { return 33; }
            @Override public int getQueueLevel() { return 0; }
            @Override public ChunkAccess getChunkIfPresentUnchecked(ChunkStatus status) { return chunk; }
        };
        var cache = StaticCache2D.<GenerationChunkHolder>create(center.x, center.z, 0, (x, z) -> holder);
        var region = new WorldGenRegion(world, cache, ChunkPyramid.GENERATION_PYRAMID.getStepTo(ChunkStatus.SPAWN), chunk);
        test.assertTrue(!Mosslight.naturalSite(region, pos.east()), "read outside the generation cache");
        test.assertTrue(SpawnPlacements.checkSpawnRules(Mosslight.TYPE.get(), region, MobSpawnType.CHUNK_GENERATION,
            pos, region.getRandom()), "ignored wetland in the generating chunk");
        for (int i = 0; i < 3; i++) {
            test.assertTrue(Mosslight.roomForAnother(region, pos), "generation cap reached too early");
            test.assertTrue(region.addFreshEntity(moth(test, pos.south(i))), "could not stage a moth");
        }
        test.assertTrue(!SpawnPlacements.checkSpawnRules(Mosslight.TYPE.get(), region, MobSpawnType.CHUNK_GENERATION,
            pos, region.getRandom()), "ignored pending moths in the generating chunk");
        test.succeed();
    }

    @GameTest(template = "site", batch = "mosslight_wetland")
    public static void daytimeSilkAndDefensiveDust(GameTestHelper test) {
        var world = test.getLevel();
        var pos = test.absolutePos(new BlockPos(8, 5, 8));
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        player.setPos(pos.east().getBottomCenter());
        var moth = moth(test, pos);
        test.assertTrue(world.addFreshEntity(moth), "missing moth");
        long before = world.getDayTime();
        var loaded = moth(test, pos);
        try {
            var hand = InteractionHand.MAIN_HAND;
            world.setDayTime(13000);
            test.assertTrue(!moth.mobInteract(player, hand).consumesAction(), "harvested an untouched moth at night");
            world.setDayTime(25000);
            test.assertTrue(moth.mobInteract(player, hand).consumesAction()
                && !moth.mobInteract(player, hand).consumesAction(), "silk not limited to once per day");
            test.assertTrue(moth.disturb(player) && !moth.disturb(player) && moth.dustTicks() > 0
                && player.hasEffect(MobEffects.BLINDNESS), "dust defense or cooldown");
            var tag = new CompoundTag();
            moth.addAdditionalSaveData(tag);
            moth.discard();
            loaded.readAdditionalSaveData(tag);
            test.assertTrue(world.addFreshEntity(loaded), "missing reloaded moth");
            test.assertTrue(!loaded.disturb(player), "reload reset dust cooldown");
            test.assertTrue(!loaded.mobInteract(player, hand).consumesAction(), "reload reset same-day harvest");
            world.setDayTime(49000);
            test.assertTrue(loaded.mobInteract(player, hand).consumesAction()
                && !loaded.mobInteract(player, hand).consumesAction(), "next-day harvest did not reset exactly once");
            int fiber = world.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2)).stream()
                .map(ItemEntity::getItem).filter(s -> s.is(Materials.PLANT_FIBER.get())).mapToInt(s -> s.getCount()).sum();
            test.assertTrue(fiber == 2, "expected one fiber each day");
        } finally {
            world.setDayTime(before);
            moth.discard();
            loaded.discard();
        }
        test.succeed();
    }
}
