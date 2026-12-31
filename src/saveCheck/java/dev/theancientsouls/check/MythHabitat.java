package dev.theancientsouls.check;

import dev.theancientsouls.ecology.Mistkirin;
import dev.theancientsouls.ecology.Tidecoil;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.shapes.Shapes;

/** Search new terrain in the isolated test world. No spawning or replacement of blocks. */
final class MythHabitat {
    private static CompletableFuture<Void> task;
    private static int next;

    static boolean tick(Minecraft mc) {
        if (task != null) {
            if (!task.isDone()) return false;
            task.join();
            task = null;
            ++next;
        }
        if (next >= 3) return true;
        var server = mc.getSingleplayerServer();
        int habitat = next;
        task = server.submit(() -> survey(server.overworld(), habitat));
        return false;
    }

    private static boolean matches(int habitat, Holder<Biome> biome) {
        return switch (habitat) {
            case 0 -> biome.is(BiomeTags.IS_DEEP_OCEAN);
            case 1 -> biome.is(Biomes.MEADOW);
            default -> biome.is(Biomes.CHERRY_GROVE);
        };
    }

    private static void survey(ServerLevel world, int habitat) {
        EntityType<?> type = habitat == 0 ? Tidecoil.TYPE.get() : Mistkirin.TYPE.get();
        var generator = world.getChunkSource().getGenerator();
        var sampler = world.getChunkSource().randomState().sampler();
        var random = RandomSource.create(77113L + habitat);
        int examined = 0;
        for (int i = 0; i < 120000 && examined < 36; ++i) {
            int cx = random.nextInt(1024)-512, cz = random.nextInt(1024)-512;
            if (!matches(habitat, generator.getBiomeSource().getNoiseBiome(cx*4+2,
                    habitat == 0 ? 13 : 27, cz*4+2, sampler))) continue;
            var chunk = world.getChunk(cx, cz);
            ++examined;
            for (int a=2; a<14; ++a) for (int b=2; b<14; ++b) {
                int y = habitat == 0 ? world.getSeaLevel()-9 :
                        chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,a,b)+1;
                var pos = new BlockPos(cx*16+a,y,cz*16+b);
                var biome = world.getBiome(pos);
                if (!matches(habitat, biome) || !SpawnPlacements.isSpawnPositionOk(type,world,pos)
                        || !SpawnPlacements.checkSpawnRules(type, world, MobSpawnType.NATURAL, pos, random)) continue;
                var box = type.getSpawnAABB(pos.getX()+.5, y, pos.getZ()+.5);
                if (!world.noCollision(box) || !world.isUnobstructed(null,Shapes.create(box))) continue;
                var table = generator.getMobsAt(biome,world.structureManager(),type.getCategory(),pos);
                if (table.unwrap().stream().noneMatch(e -> e.type == type && e.minCount == 1 && e.maxCount == 1)) continue;
                System.out.println("TAS_CHECK_HABITAT seed="+world.getSeed()+" type="+EntityType.getKey(type)
                        +" biome="+biome.unwrapKey().orElseThrow().location()+" pos="+pos.toShortString()
                        +" checked="+examined+" table=true placement=true clear=true");
                return;
            }
        }
        SaveCheck.expect(false,"no suitable site for habitat "+habitat+" in "+examined+" matching chunks");
    }
}
