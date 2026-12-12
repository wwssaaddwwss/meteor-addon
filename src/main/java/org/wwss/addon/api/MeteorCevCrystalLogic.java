package org.wwss.addon.api;

import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ExperienceOrbEntity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.projectile.ArrowEntity;
import net.minecraft.entity.projectile.thrown.ExperienceBottleEntity;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/**
 * Default {@link CevCrystalLogic} implementation built on Meteor's own API
 * ({@link BlockUtils}, {@link InvUtils}, {@link Rotations}).
 *
 * <p>This is the logic w_CevBreaker uses when its {@code CrystalLogic}
 * setting is set to {@code Meteor} (the default).
 */
public class MeteorCevCrystalLogic implements CevCrystalLogic {
    private MinecraftClient mc() {
        return MinecraftClient.getInstance();
    }

    @Override
    public boolean canPlaceCrystal(BlockPos crystalPos) {
        MinecraftClient mc = mc();
        if (mc.world == null) return false;
        if (!mc.world.isAir(crystalPos)) return false;

        BlockPos basePos = crystalPos.down();
        if (!mc.world.getBlockState(basePos).isOf(Blocks.OBSIDIAN)
            && !mc.world.getBlockState(basePos).isOf(Blocks.BEDROCK)) return false;

        for (Entity entity : mc.world.getOtherEntities(mc.player, new Box(crystalPos))) {
            if (!entity.isAlive()) continue;
            if (entity instanceof ItemEntity || entity instanceof ExperienceOrbEntity
                || entity instanceof ExperienceBottleEntity || entity instanceof ArrowEntity) continue;
            return false;
        }
        return true;
    }

    @Override
    public boolean placeBase(BlockPos basePos, boolean inventorySwap, boolean rotate) {
        FindItemResult obsidian = findItem(Items.OBSIDIAN, inventorySwap);
        if (!obsidian.found()) return false;

        // checkEntities=false: the base goes right next to the target's head,
        // where the target entity itself may intersect the placement box.
        return BlockUtils.place(basePos, obsidian, rotate, 100, true, false);
    }

    @Override
    public boolean placeCrystal(BlockPos basePos, boolean inventorySwap, boolean rotate) {
        MinecraftClient mc = mc();
        if (mc.player == null || mc.interactionManager == null) return false;

        FindItemResult crystal = findItem(Items.END_CRYSTAL, inventorySwap);
        if (!crystal.found() || !crystal.isHotbar()) return false;

        Runnable place = () -> {
            Vec3d hit = new Vec3d(basePos.getX() + 0.5, basePos.getY() + 1.0, basePos.getZ() + 0.5);
            InvUtils.swap(crystal.slot(), true);
            mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND,
                new BlockHitResult(hit, Direction.UP, basePos, false));
            InvUtils.swapBack();
        };

        if (rotate) {
            Vec3d center = basePos.toCenterPos();
            Rotations.rotate(Rotations.getYaw(center), Rotations.getPitch(center), 100, place);
        } else {
            place.run();
        }
        return true;
    }

    @Override
    public EndCrystalEntity findCrystal(BlockPos crystalPos) {
        MinecraftClient mc = mc();
        if (mc.world == null) return null;

        for (Entity entity : mc.world.getOtherEntities(mc.player, new Box(crystalPos))) {
            if (entity instanceof EndCrystalEntity crystal && crystal.isAlive()) return crystal;
        }
        return null;
    }

    @Override
    public void detonate(EndCrystalEntity crystal, boolean rotate) {
        MinecraftClient mc = mc();
        if (mc.player == null || mc.interactionManager == null) return;

        Runnable attack = () -> {
            mc.interactionManager.attackEntity(mc.player, crystal);
            mc.player.swingHand(Hand.MAIN_HAND);
        };

        if (rotate) {
            Rotations.rotate(Rotations.getYaw(crystal), Rotations.getPitch(crystal), 100, attack);
        } else {
            attack.run();
        }
    }

    private FindItemResult findItem(Item item, boolean inventorySwap) {
        MinecraftClient mc = mc();
        FindItemResult result = InvUtils.findInHotbar(item);
        if (result.found() || !inventorySwap || mc.player == null) return result;

        result = InvUtils.find(stack -> stack.isOf(item));
        if (result.found() && result.slot() >= 9) {
            InvUtils.move().from(result.slot()).toHotbar(mc.player.getInventory().getSelectedSlot());
            return InvUtils.findInHotbar(item);
        }
        return result;
    }
}
