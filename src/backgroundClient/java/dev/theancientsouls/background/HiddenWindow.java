package dev.theancientsouls.background;

import com.mojang.blaze3d.platform.Window;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import static org.lwjgl.glfw.GLFW.*;

/** Test profiles only. Keep a real OpenGL back buffer, never present a desktop window. */
@Mixin(Window.class)
abstract class HiddenWindow {
    @Shadow @Final private long window;
    @Shadow private boolean fullscreen;
    @Shadow private boolean actuallyFullscreen;

    // Gradle has disabled NeoForge's separate, pre-Mixin splash in the two disposable game directories.
    // Leave setupMinecraftWindow available for graphics mods such as Embeddium.
    @Redirect(method="<init>", at=@At(value="INVOKE",remap=false,
            target="Lorg/lwjgl/glfw/GLFW;glfwDefaultWindowHints()V"))
    private void tas$hiddenDefaults() {
        fullscreen=actuallyFullscreen=false;
        glfwDefaultWindowHints();
        glfwWindowHint(GLFW_VISIBLE,GLFW_FALSE);
        glfwWindowHint(GLFW_FOCUSED,GLFW_FALSE);
        glfwWindowHint(GLFW_FOCUS_ON_SHOW,GLFW_FALSE);
    }

    @Inject(method="<init>",at=@At("RETURN"))
    private void tas$verifyOpen(CallbackInfo ci) {
        tas$checkState(window);
        System.out.println("TAS_BACKGROUND_CREATED visible=0 focused=0 cursor=normal");
    }

    @Inject(method="toggleFullScreen",at=@At("HEAD"),cancellable=true)
    private void tas$stayWindowed(CallbackInfo ci) { ci.cancel(); }

    @Inject(method="updateDisplay",at=@At("HEAD"))
    private void tas$verifyFrame(CallbackInfo ci) { tas$checkState(window); }

    @Inject(method="close",at=@At("HEAD"))
    private void tas$verifyClose(CallbackInfo ci) {
        tas$checkState(window);
        System.out.println("TAS_BACKGROUND_CLOSED visible=0 focused=0 cursor=normal");
    }

    private static void tas$checkState(long handle) {
        if (glfwGetWindowAttrib(handle,GLFW_VISIBLE)!=GLFW_FALSE ||
                glfwGetWindowAttrib(handle,GLFW_FOCUSED)!=GLFW_FALSE ||
                glfwGetInputMode(handle,GLFW_CURSOR)!=GLFW_CURSOR_NORMAL) {
            throw new IllegalStateException("Background test window or cursor state changed");
        }
    }
}
