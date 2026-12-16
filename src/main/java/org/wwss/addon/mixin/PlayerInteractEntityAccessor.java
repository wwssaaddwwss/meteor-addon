package org.wwss.addon.mixin;

import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Accessor for the private fields of {@link PlayerInteractEntityC2SPacket},
 * needed by w_MaceKill to identify the attack target and preserve the
 * sneaking flag when re-sending the attack after the fake fall.
 */
@Mixin(PlayerInteractEntityC2SPacket.class)
public interface PlayerInteractEntityAccessor {
    @Accessor("entityId")
    int getEntityId();

    @Accessor("playerSneaking")
    boolean isPlayerSneaking();
}
