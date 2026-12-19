package org.wwss.addon.mixin;

import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.util.math.MatrixStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.wwss.addon.modules.w_Burrow;

/**
 * Suppresses view bobbing while w_Burrow's Hide Jump camera lock is
 * active, so the locked camera does not shake during the RealJump.
 */
@Mixin(GameRenderer.class)
public abstract class BurrowGameRendererMixin {
    @Inject(method = "bobView", at = @At("HEAD"), cancellable = true)
    private void wwss$suppressBobbing(MatrixStack matrices, float tickDelta, CallbackInfo ci) {
        if (w_Burrow.isCameraLockActive()) ci.cancel();
    }
}
