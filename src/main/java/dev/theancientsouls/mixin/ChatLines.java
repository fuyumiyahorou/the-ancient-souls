package dev.theancientsouls.mixin;

import java.util.List;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.gui.components.ChatComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** HUD layout reads only line count and addedTime, never content. Client only. */
@Mixin(ChatComponent.class)
public interface ChatLines {
    @Accessor("trimmedMessages") List<GuiMessage.Line> ancient$lines();
}
