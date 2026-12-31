package dev.theancientsouls.ecology;

import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Block;

/** One small burst on the intact-to-fractured transition, without touching any terrain. */
final class ShellFeedback {
    private ShellFeedback() {}

    static void crack(Mob mob,Block shell) {
        if (mob.level() instanceof ServerLevel level) {
            double radius=mob.getBbWidth()*.32;
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK,shell.defaultBlockState()),
                    mob.getX(),mob.getY(.68),mob.getZ(),8,radius,.15,radius,.08);
        }
    }
}
