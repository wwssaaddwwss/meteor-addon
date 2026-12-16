package org.wwss.addon.mixin;

import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.wwss.addon.modules.w_SpearKill;

/**
 * Widens the client targeting margin of w_SpearKill's locked target only,
 * for aiming tolerance. Does not change the bounding box or server-side
 * hit detection; stacks with Meteor's own Hitboxes module.
 */
@Mixin(Entity.class)
public abstract class SpearKillEntityMixin {
    @Inject(method = "getTargetingMargin", at = @At("RETURN"), cancellable = true)
    private void wwss$expandTargetingMargin(CallbackInfoReturnable<Float> cir) {
        if (w_SpearKill.INSTANCE == null) return;
        float expand = w_SpearKill.INSTANCE.getHitboxExpand((Entity) (Object) this);
        if (expand > cir.getReturnValue()) cir.setReturnValue(expand);
    }
}
