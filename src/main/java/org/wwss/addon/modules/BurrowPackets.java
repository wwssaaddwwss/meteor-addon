package org.wwss.addon.modules;

import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.PendingUpdateManager;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import org.wwss.addon.mixin.ClientWorldAccessor;

/**
 * Shared packet helpers for w_Burrow and w_scaffold_test: position packets,
 * synchronous packet-place block placement and burrow block lookup.
 * Extracted from w_Burrow without behaviour changes.
 */
final class BurrowPackets {
    private BurrowPackets() {
    }

    static void sendPos(MinecraftClient mc, double x, double y, double z) {
        if (mc.player == null || mc.player.networkHandler == null) return;
        mc.player.networkHandler.sendPacket(
            new PlayerMoveC2SPacket.PositionAndOnGround(x, y, z, false, false));
    }

    static void sendLookDown(MinecraftClient mc) {
        if (mc.player == null || mc.player.networkHandler == null) return;
        // Alien snaps the server-side rotation straight down before
        // placing. Send it synchronously: Meteor's Rotations queue
        // would only run the placement callback next tick, after the
        // lagback packet, which breaks the packet order burrow needs.
        mc.player.networkHandler.sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(
            mc.player.getYaw(), 90.0f, false, false));
    }

    /**
     * Place synchronously, in this tick, before the lagback packet.
     * BlockUtils.place with rotate=true queues the interaction in
     * Meteor's Rotations system and only runs it at the start of the
     * next tick, so the lagback would reach the server before the
     * block exists and the setback lands in the wrong place (eyes
     * inside the block). Alien and Meteor's own Burrow both swap,
     * interact and swap back inline.
     */
    static void place(MinecraftClient mc, BlockPos pos, FindItemResult block, boolean packetPlace, boolean airPlace) {
        Direction side = BlockUtils.getPlaceSide(pos);
        boolean placingInAir = side == null;
        if (placingInAir && !airPlace) return;

        if (!block.isHotbar() && !block.isOffhand()) return;

        BlockPos neighbour = placingInAir ? pos : pos.offset(side);
        Direction hitSide = placingInAir ? Direction.DOWN : side.getOpposite();
        Vec3d hit = placingInAir
            ? pos.toCenterPos()
            : new Vec3d(
                pos.getX() + 0.5 + side.getOffsetX() * 0.5,
                pos.getY() + 0.5 + side.getOffsetY() * 0.5,
                pos.getZ() + 0.5 + side.getOffsetZ() * 0.5
            );
        BlockHitResult hitResult = new BlockHitResult(hit, hitSide, neighbour, false);
        if (block.isOffhand()) {
            interact(mc, Hand.OFF_HAND, hitResult, packetPlace);
        } else {
            InvUtils.swap(block.slot(), true);
            interact(mc, Hand.MAIN_HAND, hitResult, packetPlace);
            InvUtils.swapBack();
        }
        mc.player.swingHand(block.isOffhand() ? Hand.OFF_HAND : Hand.MAIN_HAND);
    }

    static void interact(MinecraftClient mc, Hand hand, BlockHitResult hitResult, boolean packetPlace) {
        if (!packetPlace) {
            mc.interactionManager.interactBlock(mc.player, hand, hitResult);
            return;
        }
        // Send the interact packet directly. The jump packets only move
        // the server-side position; the client bounding box still
        // intersects the feet target, so interactBlock's client-side
        // placement check rejects it and no block is ever placed. The
        // server sees the raised position and accepts the placement.
        if (mc.getNetworkHandler() == null || mc.world == null) return;
        try (PendingUpdateManager pending = ((ClientWorldAccessor) mc.world).invokeGetPendingUpdateManager().incrementSequence()) {
            mc.getNetworkHandler().sendPacket(
                new PlayerInteractBlockC2SPacket(hand, hitResult, pending.getSequence()));
        }
    }

    static FindItemResult findBlock(MinecraftClient mc, boolean enderChest, boolean inventorySwap) {
        FindItemResult result = findItem(mc, Items.CRYING_OBSIDIAN, inventorySwap);
        if (result.found()) return result;

        result = findItem(mc, Items.OBSIDIAN, inventorySwap);
        if (result.found()) return result;

        if (enderChest) return findItem(mc, Items.ENDER_CHEST, inventorySwap);

        return new FindItemResult(-1, 0);
    }

    static FindItemResult findItem(MinecraftClient mc, Item item, boolean inventorySwap) {
        FindItemResult result = InvUtils.findInHotbar(item);
        if (result.found()) return result;

        if (!inventorySwap) return new FindItemResult(-1, 0);

        result = InvUtils.find(stack -> stack.isOf(item));
        if (result.found() && result.slot() >= 9) {
            InvUtils.move().from(result.slot()).toHotbar(mc.player.getInventory().getSelectedSlot());
            return InvUtils.findInHotbar(item);
        }

        return new FindItemResult(-1, 0);
    }
}
