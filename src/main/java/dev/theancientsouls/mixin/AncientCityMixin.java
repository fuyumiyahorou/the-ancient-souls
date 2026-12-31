package dev.theancientsouls.mixin;

import dev.theancientsouls.abyss.city.AncientCities;
import java.util.Optional;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(JigsawStructure.class)
abstract class AncientCityMixin {
    @Inject(method="findGenerationPoint",at=@At("RETURN"),cancellable=true)
    private void ancient$archive(Structure.GenerationContext context,
            CallbackInfoReturnable<Optional<Structure.GenerationStub>> cir) {
        if (cir.getReturnValue().isEmpty() || context.registryAccess().registryOrThrow(Registries.STRUCTURE)
                .get(BuiltinStructures.ANCIENT_CITY)!=(Object)this) return;
        var vanilla=cir.getReturnValue().get();
        // Preserve the lazy vanilla builder. A structure check must never place blocks or issue loot.
        cir.setReturnValue(Optional.of(new Structure.GenerationStub(vanilla.position(),pieces->{
            vanilla.getPiecesBuilder().build().pieces().forEach(pieces::addPiece);
            AncientCities.extend(context,pieces);
        })));
    }
}
