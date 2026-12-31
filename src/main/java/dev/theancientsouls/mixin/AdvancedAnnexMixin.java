package dev.theancientsouls.mixin;

import dev.theancientsouls.adventure.cache.AdvancedAnnex;
import java.util.function.Predicate;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Structure.class)
abstract class AdvancedAnnexMixin {
    @Inject(method="generate",at=@At("RETURN"),cancellable=true)
    private void ancient$annex(RegistryAccess registry, ChunkGenerator generator, BiomeSource biomes,
            RandomState state, StructureTemplateManager templates, long seed, ChunkPos pos, int references,
            LevelHeightAccessor heights, Predicate<Holder<Biome>> validBiome,
            CallbackInfoReturnable<StructureStart> callback) {
        var start = callback.getReturnValue();
        if (!start.isValid()) return;
        var result = AdvancedAnnex.extend(registry,generator,state,seed,heights,start);
        if (result != start) callback.setReturnValue(result);
    }
}
