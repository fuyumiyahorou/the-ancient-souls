package dev.theancientsouls.golden.tribe;

import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.PiglinRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Mob;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Vanilla geometry, skin, armour and held items retain the brute's original UVs and joints. */
@EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
public final class TribalRenderers {
    private TribalRenderers() {}

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        for (var type:PiglinTribes.CHIEFS.values()) event.registerEntityRenderer(type.get(),ctx->
            new PiglinRenderer(ctx,ModelLayers.PIGLIN_BRUTE,ModelLayers.PIGLIN_BRUTE_INNER_ARMOR,
                    ModelLayers.PIGLIN_BRUTE_OUTER_ARMOR,false) {
                @Override public ResourceLocation getTextureLocation(Mob mob) {
                    return ResourceLocation.withDefaultNamespace("textures/entity/piglin/piglin_brute.png");
                }
            });
    }
}
