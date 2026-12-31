package dev.theancientsouls.illager.army;

import net.minecraft.client.renderer.entity.VindicatorRenderer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Vanilla joints, skin and cloth banner patterns. CustomHeadLayer renders each officer's standard. */
@EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
public final class OfficerRenderer {
    private OfficerRenderer() {}

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        for (var type:IllagerArmy.OFFICERS.values()) event.registerEntityRenderer(type.get(),VindicatorRenderer::new);
    }
}
