package dev.theancientsouls.end.dragon;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.layers.ElytraLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

@EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
public final class OathWingLayer extends ElytraLayer<AbstractClientPlayer,PlayerModel<AbstractClientPlayer>> {
    private static final ResourceLocation SKIN=ResourceLocation.fromNamespaceAndPath(MOD_ID,"textures/entity/oath_wings.png");
    private OathWingLayer(PlayerRenderer renderer,EntityRenderersEvent.AddLayers event) {
        super(renderer,event.getEntityModels());
    }

    @SubscribeEvent public static void attach(EntityRenderersEvent.AddLayers event) {
        for (var model:event.getSkins()) {
            PlayerRenderer renderer=event.getSkin(model);
            if (renderer!=null) renderer.addLayer(new OathWingLayer(renderer,event));
        }
    }

    @Override public boolean shouldRender(ItemStack stack,AbstractClientPlayer player) { return stack.is(DragonRelics.WINGS.get()); }
    @Override public ResourceLocation getElytraTexture(ItemStack stack,AbstractClientPlayer player) { return SKIN; }
}
