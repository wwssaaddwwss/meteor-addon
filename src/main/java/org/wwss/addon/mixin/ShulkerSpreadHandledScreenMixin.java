package org.wwss.addon.mixin;

import meteordevelopment.meteorclient.systems.modules.Modules;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.wwss.addon.modules.w_ShulkerSpread;

/**
 * Hooks w_ShulkerSpread into every container screen: panels are
 * drawn after the screen renders, clicks and wheel scrolling over
 * the panel column are consumed, everything else passes through to
 * the vanilla screen unchanged.
 */
@Mixin(HandledScreen.class)
public abstract class ShulkerSpreadHandledScreenMixin {
    private w_ShulkerSpread wwss$module() {
        w_ShulkerSpread module = Modules.get().get(w_ShulkerSpread.class);
        return module != null && module.isActive() ? module : null;
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void wwss$renderSpread(DrawContext context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        w_ShulkerSpread module = wwss$module();
        if (module != null) {
            module.renderSpread((HandledScreen<?>) (Object) this, context, mouseX, mouseY);
        }
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void wwss$clickSpread(Click click, boolean doubled, CallbackInfoReturnable<Boolean> cir) {
        w_ShulkerSpread module = wwss$module();
        if (module != null && module.clickSpread((HandledScreen<?>) (Object) this, click.x(), click.y(), click.button())) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "mouseScrolled", at = @At("HEAD"), cancellable = true)
    private void wwss$scrollSpread(double mouseX, double mouseY, double horizontalAmount, double verticalAmount, CallbackInfoReturnable<Boolean> cir) {
        w_ShulkerSpread module = wwss$module();
        if (module != null && module.scrollSpread(mouseX, mouseY, verticalAmount)) {
            cir.setReturnValue(true);
        }
    }
}
