package dev.theancientsouls.check;

import java.util.HashMap;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;

/** Fast seed shortlist from vanilla's initial climate search. Validate actual spawns separately. */
final class OriginCheck {
    static void execute(ServerLevel level) {
        var access = level.registryAccess();
        var settings = access.registryOrThrow(Registries.NOISE_SETTINGS).getOrThrow(NoiseGeneratorSettings.OVERWORLD);
        var noises = access.registryOrThrow(Registries.NOISE).asLookup();
        var biomes = level.getChunkSource().getGenerator().getBiomeSource();
        var counts = new HashMap<String,Integer>();
        for (long seed = 1; seed <= 400; seed++) {
            var sampler = RandomState.create(settings, noises, seed).sampler();
            var pos = new ChunkPos(sampler.findSpawnPosition());
            var climate = biomes.getNoiseBiome(4*pos.x+2, 17, 4*pos.z+2, sampler);
            String name = climate.unwrapKey().orElseThrow().location().getPath();
            if (counts.merge(name, 1, Integer::sum) <= 6)
                System.out.println("TAS_ORIGIN "+seed+" "+name+" "+pos);
            if (counts.getOrDefault("snowy_plains",0)>=5 && counts.getOrDefault("desert",0)>=5) break;
        }
    }
}
