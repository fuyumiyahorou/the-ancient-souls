package dev.theancientsouls.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.Window;
import dev.theancientsouls.clienthud.HudLayout;
import dev.theancientsouls.clienthud.SurvivalHud;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.BossHealthOverlay;
import net.minecraft.client.gui.components.LerpingBossEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.BossEvent;
import net.neoforged.neoforge.client.event.CustomizeGuiOverlayEvent.BossEventProgress;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(BossHealthOverlay.class)
abstract class BossHealthOverlayMixin {
    @Unique private HudLayout.Box ancient$column;

    // Vanilla derives k = width/2 - 91 before posting the NeoForge event. Publish the
    // actual anchor even for canceled bars, without changing the window or GuiGraphics.
    @ModifyExpressionValue(method="render", at=@At(value="INVOKE",
            target="Lnet/minecraft/client/gui/GuiGraphics;guiWidth()I"))
    private int ancient$barColumn(int width, GuiGraphics g) {
        ancient$column=SurvivalHud.islandVisible() || SurvivalHud.headingVisible()
                ? HudLayout.bossRegion(width,g.guiHeight()) : null;
        return ancient$column==null ? width : 2*ancient$column.x()+182;
    }

    @ModifyExpressionValue(method="render", at=@At(value="CONSTANT", args="intValue=12"))
    private int ancient$firstBarY(int y) {
        return ancient$column==null ? y : y+ancient$column.y();
    }

    // Shift the vanilla height/3 cutoff with the cursor. Keep custom increments intact.
    @ModifyExpressionValue(method="render", at=@At(value="INVOKE",
            target="Lnet/minecraft/client/gui/GuiGraphics;guiHeight()I"))
    private int ancient$preserveBarCapacity(int height) {
        return ancient$column==null ? height : height+3*ancient$column.y();
    }

    @Unique private boolean ancient$compact(GuiGraphics g,int x) {
        if (ancient$column==null || ancient$column.w()>=182) return false;
        var pose=g.pose();
        pose.pushPose();
        pose.translate(x,0,0);
        pose.scale(ancient$column.w()/182f,1,1);
        pose.translate(-x,0,0);
        return true;
    }

    // External listeners drawing a replacement at the supplied x/y use the same 182-unit
    // coordinate system as vanilla. A canceled event must not leave our pose on the stack.
    @WrapOperation(method="render", at=@At(value="INVOKE",remap=false,
            target="Lnet/neoforged/neoforge/client/ClientHooks;onCustomizeBossEventProgress(Lnet/minecraft/client/gui/GuiGraphics;Lcom/mojang/blaze3d/platform/Window;Lnet/minecraft/client/gui/components/LerpingBossEvent;III)Lnet/neoforged/neoforge/client/event/CustomizeGuiOverlayEvent$BossEventProgress;"))
    private BossEventProgress ancient$custom(GuiGraphics g,Window window,LerpingBossEvent event,int x,int y,int step,
                                             Operation<BossEventProgress> original) {
        boolean compact=ancient$compact(g,x);
        try {
            return original.call(g,window,event,x,y,step);
        } finally {
            if (compact) g.pose().popPose();
        }
    }

    @WrapOperation(method="render", at=@At(value="INVOKE",
            target="Lnet/minecraft/client/gui/components/BossHealthOverlay;drawBar(Lnet/minecraft/client/gui/GuiGraphics;IILnet/minecraft/world/BossEvent;)V"))
    private void ancient$bar(BossHealthOverlay overlay,GuiGraphics g,int x,int y,BossEvent event,Operation<Void> original) {
        boolean compact=ancient$compact(g,x);
        try {
            original.call(overlay,g,x,y,event);
        } finally {
            if (compact) g.pose().popPose();
        }
    }

    @WrapOperation(method="render", at=@At(value="INVOKE",
            target="Lnet/minecraft/client/gui/GuiGraphics;drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;III)I"))
    private int ancient$name(GuiGraphics g,Font font,Component name,int x,int y,int color,Operation<Integer> original) {
        if (ancient$column==null) return original.call(g,font,name,x,y,color);
        int width=ancient$column.w()-2;
        int length=font.width(name);
        if (length>width*3/2) {
            name=Component.literal(font.plainSubstrByWidth(name.getString(),width*3/2-font.width("…"))+"…")
                    .setStyle(name.getStyle());
            length=font.width(name);
        }
        int mid=ancient$column.x()+ancient$column.w()/2;
        if (length<=width) return original.call(g,font,name,mid-length/2,y,color);
        float scale=(float)width/length;
        var pose=g.pose();
        pose.pushPose();
        try {
            pose.translate(mid,y+4*(1-scale),0);
            pose.scale(scale,scale,1);
            return original.call(g,font,name,-length/2,0,color);
        } finally {
            pose.popPose();
        }
    }
}
