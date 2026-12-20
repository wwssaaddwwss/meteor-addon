package org.wwss.addon.modules;

import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.FallingBlock;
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
 * w_scaffold_test: continuous test module comparing scaffold
 * implementations taken from the 1.21+ open-source client list.
 * Unlike w_burrow_test it stays on until toggled off; switching the
 * preset while active resets the preset state.
 *
 * <ul>
 *   <li>scaffold1: Alien Scaffold (NyaNRC4/AlienClient1.21.11, MIT).
 *       Place under the feet, fall back to the nearest placeable
 *       neighbour when the feet cell has no place side, snap rotation
 *       to the hit face and back, tower velocity.y=0.42 while holding
 *       jump standing still (dip to -0.28 after 1.5s).</li>
 *   <li>scaffold2: ThunderHack-Recode Scaffold Grim mode
 *       (Pan4ur/ThunderHack-Recode, GPL-3.0). No client rotation
 *       change: a Full move packet carries the placement rotation
 *       before the interact and the real rotation after it, placement
 *       is skipped while a shrunk bounding box still collides below,
 *       no tower, no safewalk.</li>
 *   <li>scaffold3: Wurst ScaffoldWalk (Wurst-Imperium/Wurst7,
 *       GPL-3.0, Mojang mappings converted to Yarn). Hotbar only,
 *       full-collision non-falling blocks only, searches the feet
 *       cell then neighbours then second neighbours, visible sides
 *       only, 4.25 block reach, look packet only, 4 tick place
 *       delay (rightClickDelay=4).</li>
 *   <li>scaffold4: Southside Telly (BanCN-Re/Southside-3.0.0-
 *       ShiftRecode, MIT, Mojang mappings converted to Yarn).
 *       Auto-jumps while moving on the ground and only places once
 *       airborne for at least 1 tick (PlaceTick=1), rotation pitch
 *       held near 75.5 degrees.</li>
 *   <li>scaffold5: LeavesHack Scaffold+ concept (MrBZBZ/LeavesHack,
 *       AGPL-3.0: concept reimplemented, no code copied). Slab
 *       aware: when a slab is at or next to the feet it prefers slab
 *       items and places at feet level, otherwise normal feet-down
 *       placement with neighbour fallback.</li>
 * </ul>
 */
public class w_ScaffoldTest extends Module {
    public enum Preset {
        scaffold1,
        scaffold2,
        scaffold3,
        scaffold4,
        scaffold5
    }

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgRender = settings.createGroup("Render");

    private final Setting<Preset> preset = sgGeneral.add(new EnumSetting.Builder<Preset>()
        .name("Preset")
        .description("Scaffold implementation to test, stays on until toggled off: scaffold1 Alien feet-down + neighbour fallback + snap rotation + tower, scaffold2 ThunderHack Grim Full-packet rotation with no client rotation change and no tower, scaffold3 Wurst ScaffoldWalk hotbar full blocks + radius search + 4 tick delay, scaffold4 Southside Telly auto-jump airborne placement, scaffold5 LeavesHack slab-aware concept.（要測試的 scaffold 實作，開啟後持續運作直到關閉：scaffold1 Alien 腳下放置＋鄰格 fallback＋snap 轉頭＋tower、scaffold2 ThunderHack Grim 用 Full 包帶轉頭不改客戶端視角且無 tower、scaffold3 Wurst ScaffoldWalk 只用快捷欄完整方塊＋半徑搜尋＋4 tick 延遲、scaffold4 Southside Telly 自動跳躍空中放置、scaffold5 LeavesHack 半磚感知概念）")
        .defaultValue(Preset.scaffold1)
        .onChanged(value -> resetState())
        .build());

    private final Setting<Boolean> render = sgRender.add(new BoolSetting.Builder()
        .name("Render")
        .description("Render a box at the last placed block.（在最後放置的方塊渲染框）")
        .defaultValue(true)
        .build());

    private BlockPos lastPlaced;
    private int placeCooldown;
    private int towerTicks;
    private int airborneTicks;

    public w_ScaffoldTest() {
        super(wwssAddon.CATEGORY, "w_scaffold_test", "Test module comparing scaffold1~5 scaffold implementations from other clients, stays on until toggled off.（測試用模塊，比較 scaffold1~5 五種其他客戶端的 scaffold 實作，開啟後持續運作直到關閉）");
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
        placeCooldown = 0;
        towerTicks = 0;
        airborneTicks = 0;
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.player == null || mc.world == null) return;
        if (placeCooldown > 0) placeCooldown--;
        if (mc.player.isOnGround()) airborneTicks = 0;
        else airborneTicks++;

        switch (preset.get()) {
            case scaffold1 -> tickAlien();
            case scaffold2 -> tickThunderGrim();
            case scaffold3 -> tickWurst();
            case scaffold4 -> tickSouthsideTelly();
            case scaffold5 -> tickLeavesSlab();
        }
    }

    // scaffold1: Alien. Feet-down, neighbour fallback, snap rotation, tower.
    private void tickAlien() {
        int slot = findHotbarBlock(false, false);
        if (slot == -1) return;
        BlockPos placePos = mc.player.getBlockPos().down();
        if (!canPlaceAt(placePos)) return;
        if (BlockUtils.getPlaceSide(placePos) == null) {
            BlockPos best = nearestPlaceableNeighbour(placePos);
            if (best == null) return;
            placePos = best;
        }
        if (place(placePos, slot, RotationMode.SNAP_PACKET, false)) {
            tower();
        }
    }

    // scaffold2: ThunderHack Grim. Full-packet rotation, no tower/safewalk.
    private void tickThunderGrim() {
        if (mc.player.isSneaking()) return;
        // Grim offset 0.3: skip while the shrunk box still collides below.
        Box shrunk = mc.player.getBoundingBox().expand(-0.3, 0, -0.3).offset(0, -0.5, 0);
        if (mc.world.getBlockCollisions(mc.player, shrunk).iterator().hasNext()) return;
        int slot = findHotbarBlock(false, false);
        if (slot == -1) return;
        BlockPos placePos = mc.player.getBlockPos().down();
        if (!canPlaceAt(placePos)) return;
        if (BlockUtils.getPlaceSide(placePos) == null) {
            BlockPos best = nearestPlaceableNeighbour(placePos);
            if (best == null) return;
            placePos = best;
        }
        place(placePos, slot, RotationMode.FULL_PACKET, true);
    }

    // scaffold3: Wurst ScaffoldWalk. Radius search, visible side, delay.
    private void tickWurst() {
        if (placeCooldown > 0) return;
        int slot = findHotbarBlock(true, true);
        if (slot == -1) return;
        BlockPos below = mc.player.getBlockPos().down();
        if (!mc.world.getBlockState(below).isReplaceable()) return;
        if (wurstPlace(below, slot)) return;
        for (Direction side : Direction.values()) {
            if (wurstPlace(below.offset(side), slot)) return;
        }
        for (Direction side : Direction.values()) {
            for (Direction side2 : Direction.values()) {
                if (side2.ordinal() < side.ordinal()) continue;
                if (side.getOpposite() == side2) continue;
                if (wurstPlace(below.offset(side).offset(side2), slot)) return;
            }
        }
    }

    private boolean wurstPlace(BlockPos pos, int slot) {
        if (!mc.world.getBlockState(pos).isReplaceable()) return false;
        Vec3d eyes = mc.player.getEyePos();
        for (Direction side : Direction.values()) {
            BlockPos neighbour = pos.offset(side);
            Direction hitSide = side.getOpposite();
            // Only sides facing away from the player are visible.
            if (eyes.squaredDistanceTo(pos.toCenterPos()) >= eyes.squaredDistanceTo(neighbour.toCenterPos())) continue;
            if (mc.world.getBlockState(neighbour).isReplaceable()) continue;
            Vec3d hit = neighbour.toCenterPos().add(
                hitSide.getOffsetX() * 0.5, hitSide.getOffsetY() * 0.5, hitSide.getOffsetZ() * 0.5);
            if (eyes.squaredDistanceTo(hit) > 18.0625) continue; // 4.25 blocks
            sendLook(hit);
            swapPlace(slot, new BlockHitResult(hit, hitSide, neighbour, false), false);
            placeCooldown = 4;
            lastPlaced = pos;
            return true;
        }
        return false;
    }

    // scaffold4: Southside Telly. Auto-jump, place while airborne.
    private void tickSouthsideTelly() {
        boolean moving = mc.options.forwardKey.isPressed() || mc.options.backKey.isPressed()
            || mc.options.leftKey.isPressed() || mc.options.rightKey.isPressed();
        if (moving && mc.player.isOnGround() && !mc.options.jumpKey.isPressed()) {
            mc.player.jump();
            return;
        }
        if (airborneTicks < 1) return;
        int slot = findHotbarBlock(false, false);
        if (slot == -1) return;
        BlockPos placePos = mc.player.getBlockPos().down();
        if (!canPlaceAt(placePos)) return;
        if (BlockUtils.getPlaceSide(placePos) == null) {
            BlockPos best = nearestPlaceableNeighbour(placePos);
            if (best == null) return;
            placePos = best;
        }
        place(placePos, slot, RotationMode.TELLY_PITCH, false);
    }

    // scaffold5: LeavesHack slab-aware concept, reimplemented.
    private void tickLeavesSlab() {
        if (mc.player.isUsingItem()) return;
        BlockPos feet = mc.player.getBlockPos();
        boolean slabMode = mc.world.getBlockState(feet).getBlock() instanceof SlabBlock;
        for (Direction side : Direction.values()) {
            if (side == Direction.UP || side == Direction.DOWN) continue;
            if (mc.world.getBlockState(feet.offset(side)).getBlock() instanceof SlabBlock) slabMode = true;
        }
        int slot = slabMode ? findHotbarSlab() : findHotbarBlock(false, false);
        if (slot == -1) slot = findHotbarBlock(false, false);
        if (slot == -1) return;

        BlockPos placePos;
        if (slabMode && mc.world.getBlockState(feet).getBlock() instanceof SlabBlock) {
            placePos = feet.offset(mc.player.getHorizontalFacing());
        } else if (slabMode) {
            placePos = feet;
        } else {
            placePos = feet.down();
        }
        if (!mc.world.getBlockState(placePos).isReplaceable()) return;
        if (BlockUtils.getPlaceSide(placePos) == null) {
            BlockPos best = nearestPlaceableNeighbour(placePos);
            if (best == null) return;
            placePos = best;
        }
        place(placePos, slot, RotationMode.SNAP_PACKET, false);
    }

    private enum RotationMode {
        SNAP_PACKET,
        FULL_PACKET,
        TELLY_PITCH
    }

    private boolean place(BlockPos pos, int slot, RotationMode mode, boolean packetInteract) {
        Direction side = BlockUtils.getPlaceSide(pos);
        if (side == null) return false;
        BlockPos neighbour = pos.offset(side);
        Direction hitSide = side.getOpposite();
        Vec3d hit = neighbour.toCenterPos().add(
            hitSide.getOffsetX() * 0.5, hitSide.getOffsetY() * 0.5, hitSide.getOffsetZ() * 0.5);
        BlockHitResult hitResult = new BlockHitResult(hit, hitSide, neighbour, false);
        float[] rotation = rotationTo(hit);
        switch (mode) {
            case SNAP_PACKET -> sendLook(rotation[0], rotation[1]);
            case FULL_PACKET -> sendFull(rotation[0], rotation[1]);
            case TELLY_PITCH -> sendLook(rotation[0], 75.5f);
        }
        swapPlace(slot, hitResult, packetInteract);
        if (mode == RotationMode.FULL_PACKET) {
            sendFull(mc.player.getYaw(), mc.player.getPitch());
        } else {
            sendLook(mc.player.getYaw(), mc.player.getPitch());
        }
        lastPlaced = pos;
        return true;
    }

    private void swapPlace(int slot, BlockHitResult hitResult, boolean packetInteract) {
        InvUtils.swap(slot, true);
        if (packetInteract) {
            BurrowPackets.interact(mc, Hand.MAIN_HAND, hitResult, true);
        } else {
            mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, hitResult);
        }
        InvUtils.swapBack();
        mc.player.swingHand(Hand.MAIN_HAND);
    }

    private void tower() {
        boolean moving = mc.options.forwardKey.isPressed() || mc.options.backKey.isPressed()
            || mc.options.leftKey.isPressed() || mc.options.rightKey.isPressed();
        if (mc.options.jumpKey.isPressed() && !moving) {
            towerTicks++;
            double velocityY = towerTicks > 30 ? -0.28 : 0.42;
            if (towerTicks > 30) towerTicks = 0;
            mc.player.setVelocity(0, velocityY, 0);
        } else {
            towerTicks = 0;
        }
    }

    private boolean canPlaceAt(BlockPos pos) {
        return mc.world.getBlockState(pos).isReplaceable();
    }

    private BlockPos nearestPlaceableNeighbour(BlockPos placePos) {
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (Direction side : Direction.values()) {
            if (side == Direction.UP) continue;
            BlockPos candidate = placePos.offset(side);
            if (!canPlaceAt(candidate)) continue;
            if (BlockUtils.getPlaceSide(candidate) == null) continue;
            double distance = mc.player.squaredDistanceTo(candidate.toCenterPos());
            if (distance < bestDistance) {
                bestDistance = distance;
                best = candidate;
            }
        }
        return best;
    }

    private int findHotbarBlock(boolean fullCollisionOnly, boolean skipFalling) {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (!(stack.getItem() instanceof BlockItem blockItem)) continue;
            Block block = blockItem.getBlock();
            if (skipFalling && block instanceof FallingBlock) continue;
            if (fullCollisionOnly) {
                BlockState state = block.getDefaultState();
                if (!state.isFullCube(mc.world, BlockPos.ORIGIN)) continue;
            }
            return i;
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

    private void sendLook(Vec3d target) {
        float[] rotation = rotationTo(target);
        sendLook(rotation[0], rotation[1]);
    }

    private void sendLook(float yaw, float pitch) {
        mc.player.networkHandler.sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(
            yaw, pitch, mc.player.isOnGround(), mc.player.horizontalCollision));
    }

    private void sendFull(float yaw, float pitch) {
        mc.player.networkHandler.sendPacket(new PlayerMoveC2SPacket.Full(
            mc.player.getX(), mc.player.getY(), mc.player.getZ(),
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
