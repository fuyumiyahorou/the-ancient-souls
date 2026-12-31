package dev.theancientsouls.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.theancientsouls.events.SurfaceHunt;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.NaturalSpawner;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerChunkCache.class)
abstract class SurfaceHuntMixin {
    @Shadow @Final public ServerLevel level;
    @Shadow private boolean spawnEnemies;

    // Share the live state before the vanilla chunk loop, never use last tick's remaining capacity.
    @ModifyExpressionValue(method="tickChunks", at=@At(value="INVOKE", target=
            "Lnet/minecraft/world/level/NaturalSpawner;createState(ILjava/lang/Iterable;Lnet/minecraft/world/level/NaturalSpawner$ChunkGetter;Lnet/minecraft/world/level/LocalMobCapCalculator;)Lnet/minecraft/world/level/NaturalSpawner$SpawnState;"))
    private NaturalSpawner.SpawnState ancient$surfaceHunt(NaturalSpawner.SpawnState state) {
        if (spawnEnemies && level.dimension()==Level.OVERWORLD) {
            SurfaceHunt.pulse(level,state);
            dev.theancientsouls.ecology.land.LandPredators.pulse(level,state);
            dev.theancientsouls.survival.NightPressure.pulse(level,state);
        }
        return state;
    }
}
