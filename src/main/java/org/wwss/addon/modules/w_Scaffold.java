package org.wwss.addon.modules;

import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.SlabBlock;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import org.wwss.addon.wwssAddon;

/**
 * w_scaffold: formal scaffold merging the two presets verified on
 * 2b2t.xin in w_scaffold_test (2026-12-20): scaffold1 Alien
 * (NyaNRC4/AlienClient1.21.11, MIT) feet-down placement with
 * neighbour fallback, snap rotation and tower, plus scaffold5
 * LeavesHack (MrBZBZ/LeavesHack, AGPL-3.0) slab-aware concept
 * reimplemented without copying code.
 *
 * <p>Tower modes: Normal is the verified Alien tower
 * (velocity.y=0.42 while holding jump standing still, dip to -0.28
 * after 1.5s). The fast-rise modes are opt-in and unverified on
 * 2b2t.xin: Fast is Meteor Client fast-tower (GPL-3.0, constant
 * tower speed, snap down onto the placed block when a block is
 * above the head), Motion and Pulldown are LiquidBounce tower
 * modes (GPL-3.0, Mojang mappings converted to Yarn): Motion
 * re-applies 0.42 once 0.78 blocks above the jump-off height after
 * snapping Y to the integer below, Pulldown sets velocity.y=-1.0
 * near the jump apex so the player lands on the placed block and
 * can jump again sooner.
 */
public class w_Scaffold extends Module {
    public enum TowerMode {
        Normal,
        Fast,
        Motion,
        Pulldown
    }

    // All functional settings live in the default General group with no
    // visible() conditions, like w_scaffold_test Preset and w_burrow
    // Lag Mode: Tower Mode was previously in a collapsible "Tower"
    // group gated by visible(tower::get) and the user could not select
    // a mode in game (2026-12-20).
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgRender = settings.createGroup("Render");

    private final Setting<Boolean> slabAware = sgGeneral.add(new BoolSetting.Builder()
        .name("Slab Aware")
        .description("When a slab is at or next to the feet, prefer slab items and place at feet level (LeavesHack Scaffold+ concept).（腳邊有半磚時優先拿半磚並在腳層放置，LeavesHack Scaffold+ 概念）")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> sneakDown = sgGeneral.add(new BoolSetting.Builder()
        .name("Sneak Down")
        .description("While sneaking, extend the bridge one block lower: place under the feet two cells down first, then place in front of that block. No tower while sneaking.（蹲下時橋面往下一格延伸：先在腳下第二格放方塊，再放置在它前方；蹲下時不 tower）")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> tower = sgGeneral.add(new BoolSetting.Builder()
        .name("Tower")
        .description("Tower up while holding jump standing still.（站立按住跳躍時向上搭塔）")
        .defaultValue(true)
        .build());

    private final Setting<TowerMode> towerMode = sgGeneral.add(new EnumSetting.Builder<TowerMode>()
        .name("Tower Mode")
        .description("Normal is the Alien tower verified on 2b2t.xin (velocity.y=0.42, dip -0.28 after 1.5s). Fast (Meteor fast-tower), Motion and Pulldown (LiquidBounce) are faster-rise modes, opt-in and unverified on 2b2t.xin.（Normal 是已在 2b2t.xin 驗證的 Alien tower（velocity.y=0.42，1.5 秒後 dip -0.28）；Fast（Meteor fast-tower）、Motion 與 Pulldown（LiquidBounce）是快速上升模式，需自行開啟，尚未在 2b2t.xin 驗證）")
        .defaultValue(TowerMode.Normal)
        .build());

    private final Setting<Double> towerSpeed = sgGeneral.add(new DoubleSetting.Builder()
        .name("Tower Speed")
        .description("Fast mode only: constant upward velocity while towering (Meteor default 0.5).（僅 Fast 模式：搭塔時固定上升速度，Meteor 預設 0.5）")
        .defaultValue(0.5).min(0.42).max(1.0).sliderMin(0.42).sliderMax(1.0)
        .build());

    private final Setting<Boolean> render = sgRender.add(new BoolSetting.Builder()
        .name("Render")
        .description("Render a box at the last placed block.（在最後放置的方塊渲染框）")
        .defaultValue(true)
        .build());

    private BlockPos lastPlaced;
    private int towerTicks;
    private double jumpOffY = Double.NaN;

    public w_Scaffold() {
        super(wwssAddon.CATEGORY, "w_scaffold", "Scaffold verified on 2b2t.xin: Alien feet-down placement with neighbour fallback, snap rotation and tower, plus slab-aware placement and opt-in fast-rise tower modes.（已在 2b2t.xin 驗證的 scaffold：Alien 腳下放置＋鄰格 fallback＋snap 轉頭＋tower，加上半磚感知放置與可選快速上升 tower 模式）");
    }

    @Override
    public void onActivate() {
        resetState();
    }

    @Override
    public void onDeactivate() {
        resetState();
    }

    private void resetState() {
        lastPlaced = null;
        towerTicks = 0;
        jumpOffY = Double.NaN;
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.player == null || mc.world == null) return;
        if (mc.player.isUsingItem()) return;

        BlockPos feet = mc.player.getBlockPos();

        if (sneakDown.get() && mc.options.sneakKey.isPressed()) {
            tickSneakDown(feet);
            return;
        }

        boolean slabMode = slabAware.get() && isSlabMode(feet);
        int slot = slabMode ? findHotbarSlab() : -1;
        if (slot == -1) slot = findHotbarBlock();
        if (slot == -1) return;

        BlockPos placePos;
        if (slabMode && mc.world.getBlockState(feet).getBlock() instanceof SlabBlock) {
            placePos = feet.offset(mc.player.getHorizontalFacing());
        } else if (slabMode) {
            placePos = feet;
        } else {
            placePos = feet.down();
        }

        boolean placed = false;
        if (mc.world.getBlockState(placePos).isReplaceable()) {
            if (BlockUtils.getPlaceSide(placePos) == null) {
                BlockPos best = nearestPlaceableNeighbour(placePos);
                if (best != null) placePos = best;
            }
            placed = place(placePos, slot);
        }

        if (tower.get()) tickTower(placed);
    }

    /**
     * Sneak Down: extend the bridge one block lower than usual.
     * Place the support two cells below the feet first, then place
     * the target in front of that support (same level, one cell
     * lower than the normal feet-down bridge), so the target always
     * has the support's front face to place against. If the support
     * cannot be placed this tick the target is retried next tick
     * once the support exists. Tower never runs while sneaking.
     */
    private void tickSneakDown(BlockPos feet) {
        int slot = findHotbarBlock();
        if (slot == -1) return;

        BlockPos support = feet.down(2);
        BlockPos target = support.offset(mc.player.getHorizontalFacing());
        if (!mc.world.getBlockState(target).isReplaceable()) return;

        if (mc.world.getBlockState(support).isReplaceable()) {
            place(support, slot);
        }
        if (!mc.world.getBlockState(support).isReplaceable()) {
            place(target, slot);
        }
    }

    private boolean isSlabMode(BlockPos feet) {
        if (mc.world.getBlockState(feet).getBlock() instanceof SlabBlock) return true;
        for (Direction side : Direction.values()) {
            if (side == Direction.UP || side == Direction.DOWN) continue;
            if (mc.world.getBlockState(feet.offset(side)).getBlock() instanceof SlabBlock) return true;
        }
        return false;
    }

    private boolean place(BlockPos pos, int slot) {
        Direction side = BlockUtils.getPlaceSide(pos);
        if (side == null) return false;
        BlockPos neighbour = pos.offset(side);
        Direction hitSide = side.getOpposite();
        Vec3d hit = neighbour.toCenterPos().add(
            hitSide.getOffsetX() * 0.5, hitSide.getOffsetY() * 0.5, hitSide.getOffsetZ() * 0.5);
        BlockHitResult hitResult = new BlockHitResult(hit, hitSide, neighbour, false);
        float[] rotation = rotationTo(hit);
        sendLook(rotation[0], rotation[1]);
        InvUtils.swap(slot, true);
        mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, hitResult);
        InvUtils.swapBack();
        mc.player.swingHand(Hand.MAIN_HAND);
        sendLook(mc.player.getYaw(), mc.player.getPitch());
        lastPlaced = pos;
        return true;
    }

    private void tickTower(boolean placed) {
        boolean moving = mc.options.forwardKey.isPressed() || mc.options.backKey.isPressed()
            || mc.options.leftKey.isPressed() || mc.options.rightKey.isPressed();
        if (!mc.options.jumpKey.isPressed() || moving) {
            towerTicks = 0;
            jumpOffY = Double.NaN;
            return;
        }

        switch (towerMode.get()) {
            case Normal -> {
                // Alien tower, verified on 2b2t.xin: only after a placement.
                if (!placed) return;
                towerTicks++;
                double velocityY = towerTicks > 30 ? -0.28 : 0.42;
                if (towerTicks > 30) towerTicks = 0;
                mc.player.setVelocity(0, velocityY, 0);
            }
            case Fast -> {
                // Meteor fast-tower: constant speed, snap down when blocked above.
                Vec3d velocity = mc.player.getVelocity();
                Box above = mc.player.getBoundingBox().offset(0, 1, 0);
                if (!mc.world.getBlockCollisions(mc.player, above).iterator().hasNext()) {
                    mc.player.setVelocity(velocity.x, towerSpeed.get(), velocity.z);
                } else {
                    mc.player.setVelocity(velocity.x, Math.ceil(mc.player.getY()) - mc.player.getY(), velocity.z);
                    mc.player.setOnGround(true);
                }
            }
            case Motion -> {
                // LiquidBounce Motion: re-apply 0.42 at +0.78, Y snapped down.
                if (mc.player.isOnGround()) jumpOffY = mc.player.getY();
                if (Double.isNaN(jumpOffY)) return;
                if (mc.player.getY() > jumpOffY + 0.78) {
                    mc.player.setPosition(mc.player.getX(), Math.floor(mc.player.getY()), mc.player.getZ());
                    Vec3d velocity = mc.player.getVelocity();
                    mc.player.setVelocity(velocity.x, 0.42, velocity.z);
                    jumpOffY = mc.player.getY();
                }
            }
            case Pulldown -> {
                // LiquidBounce Pulldown: real jump, slam down near apex.
                if (mc.player.isOnGround()) {
                    mc.player.jump();
                } else if (mc.player.getVelocity().y < 0.1
                    && !mc.world.getBlockState(mc.player.getBlockPos().down()).isReplaceable()) {
                    Vec3d velocity = mc.player.getVelocity();
                    mc.player.setVelocity(velocity.x, -1.0, velocity.z);
                }
            }
        }
    }

    private BlockPos nearestPlaceableNeighbour(BlockPos placePos) {
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (Direction side : Direction.values()) {
            if (side == Direction.UP) continue;
            BlockPos candidate = placePos.offset(side);
            if (!mc.world.getBlockState(candidate).isReplaceable()) continue;
            if (BlockUtils.getPlaceSide(candidate) == null) continue;
            double distance = mc.player.squaredDistanceTo(candidate.toCenterPos());
            if (distance < bestDistance) {
                bestDistance = distance;
                best = candidate;
            }
        }
        return best;
    }

    private int findHotbarBlock() {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (stack.getItem() instanceof BlockItem) return i;
        }
        return -1;
    }

    private int findHotbarSlab() {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (stack.getItem() instanceof BlockItem blockItem && blockItem.getBlock() instanceof SlabBlock) return i;
        }
        return -1;
    }

    private float[] rotationTo(Vec3d target) {
        Vec3d eyes = mc.player.getEyePos();
        double dx = target.x - eyes.x;
        double dy = target.y - eyes.y;
        double dz = target.z - eyes.z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float pitch = (float) (-Math.toDegrees(Math.atan2(dy, horizontal)));
        return new float[]{yaw, pitch};
    }

    private void sendLook(float yaw, float pitch) {
        mc.player.networkHandler.sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(
            yaw, pitch, mc.player.isOnGround(), mc.player.horizontalCollision));
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (!render.get() || lastPlaced == null) return;
        event.renderer.box(new Box(lastPlaced),
            new SettingColor(255, 255, 255, 50), new SettingColor(255, 255, 255, 255),
            ShapeMode.Both, 0);
    }
}
