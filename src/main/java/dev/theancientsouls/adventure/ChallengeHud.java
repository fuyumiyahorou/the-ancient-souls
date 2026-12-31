package dev.theancientsouls.adventure;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.theancientsouls.clienthud.HudIcons;
import dev.theancientsouls.clienthud.HudLayout;
import dev.theancientsouls.clienthud.Panels;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.clienthud.Panels.*;

@EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
public final class ChallengeHud {
    private ChallengeHud() {}
    private static final String[] SEALS={"seal_yellow","seal_cyan","seal_red"};
    private static final int FADE=12;
    private static int left;
    private static Challenge last=Challenge.NONE;
    private static ResourceLocation dimension;
    private static LocalPlayer hudOwner;

    private static String tr(String key,Object... args) {
        return Component.translatable("adventure."+MOD_ID+"."+key,args).getString();
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { clear(); }
    @SubscribeEvent public static void replaced(ClientPlayerNetworkEvent.Clone event) { clear(); }

    private static void clear() {
        last=Challenge.NONE;
        left=0;
        dimension=null;
        hudOwner=null;
        AdventureSync.clearClient();
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        var player=Minecraft.getInstance().player;
        if (player==null || !player.isAlive() || player.isSpectator() || player.isCreative()) {
            last=Challenge.NONE;
            left=0;
            hudOwner=null;
            return;
        }
        var dim=player.level().dimension().location();
        if (!dim.equals(dimension) || hudOwner!=player) {
            left=0;
            dimension=dim;
            hudOwner=player;
        }
        var state=AdventureSync.current(player).challenge();
        if (state.kind()!=0) {
            last=state;
            left=FADE;
        } else if (left>0 && --left==0) last=Challenge.NONE;
    }

    public static boolean visible() {
        var mc=Minecraft.getInstance();
        return left>0 && !mc.options.hideGui && !mc.getDebugOverlay().showDebugScreen() && mc.screen==null && mc.player!=null
                && mc.player.isAlive() && !mc.player.isSpectator() && !mc.player.isCreative()
                && mc.getCameraEntity()==mc.player && mc.player==hudOwner
                && mc.player.level().dimension().location().equals(dimension);
    }

    @SubscribeEvent public static void layers(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.BOSS_OVERLAY,ResourceLocation.fromNamespaceAndPath(MOD_ID,"challenge"),
                (g,partial)->{
                    if (!visible()) return;
                    var pos=HudLayout.anchor(g,HudLayout.Slot.CHALLENGE);
                    if (pos.w()<124) {
                        Panels.inset(g,pos.x(),pos.y(),pos.w(),pos.h());
                        HudIcons.draw(g,last.tower()?"tower":last.wing()==3?"altar":SEALS[last.wing()],pos.x()+1,pos.y()+1,14);
                        if (pos.w()>16) {
                            String detail=last.guards()>0 ? Integer.toString(last.guards()) :
                                    Integer.bitCount(last.mask())+"/"+last.objectives();
                            label(g,Minecraft.getInstance().font,detail,pos.x()+17,pos.y()+4,pos.w()-18,
                                    last.cleared()?GREEN:last.blocked()?RED:AQUA);
                        }
                        return;
                    }
                    if (left==FADE) draw(g,pos.x(),pos.y(),last);
                    else {
                        g.flush();
                        RenderSystem.setShaderColor(1,1,1,(float)left/FADE);
                        try {
                            draw(g,pos.x(),pos.y(),last);
                            g.flush();
                        } finally { RenderSystem.setShaderColor(1,1,1,1); }
                    }
                });
    }

    private static void draw(GuiGraphics g,int x,int y,Challenge c) {
        var font=Minecraft.getInstance().font;
        Panels.inset(g,x,y,124,32);
        HudIcons.draw(g,c.tower()?"tower":c.wing()==3?"altar":SEALS[c.wing()],x+2,y+1,13);
        String title=c.kind()<=2?tr("site"+c.kind(),c.floor())
                :Component.translatable("realm."+MOD_ID+".guide.title"+(c.kind()-2)).getString();
        label(g,font,title,x+17,y+4,65,GOLD);
        boolean blocked=c.blocked();
        String state=blocked?tr("locked"):c.cleared()?tr("cleared")
                :c.guards()>0?tr("guards",c.guards()):tr("waiting");
        centered(g,font,state,x+103,y+4,38,c.cleared()?GREEN:blocked?RED:AQUA);
        if (c.tower()) {
            int done=Integer.bitCount(c.mask());
            int count=c.objectives(), step=48/count;
            for (int floor=0;floor<count;floor++)
                pips(g,x+5+step*floor,y+19,step-1,8,(c.mask()>>>floor)&1,1,0xff000000|GREEN);
            centered(g,font,done==count?tr("tower_done"):tr("wave",done,count),x+89,y+18,64,
                    done==count?GREEN:0xffffff);
            return;
        }
        for (int i=0;i<3;i++) {
            int sx=x+3+i*28;
            if (c.wing()==i) g.renderOutline(sx-1,y+15,28,15,0xffffdc85);
            HudIcons.draw(g,SEALS[i],sx,y+17,10);
            boolean clear=(c.mask()&(1<<i))!=0;
            if (clear) {
                g.fill(sx+4,y+25,sx+10,y+28,0xff102914);
                g.fill(sx+5,y+25,sx+10,y+27,0xff7dff7b);
            }
            centered(g,font,tr("wing"+i),sx+18,y+18,16,clear?GREEN:MUTED);
        }
        HudIcons.draw(g,"altar",x+87,y+17,10);
        String gate=(c.mask()&8)!=0?tr("cleared"):c.open()?tr("open"):tr("locked");
        centered(g,font,gate,x+110,y+18,24,c.open()?GREEN:RED);
    }
}
