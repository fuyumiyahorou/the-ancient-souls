package dev.theancientsouls.clientmap;

import dev.theancientsouls.clienthud.HudConfig;
import dev.theancientsouls.clienthud.HudLayout;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Shares the exact terrain textures and discovery mask used by the large scroll. */
@EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
public final class ParchmentCorner {
    private ParchmentCorner() {}

    @SubscribeEvent public static void register(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.BOSS_OVERLAY,ResourceLocation.fromNamespaceAndPath(MOD_ID,"parchment"),
                (g,partial)->{
                    var mc=Minecraft.getInstance();
                    var player=mc.player;
                    if (player==null || !HudConfig.MINIMAP.get() || mc.options.hideGui || mc.screen!=null
                            || mc.getDebugOverlay().showDebugScreen() || mc.getCameraEntity()!=player
                            || player.isSpectator() || !player.isAlive() || !MapSurvey.ready()) return;
                    var pos=HudLayout.anchor(g,HudLayout.Slot.MINIMAP);
                    if (pos.w()==0) return;
                    int x=pos.x(), y=pos.y();
                    ScrollPaper.sheet(g,x,y,54,54,true);
                    var view=new MapInk(x+4,y+4,46,46,player.getBlockX(),player.getBlockZ(),1,-1);
                    view.draw(g,player,15,-100,-100,true);
                    g.renderOutline(x+3,y+3,48,48,ScrollPaper.INK);
                    g.fill(x+25,y,x+29,y+3,ScrollPaper.RED);
                });
    }
}
