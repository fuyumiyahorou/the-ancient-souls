package dev.theancientsouls.mixin;

import dev.theancientsouls.delve.DelveStructure;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.realms.RealmStructure;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderSet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.Structure;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(ChunkGenerator.class)
abstract class DelveLocateMixin {
    // StructureCheck caches the result of a negative preflight by position. An early
    // /locate must neither cache locked sites nor force generation before the unlock.
    @ModifyVariable(method = "findNearestMapStructure", at = @At("HEAD"), argsOnly = true)
    private HolderSet<Structure> ancient$unlockedSites(HolderSet<Structure> requested, ServerLevel level,
            HolderSet<Structure> targets, BlockPos origin, int radius, boolean skipKnown) {
        int stage = WorldPressure.generationStage(level);
        for (var entry : requested) if (!ancient$available(entry.value(), level, stage))
            return HolderSet.direct(requested.stream().filter(h -> ancient$available(h.value(), level, stage)).toList());
        return requested;
    }

    @Unique
    private static boolean ancient$available(Structure structure, ServerLevel level, int stage) {
        if (structure instanceof dev.theancientsouls.illager.city.IllagerCity city) return city.unlocked(level, stage);
        if (structure instanceof dev.theancientsouls.myth.west.sites.WesternSites site) return site.unlocked(level, stage);
        if (structure instanceof dev.theancientsouls.infernal.fortress.InfernalFortress)
            return dev.theancientsouls.infernal.fortress.InfernalFortress.unlocked(level, stage);
        if (structure instanceof dev.theancientsouls.golden.court.GoldenCourt)
            return dev.theancientsouls.golden.court.GoldenCourt.unlocked(level, stage);
        if (structure instanceof DelveStructure) return stage >= 1 && stage <= 5
                && level.dimension() == net.minecraft.world.level.Level.OVERWORLD;
        return !(structure instanceof RealmStructure realm) || realm.unlocked(level, stage);
    }
}
