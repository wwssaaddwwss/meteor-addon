package org.wwss.addon.mixin;

import meteordevelopment.meteorclient.MeteorClient;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.Vec3d;
import org.wwss.addon.events.Event;
import org.wwss.addon.events.TravelEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerEntity.class)
public abstract class BetterElytraPlayerMixin {
    @Inject(method = "travel", at = @At("HEAD"), cancellable = true)
    private void wwss$travelPre(Vec3d movementInput, CallbackInfo ci) {
        PlayerEntity player = (PlayerEntity) (Object) this;
        if (player != MinecraftClient.getInstance().player) return;

        TravelEvent event = new TravelEvent(Event.Stage.Pre, player);
        MeteorClient.EVENT_BUS.post(event);
        if (event.isCancelled()) {
            ci.cancel();
            MeteorClient.EVENT_BUS.post(new TravelEvent(Event.Stage.Post, player));
        }
    }

    @Inject(method = "travel", at = @At("RETURN"))
    private void wwss$travelPost(Vec3d movementInput, CallbackInfo ci) {
        PlayerEntity player = (PlayerEntity) (Object) this;
        if (player != MinecraftClient.getInstance().player) return;
        MeteorClient.EVENT_BUS.post(new TravelEvent(Event.Stage.Post, player));
    }
}
