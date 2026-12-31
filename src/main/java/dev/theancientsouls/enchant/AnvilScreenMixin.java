package dev.theancientsouls.enchant.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.theancientsouls.enchant.BookOverlay;
import dev.theancientsouls.equipment.RepairOverlay;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AnvilScreen;
import net.minecraft.client.gui.screens.inventory.ItemCombinerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AnvilMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AnvilScreen.class)
abstract class AnvilScreenMixin extends ItemCombinerScreen<AnvilMenu> {
    @Unique private RepairOverlay ancient$repair;
    @Unique private BookOverlay ancient$books;

    protected AnvilScreenMixin(AnvilMenu menu, Inventory inventory, Component title, ResourceLocation texture) {
        super(menu, inventory, title, texture);
    }

    @Inject(method = "subInit", at = @At("TAIL"))
    private void ancient$addSelector(CallbackInfo ci) {
        ancient$repair = new RepairOverlay(menu, font, leftPos, topPos, playerInventoryTitle);
        addRenderableWidget(ancient$repair.button());
        ancient$books = new BookOverlay(menu,font,leftPos,topPos);
        for (var button : ancient$books.widgets()) addRenderableWidget(button);
    }

    @Inject(method = "renderBg", at = @At("TAIL"))
    private void ancient$preview(GuiGraphics graphics, float partialTick, int mouseX, int mouseY, CallbackInfo ci) {
        ancient$repair.draw(graphics);
        ancient$books.draw(graphics,mouseX,mouseY);
    }

    @Inject(method = "renderFg", at = @At("TAIL"))
    private void ancient$detail(GuiGraphics graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        ancient$repair.tooltip(graphics, mouseX, mouseY);
        ancient$books.tooltip(graphics,mouseX,mouseY);
    }

    // A click or drag over the extension must never count as dropping the cursor stack.
    @Override protected boolean hasClickedOutside(double x, double y, int left, int top, int button) {
        return (ancient$repair == null || !ancient$repair.contains(x, y))
            && (ancient$books == null || !ancient$books.contains(x,y))
            && super.hasClickedOutside(x, y, left, top, button);
    }

    // Adjust before vanilla measures the label, so the background and pickup color still match.
    @ModifyExpressionValue(method = "renderLabels", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/network/chat/Component;translatable(Ljava/lang/String;[Ljava/lang/Object;)Lnet/minecraft/network/chat/MutableComponent;"))
    private MutableComponent ancient$feeLabel(MutableComponent label) {
        return ancient$repair.feeLabel(label);
    }

    @ModifyConstant(method = "renderLabels", constant = @Constant(intValue = 40))
    private int ancientSouls$showActualFee(int original) {
        return Integer.MAX_VALUE;
    }
}
