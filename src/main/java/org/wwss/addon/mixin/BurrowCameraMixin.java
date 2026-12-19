package org.wwss.addon.mixin;

import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.wwss.addon.modules.w_Burrow;

/**
 * Hide Jump for w_Burrow's RealJump mode: while the camera lock is
 * active, pin the first-person camera Y to the pre-jump eye height so
 * the real jump is not visible. Render only; player physics, position
 * and packets are untouched. Third person is left alone, so the player
 * model still visibly jumps there.
 */
@Mixin(Camera.class)
public abstract class BurrowCameraMixin {
    @Shadow
    protected abstract void setPos(double x, double y, double z);

    @Shadow
    public abstract Vec3d getCameraPos();

    @Inject(method = "update", at = @At("RETURN"))
    private void wwss$lockCameraY(World area, Entity focusedEntity, boolean thirdPerson,
                                  boolean inverseView, float tickDelta, CallbackInfo ci) {
        if (thirdPerson || !w_Burrow.isCameraLockActive()) return;
        Vec3d pos = getCameraPos();
        setPos(pos.x, w_Burrow.getLockedCameraY(pos.y), pos.z);
    }
}
