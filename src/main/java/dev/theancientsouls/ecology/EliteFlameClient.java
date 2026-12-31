package dev.theancientsouls.ecology;

import net.minecraft.client.particle.FlameParticle;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class EliteFlameClient {
    private EliteFlameClient() {}

    @SubscribeEvent
    public static void particles(RegisterParticleProvidersEvent event) {
        event.registerSpriteSet(EliteEffects.FLAME.get(), sprites -> {
            var flame = new FlameParticle.Provider(sprites);
            return (type, level, x, y, z, dx, dy, dz) -> {
                var particle = flame.createParticle(type, level, x, y, z, dx, dy + .034, dz);
                particle.setColor(.73F, .18F, 1F);
                particle.setLifetime(14);
                return particle;
            };
        });
    }
}
