package dev.theancientsouls.mixin;

import dev.theancientsouls.end.city.EndPalace;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;
import net.minecraft.world.level.levelgen.structure.structures.EndCityStructure;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EndCityStructure.class)
abstract class EndPalaceMixin {
    // Vanilla already chose every tower, ship, chest and shulker. Never use its random stream.
    @Inject(method="generatePieces",at=@At("TAIL"))
    private void ancient$royalDistrict(StructurePiecesBuilder pieces,BlockPos start,Rotation rotation,
            Structure.GenerationContext context,CallbackInfo ci) {
        EndPalace.extend(pieces,start,context);
    }
}
