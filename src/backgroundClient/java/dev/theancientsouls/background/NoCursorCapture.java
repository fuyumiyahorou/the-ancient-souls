package dev.theancientsouls.background;

import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Both paths normally reposition the system pointer, even on menu transitions. */
@Mixin(MouseHandler.class)
abstract class NoCursorCapture {
    @Inject(method={"grabMouse","releaseMouse"},at=@At("HEAD"),cancellable=true,require=2)
    private void tas$leaveDesktopPointerAlone(CallbackInfo ci) { ci.cancel(); }
}
