package org.wwss.addon.modules;

import java.util.ArrayList;
import java.util.List;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ExperienceOrbEntity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.projectile.ArrowEntity;
import net.minecraft.entity.projectile.thrown.ExperienceBottleEntity;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.wwss.addon.wwssAddon;

/**
 * w_Burrow, ported to Meteor from AlienClient's w_Burrow
 * (dev.luminous.mod.modules.impl.combat.w_Burrow, "卡黑曜石").
 *
 * <p>When enabled it jumps the player up with a short sequence of
 * {@link PlayerMoveC2SPacket}s, places an obsidian block (ender chest as a
 * fallback) at the player's feet, and then sends a "lagback" packet sequence
 * so the server puts the player back inside the placed block. That seals the
 * player inside the block, blocking direct melee attacks.
 *
 * <p>The default {@code RealJump} lag mode (the w_burrow_test burrow12
 * preset, verified stable on 2b2t.xin) instead does a real client jump,
 * packet-places at the apex and sends a y+12 lagback; the same-tick packet
 * burst of the other modes is accepted as a legal jump on xin and leaves
 * the player standing on top of the block.
 *
 * <p>Alien-only helpers could not be ported 1:1 and were replaced with
 * Meteor / vanilla equivalents:
 * <ul>
 *   <li>Alien's {@code RotationManager} / {@code AntiCheat} offset -&gt; Meteor's
 *       {@link BlockUtils#place} rotation, with a fixed 0.3 corner offset.</li>
 *   <li>Alien's {@code BlockUtil} / {@code InventoryUtil} -&gt; Meteor's
 *       {@link BlockUtils} / {@link InvUtils}.</li>
 *   <li>Alien's {@code Blink} pause was dropped. Mining detection
 *       ({@code Detect Mining}), {@code Air Place} and the head-fill ender
 *       chest option were merged in from w_burrow2 (TheLiuwentao/Mio-26.2),
 *       which shared the same Alien-derived logic.</li>
 *   <li>The lagback switch in the original was on the enum ordinal; here it
 *       switches on the enum value itself, with the same packet sequences.</li>
 * </ul>
 */
public class w_Burrow extends Module {
    public enum RotateMode {
        Bypass,
        Normal,
        None
    }

    public enum LagBackMode {
        Smart,
        Invalid,
        TrollHack,
        ToVoid,
        ToVoid2,
        Normal,
        Rotation,
        Fly,
        Glide,
        RealJump
    }

    private static final double CORNER_OFFSET = 0.3;
    private static final int REAL_JUMP_TIMEOUT_TICKS = 40;
    private static final double REAL_JUMP_APEX_HEIGHT = 1.12;

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgLagback = settings.createGroup("Lagback");
    private final SettingGroup sgFakeMove = settings.createGroup("Fake Move");

    private final Setting<RotateMode> rotate = sgGeneral.add(new EnumSetting.Builder<RotateMode>()
        .name("Rotate Mode")
        .description("How to rotate while placing. Bypass uses Meteor's rotation, Normal also faces the block, None does not rotate.（放置時的轉向方式，Bypass 用 Meteor 轉向、Normal 會面向方塊、None 不轉向）")
        .defaultValue(RotateMode.Bypass)
        .build());

    private final Setting<LagBackMode> lagMode = sgLagback.add(new EnumSetting.Builder<LagBackMode>()
        .name("Lag Mode")
        .description("How to lag the player back into the block. RealJump (default) does a real jump, places at the apex and sends a y+12 lagback, verified stable on 2b2t.xin; the other modes send a same-tick packet burst after placing.（把玩家拉回方塊內的方式，預設 RealJump 真實跳躍、apex 放置、lagback y+12，2b2t.xin 實測穩定；其他模式是放置後同 tick 送數據包序列）")
        .defaultValue(LagBackMode.RealJump)
        .build());

    private final Setting<Boolean> hideJump = sgLagback.add(new BoolSetting.Builder()
        .name("Hide Jump")
        .description("RealJump only: lock the first-person camera at the pre-jump eye height from jump start until the correction settles, and suppress view bobbing. Render only, physics and packets unchanged; third-person model movement is not hidden.（僅 RealJump：從起跳到校正完成鎖定第一人稱相機在起跳前眼睛高度並抑制視角晃動，只改渲染不改物理與數據包；第三人稱模型移動不隱藏）")
        .defaultValue(true)
        .visible(() -> lagMode.get() == LagBackMode.RealJump)
        .build());

    private final Setting<Double> fallSpeed = sgLagback.add(new DoubleSetting.Builder()
        .name("Fall Speed")
        .description("RealJump only: after the apex placement and lagback, set client vertical velocity to -Fall Speed to drop into the block faster. Default 2.5 verified stable on 2b2t.xin; 0 disables.（僅 RealJump：apex 放置與 lagback 後把客戶端垂直速度設為 -Fall Speed 加速落入方塊，預設 2.5 已在 2b2t.xin 實測穩定，0 為關閉）")
        .defaultValue(2.5).min(0.0).max(3.0).sliderMin(0.0).sliderMax(3.0)
        .visible(() -> lagMode.get() == LagBackMode.RealJump)
        .build());

    private final Setting<LagBackMode> aboveLagMode = sgLagback.add(new EnumSetting.Builder<LagBackMode>()
        .name("Move Lag Mode")
        .description("Lagback mode used when the head is filled / the player is trapped above.（頭部被填或玩家卡在上方時用的拉回模式）")
        .defaultValue(LagBackMode.Smart)
        .build());

    private final Setting<Boolean> disable = sgGeneral.add(new BoolSetting.Builder()
        .name("Disable")
        .description("Disable the module after burrowing.（卡完黑曜石後停用模塊）")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> jumpDisable = sgGeneral.add(new BoolSetting.Builder()
        .name("Jump Disable")
        .description("Disable the module when jumping.（跳躍時停用模塊）")
        .defaultValue(true)
        .visible(() -> !disable.get())
        .build());

    private final Setting<Integer> delay = sgGeneral.add(new IntSetting.Builder()
        .name("Delay")
        .description("Delay in milliseconds after enabling before burrowing.（啟用後延遲多少毫秒才卡黑曜石）")
        .defaultValue(500).min(0).max(1000).sliderMin(0).sliderMax(1000)
        .visible(() -> !disable.get())
        .build());

    private final Setting<Integer> webTime = sgGeneral.add(new IntSetting.Builder()
        .name("Web Time")
        .description("Time in milliseconds to wait after leaving a cobweb before burrowing.（離開蜘蛛網後等待多少毫秒才卡黑曜石）")
        .defaultValue(0).min(0).max(500).sliderMin(0).sliderMax(500)
        .build());

    private final Setting<Boolean> enderChest = sgGeneral.add(new BoolSetting.Builder()
        .name("Ender Chest")
        .description("Use an ender chest if no obsidian is found.（找不到黑曜石時改用終界箱）")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> antiLag = sgGeneral.add(new BoolSetting.Builder()
        .name("Anti Lag")
        .description("Only burrow if the block below the player is solid.（玩家下方是實心方塊時才卡黑曜石）")
        .defaultValue(false)
        .build());

    private final Setting<Boolean> single = sgGeneral.add(new BoolSetting.Builder()
        .name("Single Block")
        .description("If already inside a block, just disable instead of burrowing again.（已在方塊內時直接停用，不再重卡）")
        .defaultValue(false)
        .build());

    private final Setting<Boolean> detectMining = sgGeneral.add(new BoolSetting.Builder()
        .name("Detect Mining")
        .description("Do not place at positions w_PacketMine+ is currently mining.（不在 w_PacketMine+ 正在挖的位置放置）")
        .defaultValue(false)
        .build());

    private final Setting<Boolean> headFill = sgGeneral.add(new BoolSetting.Builder()
        .name("Head Fill")
        .description("Also place a block at head height when trapped above.（卡在上方時也在頭部高度放方塊）")
        .defaultValue(false)
        .build());

    private final Setting<Boolean> headFillEnderChest = sgGeneral.add(new BoolSetting.Builder()
        .name("Head Fill Ender Chest")
        .description("Use ender chests for the head fill placement.（頭部填充改用終界箱）")
        .defaultValue(false)
        .visible(headFill::get)
        .build());

    private final Setting<Boolean> usingPause = sgGeneral.add(new BoolSetting.Builder()
        .name("Using Pause")
        .description("Do not burrow while using an item.（使用物品時不卡黑曜石）")
        .defaultValue(false)
        .build());

    private final Setting<Boolean> down = sgGeneral.add(new BoolSetting.Builder()
        .name("Down")
        .description("Also place blocks below the player's feet.（也在玩家腳下放方塊）")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> noSelfPos = sgGeneral.add(new BoolSetting.Builder()
        .name("No Self Pos")
        .description("Do not place a block exactly at the player's own block position.（不在玩家自身方塊位置放方塊）")
        .defaultValue(false)
        .build());

    private final Setting<Boolean> packetPlace = sgGeneral.add(new BoolSetting.Builder()
        .name("Packet Place")
        .description("Place by sending the interact packet directly, bypassing the client bounding-box check that rejects placing into your own feet.（直接送出互動數據包放置，繞過客戶端碰撞箱檢查，否則放不進自己腳下）")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> airPlace = sgGeneral.add(new BoolSetting.Builder()
        .name("Air Place")
        .description("Allow placing without a supporting block side.（允許無支撐面放置）")
        .defaultValue(false)
        .build());

    private final Setting<Boolean> sound = sgGeneral.add(new BoolSetting.Builder()
        .name("Sound")
        .description("Play a placement sound.（播放放置音效）")
        .defaultValue(true)
        .build());

    private final Setting<Integer> blocksPer = sgGeneral.add(new IntSetting.Builder()
        .name("Blocks Per")
        .description("Maximum blocks to place per burrow attempt.（每次卡黑曜石最多放置的方塊數）")
        .defaultValue(4).min(1).max(4).sliderMin(1).sliderMax(4)
        .build());

    private final Setting<Boolean> breakCrystal = sgGeneral.add(new BoolSetting.Builder()
        .name("Break Crystal")
        .description("Attack end crystals at the placement positions before placing.（放置前先攻擊放置位置的終界水晶）")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> wait = sgGeneral.add(new BoolSetting.Builder()
        .name("Wait")
        .description("Wait instead of disabling when no block can be placed.（放不了方塊時等待而非停用）")
        .defaultValue(true)
        .visible(disable::get)
        .build());

    private final Setting<Boolean> inventorySwap = sgGeneral.add(new BoolSetting.Builder()
        .name("Inventory Swap")
        .description("Also look for obsidian / ender chests in the main inventory, not just the hotbar.（也在主背包找黑曜石或終界箱，不只快捷欄）")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> fakeMove = sgFakeMove.add(new BoolSetting.Builder()
        .name("Fake Move")
        .description("Move to a nearby empty position with packets when trapped above, instead of giving up.（卡在上方時用數據包移到附近空位，不直接放棄）")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> allowCenter = sgFakeMove.add(new BoolSetting.Builder()
        .name("Allow Center")
        .description("Allow moving to a cardinal neighbour as a last resort in Fake Move.（假移動最後手段可移到正方向相鄰格）")
        .defaultValue(true)
        .visible(fakeMove::get)
        .build());

    private final Setting<Double> preCorrect = sgFakeMove.add(new DoubleSetting.Builder()
        .name("Pre Correct")
        .defaultValue(0.25).min(0.0).max(1.0).sliderMin(0.0).sliderMax(1.0)
        .visible(fakeMove::get)
        .build());

    private final Setting<Double> moveDis = sgFakeMove.add(new DoubleSetting.Builder()
        .name("Move Dis")
        .defaultValue(0.25).min(0.0).max(1.0).sliderMin(0.0).sliderMax(1.0)
        .visible(fakeMove::get)
        .build());

    private final Setting<Double> moveDis2 = sgFakeMove.add(new DoubleSetting.Builder()
        .name("Move Dis 2")
        .defaultValue(0.25).min(0.0).max(1.0).sliderMin(0.0).sliderMax(1.0)
        .visible(fakeMove::get)
        .build());

    private final Setting<Double> moveCorrect2 = sgFakeMove.add(new DoubleSetting.Builder()
        .name("Correct")
        .defaultValue(0.25).min(0.0).max(1.0).sliderMin(0.0).sliderMax(1.0)
        .visible(fakeMove::get)
        .build());

    private final Setting<Double> yOffset = sgFakeMove.add(new DoubleSetting.Builder()
        .name("Y Offset")
        .defaultValue(0.01).min(0.0).max(1.0).sliderMin(0.0).sliderMax(1.0)
        .visible(fakeMove::get)
        .build());

    private final Setting<Double> smartX = sgLagback.add(new DoubleSetting.Builder()
        .name("Smart XZ")
        .description("Horizontal search radius for Smart lagback.（Smart 拉回的水平搜尋半徑）")
        .defaultValue(3.0).min(0.0).max(10.0).sliderMin(0.0).sliderMax(10.0)
        .visible(() -> lagMode.get() == LagBackMode.Smart || aboveLagMode.get() == LagBackMode.Smart)
        .build());

    private final Setting<Double> smartUp = sgLagback.add(new DoubleSetting.Builder()
        .name("Smart Up")
        .description("Upward search radius for Smart lagback.（Smart 拉回的向上搜尋半徑）")
        .defaultValue(3.0).min(0.0).max(10.0).sliderMin(0.0).sliderMax(10.0)
        .visible(() -> lagMode.get() == LagBackMode.Smart || aboveLagMode.get() == LagBackMode.Smart)
        .build());

    private final Setting<Double> smartDown = sgLagback.add(new DoubleSetting.Builder()
        .name("Smart Down")
        .description("Downward search radius for Smart lagback.（Smart 拉回的向下搜尋半徑）")
        .defaultValue(3.0).min(0.0).max(10.0).sliderMin(0.0).sliderMax(10.0)
        .visible(() -> lagMode.get() == LagBackMode.Smart || aboveLagMode.get() == LagBackMode.Smart)
        .build());

    private final Setting<Double> smartDistance = sgLagback.add(new DoubleSetting.Builder()
        .name("Smart Distance")
        .description("Minimum distance for a Smart lagback target.（Smart 拉回目標的最小距離）")
        .defaultValue(2.0).min(0.0).max(10.0).sliderMin(0.0).sliderMax(10.0)
        .visible(() -> lagMode.get() == LagBackMode.Smart || aboveLagMode.get() == LagBackMode.Smart)
        .build());

    private final List<BlockPos> placePos = new ArrayList<>();
    private int progress;
    private Vec3d currentPos;
    private long enableTime;
    private long webTimeReset;

    // RealJump state: set when the real jump starts, cleared at the
    // apex placement or on timeout, so it can never stick.
    private boolean realJumpPending;
    private int realJumpTicks;
    private double realJumpBaseX;
    private double realJumpBaseY;
    private double realJumpBaseZ;
    private BlockPos realJumpFeet;
    private final List<BlockPos> realJumpTargets = new ArrayList<>();
    private FindItemResult realJumpBlock;

    // Hide Jump camera lock. Static because it must outlive the module
    // auto-disabling at the apex while the server correction is still
    // in flight; it always expires by timestamp, and the mixins only
    // read it. Render-only: physics and packets are untouched.
    private static final long CAMERA_LOCK_MAX_MS = 2500;
    private static final long CAMERA_LOCK_CORRECTION_MS = 700;
    private static final long CAMERA_LOCK_RELEASE_MS = 200;
    private static volatile long cameraLockEndMillis;
    private static volatile double cameraLockEyeY;

    public static boolean isCameraLockActive() {
        return System.currentTimeMillis() < cameraLockEndMillis;
    }

    /** Locked camera Y, smoothly blending back to the real Y at the end. */
    public static double getLockedCameraY(double actualY) {
        long remaining = cameraLockEndMillis - System.currentTimeMillis();
        if (remaining <= 0) return actualY;
        if (remaining >= CAMERA_LOCK_RELEASE_MS) return cameraLockEyeY;
        double t = 1.0 - (double) remaining / CAMERA_LOCK_RELEASE_MS;
        return cameraLockEyeY + (actualY - cameraLockEyeY) * t;
    }

    private static void lockCamera(double eyeY, long durationMs) {
        cameraLockEyeY = eyeY;
        cameraLockEndMillis = System.currentTimeMillis() + durationMs;
    }

    private static void releaseCameraLock() {
        cameraLockEndMillis = 0;
    }

    public w_Burrow() {
        super(wwssAddon.CATEGORY, "w_burrow", "Puts an obsidian block at your feet to burrow into it, blocking melee attacks.（卡黑曜石，把自己封進腳下的黑曜石方塊裡擋近戰攻擊）");
    }

    @Override
    public void onActivate() {
        progress = 0;
        placePos.clear();
        currentPos = null;
        enableTime = System.currentTimeMillis();
        webTimeReset = 0;
        clearRealJump();
    }

    @Override
    public void onDeactivate() {
        progress = 0;
        placePos.clear();
        currentPos = null;
        // Manual disable mid-jump releases the camera at once. The
        // auto-disable at the apex happens after clearRealJump(), so
        // the lock survives until the correction window expires.
        if (realJumpPending) releaseCameraLock();
        clearRealJump();
    }

    private void clearRealJump() {
        realJumpPending = false;
        realJumpTicks = 0;
        realJumpFeet = null;
        realJumpTargets.clear();
        realJumpBlock = null;
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.player == null || mc.world == null) return;

        // A RealJump in flight takes over the tick: the player is
        // airborne, so the on-ground gate and Jump Disable below must
        // not interfere before the apex placement.
        if (realJumpPending) {
            tickRealJump();
            return;
        }

        if (usingPause.get() && mc.player.isUsingItem()) return;

        if (!disable.get() && jumpDisable.get() && mc.options.jumpKey.isPressed()) {
            toggle();
            return;
        }

        BlockPos feet = mc.player.getBlockPos();
        if (mc.world.getBlockState(feet).isOf(Blocks.COBWEB)) {
            webTimeReset = System.currentTimeMillis();
            return;
        }
        if (System.currentTimeMillis() - webTimeReset < webTime.get()) return;
        if (!disable.get() && System.currentTimeMillis() - enableTime < delay.get()) return;
        if (!mc.player.isOnGround()) return;

        if (antiLag.get()) {
            BlockPos below = feet.down();
            if (mc.world.getBlockState(below).getCollisionShape(mc.world, below).isEmpty()) return;
        }

        if (single.get() && isInsideBlock()) {
            if (disable.get()) toggle();
            return;
        }

        FindItemResult block = findBlock();
        if (!block.found()) {
            warning("No obsidian or ender chest found.");
            toggle();
            return;
        }

        progress = 0;
        placePos.clear();

        double offset = single.get() ? 0.0 : CORNER_OFFSET;
        BlockPos pos1 = floored(mc.player.getX() + offset, mc.player.getY() + 0.5, mc.player.getZ() + offset);
        BlockPos pos2 = floored(mc.player.getX() - offset, mc.player.getY() + 0.5, mc.player.getZ() + offset);
        BlockPos pos3 = floored(mc.player.getX() + offset, mc.player.getY() + 0.5, mc.player.getZ() - offset);
        BlockPos pos4 = floored(mc.player.getX() - offset, mc.player.getY() + 0.5, mc.player.getZ() - offset);
        BlockPos pos5 = floored(mc.player.getX() + offset, mc.player.getY() + 1.5, mc.player.getZ() + offset);
        BlockPos pos6 = floored(mc.player.getX() - offset, mc.player.getY() + 1.5, mc.player.getZ() + offset);
        BlockPos pos7 = floored(mc.player.getX() + offset, mc.player.getY() + 1.5, mc.player.getZ() - offset);
        BlockPos pos8 = floored(mc.player.getX() - offset, mc.player.getY() + 1.5, mc.player.getZ() - offset);
        BlockPos pos9 = floored(mc.player.getX() + offset, mc.player.getY() - 1.0, mc.player.getZ() + offset);
        BlockPos pos10 = floored(mc.player.getX() - offset, mc.player.getY() - 1.0, mc.player.getZ() + offset);
        BlockPos pos11 = floored(mc.player.getX() + offset, mc.player.getY() - 1.0, mc.player.getZ() - offset);
        BlockPos pos12 = floored(mc.player.getX() - offset, mc.player.getY() - 1.0, mc.player.getZ() - offset);

        BlockPos playerPos = feet;

        boolean headFillNow = false;
        if (!(canPlace(pos1) || canPlace(pos2) || canPlace(pos3) || canPlace(pos4))) {
            boolean cantHeadFill = !headFill.get() || (!canPlace(pos5) && !canPlace(pos6) && !canPlace(pos7) && !canPlace(pos8));
            boolean cantDown = !down.get() || (!canPlace(pos9) && !canPlace(pos10) && !canPlace(pos11) && !canPlace(pos12));
            if (cantHeadFill) {
                if (cantDown) {
                    if (!wait.get() && disable.get()) toggle();
                    return;
                }
            } else {
                headFillNow = true;
            }
        }

        BlockPos headPos = feet.up(2);

        attackCrystal(pos1);
        attackCrystal(pos2);
        attackCrystal(pos3);
        attackCrystal(pos4);

        boolean above = headFillNow || mc.player.isCrawling()
            || trapped(headPos) || trapped(headPos.add(1, 0, 0)) || trapped(headPos.add(-1, 0, 0))
            || trapped(headPos.add(0, 0, 1)) || trapped(headPos.add(0, 0, -1))
            || trapped(headPos.add(1, 0, -1)) || trapped(headPos.add(-1, 0, -1))
            || trapped(headPos.add(1, 0, 1)) || trapped(headPos.add(-1, 0, 1));

        if (!above && lagMode.get() == LagBackMode.RealJump) {
            // burrow12 sequence: real jump now, packet-place at the
            // apex, lagback y+12. Fake Move / Smart do not apply here.
            realJumpPending = true;
            realJumpTicks = REAL_JUMP_TIMEOUT_TICKS;
            realJumpBaseX = mc.player.getX();
            realJumpBaseY = mc.player.getY();
            realJumpBaseZ = mc.player.getZ();
            realJumpFeet = playerPos;
            realJumpTargets.clear();
            realJumpTargets.add(pos1);
            realJumpTargets.add(pos2);
            realJumpTargets.add(pos3);
            realJumpTargets.add(pos4);
            realJumpBlock = block;
            if (hideJump.get()) {
                lockCamera(realJumpBaseY + mc.player.getStandingEyeHeight(), CAMERA_LOCK_MAX_MS);
            }
            mc.player.jump();
            return;
        }

        if (above) {
            if (!fakeMove.get()) {
                if (!wait.get() && disable.get()) toggle();
                return;
            }
            if (!fakeMove()) return;
        } else {
            double x = mc.player.getX();
            double y = mc.player.getY();
            double z = mc.player.getZ();
            sendPosPacket(x, y + 0.4199999868869781, z);
            sendPosPacket(x, y + 0.7531999805212017, z);
            sendPosPacket(x, y + 0.9999957640154541, z);
            sendPosPacket(x, y + 1.1661092609382138, z);
            currentPos = new Vec3d(x, y + 1.1661092609382138, z);
        }

        if (rotate.get() == RotateMode.Normal && currentPos != null) {
            // Face the placement: Meteor's BlockUtils already rotates when
            // requested, this only turns the client camera for Normal mode.
            double dx = currentPos.x - mc.player.getX();
            double dz = currentPos.z - mc.player.getZ();
            if (dx * dx + dz * dz > 1.0e-8) {
                mc.player.setYaw((float) Math.toDegrees(Math.atan2(-dx, dz)));
            }
        }

        boolean shouldRotate = rotate.get() != RotateMode.None;
        if (shouldRotate) BurrowPackets.sendLookDown(mc);
        placeBlock(playerPos, block, shouldRotate);
        placeBlock(pos1, block, shouldRotate);
        placeBlock(pos2, block, shouldRotate);
        placeBlock(pos3, block, shouldRotate);
        placeBlock(pos4, block, shouldRotate);

        if (down.get()) {
            placeBlock(pos9, block, shouldRotate);
            placeBlock(pos10, block, shouldRotate);
            placeBlock(pos11, block, shouldRotate);
            placeBlock(pos12, block, shouldRotate);
        }

        if (headFill.get() && above) {
            FindItemResult headBlock = block;
            if (headFillEnderChest.get()) {
                FindItemResult chest = findItem(Items.ENDER_CHEST);
                if (chest.found()) headBlock = chest;
            }
            placeBlock(pos5, headBlock, shouldRotate);
            placeBlock(pos6, headBlock, shouldRotate);
            placeBlock(pos7, headBlock, shouldRotate);
            placeBlock(pos8, headBlock, shouldRotate);
        }

        doLagback(above ? aboveLagMode.get() : lagMode.get());

        if (disable.get()) toggle();
    }

    private void tickRealJump() {
        if (--realJumpTicks <= 0) {
            // Never get stuck waiting for an apex that never comes
            // (e.g. jump blocked by a ceiling).
            clearRealJump();
            releaseCameraLock();
            if (disable.get()) toggle();
            return;
        }

        boolean atApex = mc.player.getY() >= realJumpBaseY + REAL_JUMP_APEX_HEIGHT
            || (mc.player.getVelocity().y < 0 && mc.player.getY() > realJumpBaseY + 1.0);
        if (!atApex) return;

        boolean shouldRotate = rotate.get() != RotateMode.None;
        if (shouldRotate) BurrowPackets.sendLookDown(mc);
        progress = 0;
        placePos.clear();
        placeBlock(realJumpFeet, realJumpBlock, shouldRotate);
        for (BlockPos pos : realJumpTargets) {
            placeBlock(pos, realJumpBlock, shouldRotate);
        }
        sendPosPacket(realJumpBaseX, realJumpBaseY + 12.0, realJumpBaseZ);

        if (fallSpeed.get() > 0.0) {
            Vec3d velocity = mc.player.getVelocity();
            mc.player.setVelocity(velocity.x, -fallSpeed.get(), velocity.z);
        }
        if (hideJump.get() && isCameraLockActive()) {
            // Keep the camera locked through the correction, then the
            // release blend in getLockedCameraY takes over.
            cameraLockEndMillis = System.currentTimeMillis() + CAMERA_LOCK_CORRECTION_MS;
        }

        clearRealJump();
        if (disable.get()) toggle();
    }

    private void doLagback(LagBackMode mode) {
        if (mc.player == null) return;
        double x = mc.player.getX();
        double y = mc.player.getY();
        double z = mc.player.getZ();

        switch (mode) {
            case Smart -> {
                Vec3d cam = mc.player.getCameraPosVec(1.0f);
                BlockPos bestPos = null;
                double bestDistSq = 0;
                for (double bx = cam.x - smartX.get(); bx < cam.x + smartX.get(); bx += 1.0) {
                    for (double bz = cam.z - smartX.get(); bz < cam.z + smartX.get(); bz += 1.0) {
                        for (double by = cam.y - smartDown.get(); by < cam.y + smartUp.get(); by += 1.0) {
                            BlockPos candidate = floored(bx, by, bz);
                            if (!canMove(candidate)) continue;
                            double distSq = mc.player.squaredDistanceTo(candidate.toCenterPos().add(0.0, -0.5, 0.0));
                            if (distSq < smartDistance.get() * smartDistance.get()) continue;
                            if (bestPos != null && distSq <= bestDistSq) continue;
                            bestPos = candidate;
                            bestDistSq = distSq;
                        }
                    }
                }
                if (bestPos != null) {
                    sendPosPacket(bestPos.getX() + 0.5, bestPos.getY(), bestPos.getZ() + 0.5);
                }
            }
            case Invalid -> {
                for (int i = 0; i < 20; i++) {
                    sendPosPacket(x, y + 1337.0, z);
                }
            }
            case TrollHack -> sendPosPacket(x, y + 2.3400880035762786, z);
            case ToVoid -> sendPosPacket(x, -70.0, z);
            case ToVoid2 -> sendPosPacket(x, -7.0, z);
            case Normal -> sendPosPacket(x, y + 1.9, z);
            case Rotation -> {
                if (mc.player.networkHandler != null) {
                    mc.player.networkHandler.sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(-180.0f, -90.0f, false, false));
                    mc.player.networkHandler.sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(180.0f, 90.0f, false, false));
                }
            }
            case Fly -> {
                sendPosPacket(x, y + 1.16610926093821, z);
                sendPosPacket(x, y + 1.170005801788139, z);
                sendPosPacket(x, y + 1.2426308013947485, z);
                sendPosPacket(x, y + 2.3400880035762786, z);
                sendPosPacket(x, y + 2.640088003576279, z);
            }
            case Glide -> {
                sendPosPacket(x, y + 1.1001, z);
                sendPosPacket(x, y + 1.0605, z);
                sendPosPacket(x, y + 1.0802, z);
                sendPosPacket(x, y + 1.1127, z);
            }
            // RealJump normally runs its own jump/apex sequence in
            // onTick; reaching doLagback means it was picked as the
            // Move Lag Mode for the trapped-above path, where only the
            // y+12 lagback packet applies.
            case RealJump -> sendPosPacket(x, y + 12.0, z);
        }
    }

    private boolean fakeMove() {
        double[] offsets = {1.0, 0.0, -1.0};
        List<BlockPos> offList = new ArrayList<>();
        BlockPos playerPos = mc.player.getBlockPos();

        for (double ox : offsets) {
            for (double oz : offsets) {
                offList.add(floored(mc.player.getX() + ox, mc.player.getY(), mc.player.getZ() + oz));
            }
        }

        for (BlockPos offPos : offList) {
            if (!checkSelf(offPos)) continue;
            if (BlockUtils.canPlace(offPos) || (headFill.get() && BlockUtils.canPlace(offPos.up()))) continue;
            gotoPos(offPos);
            return true;
        }

        List<BlockPos> pos = new ArrayList<>();
        for (BlockPos candidate : offList) {
            if (playerPos.equals(candidate) || !checkSelf(candidate) || !canMove(candidate)) continue;
            pos.add(candidate);
        }
        if (!pos.isEmpty()) {
            gotoPos(nearestToCamera(pos));
            return true;
        }

        pos.clear();
        for (BlockPos candidate : offList) {
            if (playerPos.equals(candidate) || !checkSelf(candidate)) continue;
            pos.add(candidate);
        }
        if (!pos.isEmpty()) {
            gotoPos(nearestToCamera(pos));
            return true;
        }

        if (!allowCenter.get()) return false;

        List<BlockPos> cardinal = List.of(
            floored(mc.player.getX() + 1.0, mc.player.getY(), mc.player.getZ()),
            floored(mc.player.getX() - 1.0, mc.player.getY(), mc.player.getZ()),
            floored(mc.player.getX(), mc.player.getY(), mc.player.getZ() - 1.0),
            floored(mc.player.getX(), mc.player.getY(), mc.player.getZ() + 1.0)
        );
        for (BlockPos candidate : cardinal) {
            if (!canMove(candidate)) continue;
            gotoPos(candidate);
            return true;
        }

        if (!wait.get() && disable.get()) toggle();
        return false;
    }

    private BlockPos nearestToCamera(List<BlockPos> positions) {
        Vec3d cam = mc.player.getCameraPosVec(1.0f);
        BlockPos target = null;
        double best = 10.0;
        for (BlockPos p : positions) {
            double dist = cam.distanceTo(p.toCenterPos().add(0.0, -0.5, 0.0));
            if (dist < best) {
                best = dist;
                target = p;
            }
        }
        return target;
    }

    private void gotoPos(BlockPos offPos) {
        double targetX = offPos.getX() + 0.5;
        double targetZ = offPos.getZ() + 0.5;
        double x = mc.player.getX();
        double z = mc.player.getZ();
        double y = mc.player.getY() + yOffset.get();

        double xDiff = Math.abs(x - targetX);
        double zDiff = Math.abs(z - targetZ);

        double step = preCorrect.get();
        if (step > 0.0) {
            if (xDiff >= step) {
                x = x > targetX ? x - step : x + step;
                sendPosPacket(x, y, z);
            }
            if (zDiff >= step) {
                z = z > targetZ ? z - step : z + step;
                sendPosPacket(x, y, z);
            }
        }

        xDiff = Math.abs(x - targetX);
        zDiff = Math.abs(z - targetZ);
        step = moveDis.get();
        if (step > 0.0) {
            while (xDiff > step) {
                x = x > targetX ? x - step : x + step;
                sendPosPacket(x, y, z);
                xDiff = Math.abs(x - targetX);
            }
            while (zDiff > step) {
                z = z > targetZ ? z - step : z + step;
                sendPosPacket(x, y, z);
                zDiff = Math.abs(z - targetZ);
            }
        }

        step = moveDis2.get();
        if (step > 0.0) {
            while (xDiff > step) {
                x = x > targetX ? x - step : x + step;
                sendPosPacket(x, y, z);
                xDiff = Math.abs(x - targetX);
            }
            while (zDiff > step) {
                z = z > targetZ ? z - step : z + step;
                sendPosPacket(x, y, z);
                zDiff = Math.abs(z - targetZ);
            }
        }

        step = moveCorrect2.get();
        if (step > 0.0) {
            if (xDiff >= step) {
                x = x > targetX ? x - step : x + step;
                sendPosPacket(x, y, z);
            }
            if (zDiff >= step) {
                z = z > targetZ ? z - step : z + step;
                sendPosPacket(x, y, z);
            }
        }

        currentPos = new Vec3d(x, y, z);
    }

    private void placeBlock(BlockPos pos, FindItemResult block, boolean rotate) {
        if (!canPlace(pos) || placePos.contains(pos) || progress >= blocksPer.get()) return;
        placePos.add(pos);
        progress++;

        if (sound.get() && mc.world != null) {
            mc.world.playSound(mc.player, pos, SoundEvents.BLOCK_STONE_PLACE, SoundCategory.BLOCKS, 1.0f, 0.8f);
        }

        BurrowPackets.place(mc, pos, block, packetPlace.get(), airPlace.get());
    }

    private void interact(Hand hand, BlockHitResult hitResult) {
        BurrowPackets.interact(mc, hand, hitResult, packetPlace.get());
    }

    private void attackCrystal(BlockPos pos) {
        if (!breakCrystal.get() || mc.world == null) return;
        for (Entity entity : mc.world.getOtherEntities(mc.player, new Box(pos))) {
            if (entity instanceof EndCrystalEntity) {
                mc.interactionManager.attackEntity(mc.player, entity);
                mc.player.swingHand(Hand.MAIN_HAND);
            }
        }
    }

    private boolean canPlace(BlockPos pos) {
        if (mc.world == null) return false;
        if (noSelfPos.get() && pos.equals(mc.player.getBlockPos())) return false;
        BlockState state = mc.world.getBlockState(pos);
        if (!state.isReplaceable()) return false;
        if (!airPlace.get() && BlockUtils.getPlaceSide(pos) == null) return false;
        if (detectMining.get() && (pos.equals(w_PacketMinePlus.targetPos) || pos.equals(w_PacketMinePlus.secondPos))) return false;
        return !hasEntity(pos);
    }

    private boolean hasEntity(BlockPos pos) {
        for (Entity entity : mc.world.getOtherEntities(mc.player, new Box(pos))) {
            if (!entity.isAlive()) continue;
            if (entity instanceof ItemEntity || entity instanceof ExperienceOrbEntity
                || entity instanceof ExperienceBottleEntity || entity instanceof ArrowEntity) continue;
            if (entity instanceof EndCrystalEntity && breakCrystal.get()) continue;
            return true;
        }
        return false;
    }

    private boolean canMove(BlockPos pos) {
        return mc.world.getBlockState(pos).isAir() && mc.world.getBlockState(pos.up()).isAir();
    }

    private boolean checkSelf(BlockPos pos) {
        return mc.player.getBoundingBox().intersects(new Box(pos));
    }

    private boolean trapped(BlockPos pos) {
        BlockState state = mc.world.getBlockState(pos);
        boolean solid = !state.getCollisionShape(mc.world, pos).isEmpty() || state.isOf(Blocks.COBWEB);
        return solid && checkSelf(pos.down(2));
    }

    private boolean isInsideBlock() {
        Box box = mc.player.getBoundingBox();
        BlockPos min = floored(box.minX, box.minY, box.minZ);
        BlockPos max = floored(box.maxX, box.maxY, box.maxZ);
        for (BlockPos pos : BlockPos.iterate(min, max)) {
            if (!mc.world.getBlockState(pos).getCollisionShape(mc.world, pos).isEmpty()) return true;
        }
        return false;
    }

    private FindItemResult findBlock() {
        return BurrowPackets.findBlock(mc, enderChest.get(), inventorySwap.get());
    }

    private FindItemResult findItem(net.minecraft.item.Item item) {
        return BurrowPackets.findItem(mc, item, inventorySwap.get());
    }

    private void sendPosPacket(double x, double y, double z) {
        BurrowPackets.sendPos(mc, x, y, z);
    }

    private static BlockPos floored(double x, double y, double z) {
        return new BlockPos(MathHelper.floor(x), MathHelper.floor(y), MathHelper.floor(z));
    }
}
