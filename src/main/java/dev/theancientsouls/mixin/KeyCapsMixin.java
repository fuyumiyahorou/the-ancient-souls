package dev.theancientsouls.mixin;

import dev.theancientsouls.clienthud.KeyCaps;
import java.util.function.Consumer;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Do not change the keybind resolver, the controls menu or components belonging to other mods. */
@Mixin(TranslatableContents.class)
abstract class KeyCapsMixin {
    @ModifyVariable(method = "decomposeTemplate", at = @At("HEAD"), argsOnly = true)
    private Consumer<FormattedText> ancient$keyCaps(Consumer<FormattedText> original, String template,
                                                    Consumer<FormattedText> output) {
        var contents = (TranslatableContents)(Object)this;
        String key = contents.getKey();
        if (!key.startsWith("the_ancient_souls.configuration.") &&
                (!key.contains(".the_ancient_souls.") || key.startsWith("key."))) return original;
        if (contents.getArgs().length==0 && !template.contains("{key:")) return original;
        return KeyCaps.decorate(template,original);
    }
}
