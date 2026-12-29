package org.wwss.addon.mixin;

import net.minecraft.client.input.Input;
import net.minecraft.client.input.KeyboardInput;
import net.minecraft.util.PlayerInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.wwss.addon.modules.w_Scaffold;

/**
 * Sneak key interception for w_scaffold Sneak Down: while the
 * descent context is active (see w_Scaffold.shouldInterceptSneakKey),
 * clear the sneak flag from the assembled player input so the player
 * never actually sneaks - no sneaking pose or hitbox shrink, no
 * sneak slowdown, no vanilla edge protection sticking them on the
 * bridge edge, and no sneak state in the input packet sent to the
 * server. The module itself reads the raw sneak key binding, so
 * Sneak Down placement still triggers. Outside that context the
 * input is left untouched and sneak behaves normally.
 */
@Mixin(KeyboardInput.class)
public abstract class ScaffoldSneakInputMixin extends Input {
    @Inject(method = "tick", at = @At("RETURN"))
    private void wwss$interceptSneakKey(CallbackInfo ci) {
        if (!playerInput.sneak() || !w_Scaffold.shouldInterceptSneakKey()) return;
        playerInput = new PlayerInput(
            playerInput.forward(), playerInput.backward(),
            playerInput.left(), playerInput.right(),
            playerInput.jump(), false, playerInput.sprint());
    }
}
