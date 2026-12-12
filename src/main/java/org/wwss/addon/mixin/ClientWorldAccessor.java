package org.wwss.addon.mixin;

import net.minecraft.client.network.PendingUpdateManager;
import net.minecraft.client.world.ClientWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Accessor for {@link ClientWorld#getPendingUpdateManager()}, needed to send
 * sequenced block-break packets. Ported from LeavesHack's IClientWorld
 * (MrBZBZ/LeavesHack).
 */
@Mixin(ClientWorld.class)
public interface ClientWorldAccessor {
    @Invoker("getPendingUpdateManager")
    PendingUpdateManager invokeGetPendingUpdateManager();
}
