package dev.theancientsouls.mixin;

import dev.theancientsouls.clienthud.HudLayout;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** ChatScreen calls ChatComponent directly. Move its origin for both drawing and picking. */
@Mixin(ChatComponent.class)
abstract class ChatMargin {
    @ModifyConstant(method="render",constant=@Constant(intValue=40),require=1)
    private int ancient$drawMargin(int vanilla) {
        return HudLayout.chatMargin();
    }

    @ModifyConstant(method={"screenToChatY","handleChatQueueClicked"},constant=@Constant(doubleValue=40.0),require=2)
    private double ancient$inputMargin(double vanilla) {
        return HudLayout.chatMargin();
    }

    // Keep older lines reachable by scrolling even at maximum chat height.
    @Inject(method="getLinesPerPage",at=@At("RETURN"),cancellable=true)
    private void ancient$pageSize(CallbackInfoReturnable<Integer> cir) {
        int margin=HudLayout.chatMargin();
        int floor=HudLayout.chatFloor();
        if (margin==40 && floor==0) return;
        var mc=Minecraft.getInstance();
        double line=(int)(9*(1+mc.options.chatLineSpacing().get()))*((ChatComponent)(Object)this).getScale();
        int rows=Math.max(1,(int)((mc.getWindow().getGuiScaledHeight()-margin-floor-2)/line));
        if (rows<cir.getReturnValueI()) cir.setReturnValue(rows);
    }
}
