package dev.theancientsouls.mixin;

import dev.theancientsouls.adventure.cache.AdvancedAnnex;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.structures.OceanMonumentStructure;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(OceanMonumentStructure.class)
abstract class MonumentAnnexMixin {
    // Vanilla recreates its main building from the first piece, discarding all subsequent pieces.
    @Inject(method="regeneratePiecesAfterLoad",at=@At("RETURN"),cancellable=true)
    private static void ancient$keepTideChamber(ChunkPos pos, long seed, PiecesContainer saved,
            CallbackInfoReturnable<PiecesContainer> callback) {
        var original = callback.getReturnValue();
        var restored = AdvancedAnnex.restoreMonument(saved,original);
        if (restored != original) callback.setReturnValue(restored);
    }
}
