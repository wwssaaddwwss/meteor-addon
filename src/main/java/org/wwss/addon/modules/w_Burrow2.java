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
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.Blocks;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ExperienceOrbEntity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.projectile.ArrowEntity;
import net.minecraft.entity.projectile.thrown.ExperienceBottleEntity;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.wwss.addon.wwssAddon;

/**
 * w_burrow2, ported to Meteor from Dio's BurrowModule
 * (TheLiuwentao/Mio-26.2, dev.dio.client.modules.combat.BurrowModule, MIT).
 *
 * <p>The source targets Minecraft 26.2 with Mojang mappings and JDK 25;
 * this port targets Minecraft 1.21.11 with Yarn mappings and Java 21.
 * Dio's own managers/utils were replaced with Meteor / vanilla equivalents:
 * <ul>
 *   <li>RotationManager -&gt; Meteor {@link Rotations} / {@link BlockUtils}.</li>
 *   <li>InventoryUtils -&gt; Meteor {@link InvUtils}; crying obsidian is
 *       still preferred over obsidian, then ender chest, main hand only.</li>
 *   <li>PacketSender -&gt; {@link PlayerMoveC2SPacket} via the network handler.</li>
 *   <li>BlockInteractionUtils / WorldUtils -&gt; {@link BlockUtils} plus
 *       local replaceable / entity / support-side checks.</li>
 *   <li>DetectMining has no Dio block-break tracker here; it checks
 *       w_PacketMine+'s current target positions instead.</li>
 *   <li>ElapsedTimer -&gt; millisecond timestamps.</li>
 * </ul>
 *
 * <p>Setting names and defaults follow the original module.
 */
public class w_Burrow2 extends Module {
    public enum RotateMode {
        Bypass,
        Normal,
        None
    }

    public enum LagMode {
        Smart,
        Invalid,
        TrollHack,
        ToVoid,
        ToVoid2,
        Normal,
        Rotation,
        Fly,
        Glide
    }

    // Stand-in for the desync offset the original client pulled from its AntiCheat module.
    private static final double DESYNC_OFFSET = 0.03;

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgLagback = settings.createGroup("Lagback");
    private final SettingGroup sgFakeMove = settings.createGroup("Fake Move");

    private final Setting<RotateMode> rotateMode = sgGeneral.add(new EnumSetting.Builder<RotateMode>()
        .name("RotateMode")
        .description("How to rotate while placing.（放置時的轉向方式）")
        .defaultValue(RotateMode.Bypass)
        .build());

    private final Setting<LagMode> lagMode = sgLagback.add(new EnumSetting.Builder<LagMode>()
        .name("LagMode")
        .description("Packet sequence sent after placing, to lag the player back into the block.（放置後送出的數據包序列，把玩家拉回方塊內）")
        .defaultValue(LagMode.TrollHack)
        .build());

    private final Setting<Boolean> fakeMove = sgFakeMove.add(new BoolSetting.Builder()
        .name("FakeMove")
        .description("Move to a nearby position with packets when trapped above.（卡在上方時用數據包移到附近位置）")
        .defaultValue(true)
        .build());

    private final Setting<LagMode> moveLagMode = sgLagback.add(new EnumSetting.Builder<LagMode>()
        .name("MoveLagMode")
        .description("Lagback mode used when trapped above.（卡在上方時用的拉回模式）")
        .defaultValue(LagMode.Smart)
        .visible(fakeMove::get)
        .build());

    private final Setting<Boolean> disable = sgGeneral.add(new BoolSetting.Builder()
        .name("Disable")
        .description("Disable the module after burrowing.（卡完後停用模塊）")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> jumpDisable = sgGeneral.add(new BoolSetting.Builder()
        .name("JumpDisable")
        .description("Disable the module when jumping.（跳躍時停用模塊）")
        .defaultValue(true)
        .visible(() -> !disable.get())
        .build());

    private final Setting<Integer> delay = sgGeneral.add(new IntSetting.Builder()
        .name("Delay")
        .description("Delay in milliseconds between burrow attempts.（每次卡方塊之間的延遲毫秒）")
        .defaultValue(500).min(0).max(1000).sliderMin(0).sliderMax(1000)
        .visible(() -> !disable.get())
        .build());

    private final Setting<Integer> webTime = sgGeneral.add(new IntSetting.Builder()
        .name("WebTime")
        .description("Time in milliseconds to wait after leaving a cobweb.（離開蜘蛛網後等待的毫秒）")
        .defaultValue(0).min(0).max(500).sliderMin(0).sliderMax(500)
        .build());

    private final Setting<Boolean> enderChest = sgGeneral.add(new BoolSetting.Builder()
        .name("EnderChest")
        .description("Use an ender chest if no obsidian is found.（找不到黑曜石時改用終界箱）")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> antiLag = sgGeneral.add(new BoolSetting.Builder()
        .name("AntiLag")
        .description("Only burrow if there is collision below the player.（玩家下方有碰撞時才卡）")
        .defaultValue(false)
        .build());

    private final Setting<Boolean> singleBlock = sgGeneral.add(new BoolSetting.Builder()
        .name("SingleBlock")
        .description("If already inside a block, just disable instead of burrowing again.（已在方塊內時直接停用）")
        .defaultValue(false)
        .build());

    private final Setting<Boolean> detectMining = sgGeneral.add(new BoolSetting.Builder()
        .name("DetectMining")
        .description("Do not place at positions w_PacketMine+ is currently mining.（不在 w_PacketMine+ 正在挖的位置放置）")
        .defaultValue(false)
        .build());

    private final Setting<Boolean> headFill = sgGeneral.add(new BoolSetting.Builder()
        .name("HeadFill")
        .description("Also place a block at head height when trapped above.（卡在上方時也在頭部高度放方塊）")
        .defaultValue(false)
        .build());

    private final Setting<Boolean> enderChestFill = sgGeneral.add(new BoolSetting.Builder()
        .name("2QE_")
        .description("Use ender chests for the head fill placement.（頭部填充改用終界箱）")
        .defaultValue(false)
        .visible(headFill::get)
        .build());

    private final Setting<Boolean> usingPause = sgGeneral.add(new BoolSetting.Builder()
        .name("UsingPause")
        .description("Do not burrow while using an item.（使用物品時不卡）")
        .defaultValue(false)
        .build());

    private final Setting<Boolean> down = sgGeneral.add(new BoolSetting.Builder()
        .name("Down")
        .description("Also place blocks below the player's feet.（也在玩家腳下放方塊）")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> noSelfPos = sgGeneral.add(new BoolSetting.Builder()
        .name("NoSelfPos")
        .description("Do not place a block exactly at the player's own block position.（不在玩家自身位置放方塊）")
        .defaultValue(false)
        .build());

    private final Setting<Boolean> packetPlace = sgGeneral.add(new BoolSetting.Builder()
        .name("PacketPlace")
        .description("Place through Meteor's BlockUtils (packet-based). Off uses the vanilla interaction manager.（用 Meteor 的 BlockUtils 以數據包放置，關閉則用原版互動管理器）")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> airPlace = sgGeneral.add(new BoolSetting.Builder()
        .name("AirPlace")
        .description("Allow placing without a supporting block side.（允許無支撐面放置）")
        .defaultValue(false)
        .build());

    private final Setting<Boolean> sound = sgGeneral.add(new BoolSetting.Builder()
        .name("Sound")
        .description("Play a placement sound.（播放放置音效）")
        .defaultValue(true)
        .build());

    private final Setting<Integer> blocksPer = sgGeneral.add(new IntSetting.Builder()
        .name("BlocksPer")
        .description("Maximum blocks to place per burrow attempt.（每次最多放置的方塊數）")
        .defaultValue(4).min(1).max(4).sliderMin(1).sliderMax(4)
        .build());

    private final Setting<Boolean> breakCrystal = sgGeneral.add(new BoolSetting.Builder()
        .name("Break")
        .description("Attack end crystals at the placement positions before placing.（放置前先攻擊放置位置的終界水晶）")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> wait = sgGeneral.add(new BoolSetting.Builder()
        .name("Wait")
        .description("Wait instead of disabling when no block can be placed.（放不了方塊時等待而非停用）")
        .defaultValue(true)
        .visible(disable::get)
        .build());

    private final Setting<Boolean> allowCenter = sgFakeMove.add(new BoolSetting.Builder()
        .name("AllowCenter")
        .description("Allow moving to a cardinal neighbour as a last resort in FakeMove.（假移動最後手段可移到正方向相鄰格）")
        .defaultValue(true)
        .visible(fakeMove::get)
        .build());

    private final Setting<Double> preCorrect = sgFakeMove.add(new DoubleSetting.Builder()
        .name("PreCorrect")
        .defaultValue(0.25).min(0.0).max(1.0).sliderMin(0.0).sliderMax(1.0)
        .visible(fakeMove::get)
        .build());

    private final Setting<Double> moveDis = sgFakeMove.add(new DoubleSetting.Builder()
        .name("MoveDis")
        .defaultValue(0.25).min(0.0).max(1.0).sliderMin(0.0).sliderMax(1.0)
        .visible(fakeMove::get)
        .build());

    private final Setting<Double> moveDis2 = sgFakeMove.add(new DoubleSetting.Builder()
        .name("MoveDis2")
        .defaultValue(0.25).min(0.0).max(1.0).sliderMin(0.0).sliderMax(1.0)
        .visible(fakeMove::get)
        .build());

    private final Setting<Double> correct = sgFakeMove.add(new DoubleSetting.Builder()
        .name("Correct")
        .defaultValue(0.25).min(0.0).max(1.0).sliderMin(0.0).sliderMax(1.0)
        .visible(fakeMove::get)
        .build());

    private final Setting<Double> yOffset = sgFakeMove.add(new DoubleSetting.Builder()
        .name("YOffset")
        .defaultValue(0.01).min(0.0).max(1.0).sliderMin(0.0).sliderMax(1.0)
        .visible(fakeMove::get)
        .build());

    private final Setting<Boolean> inventorySwap = sgGeneral.add(new BoolSetting.Builder()
        .name("InventorySwap")
        .description("Also look for blocks in the main inventory, not just the hotbar. Pauses while a container screen is open.（也在主背包找方塊，容器畫面開啟時暫停）")
        .defaultValue(true)
        .build());

    private final Setting<Double> smartXz = sgLagback.add(new DoubleSetting.Builder()
        .name("SmartXZ")
        .description("Horizontal search radius for Smart lagback.（Smart 拉回的水平搜尋半徑）")
        .defaultValue(3.0).min(0.0).max(10.0).sliderMin(0.0).sliderMax(10.0)
        .visible(() -> lagMode.get() == LagMode.Smart || moveLagMode.get() == LagMode.Smart)
        .build());

    private final Setting<Double> smartUp = sgLagback.add(new DoubleSetting.Builder()
        .name("SmartUp")
        .description("Upward search radius for Smart lagback.（Smart 拉回的向上搜尋半徑）")
        .defaultValue(3.0).min(0.0).max(10.0).sliderMin(0.0).sliderMax(10.0)
        .visible(() -> lagMode.get() == LagMode.Smart || moveLagMode.get() == LagMode.Smart)
        .build());

    private final Setting<Double> smartDown = sgLagback.add(new DoubleSetting.Builder()
        .name("SmartDown")
        .description("Downward search radius for Smart lagback.（Smart 拉回的向下搜尋半徑）")
        .defaultValue(3.0).min(0.0).max(10.0).sliderMin(0.0).sliderMax(10.0)
        .visible(() -> lagMode.get() == LagMode.Smart || moveLagMode.get() == LagMode.Smart)
        .build());

    private final Setting<Double> smartDistance = sgLagback.add(new DoubleSetting.Builder()
        .name("SmartDistance")
        .description("Minimum distance for a Smart lagback target.（Smart 拉回目標的最小距離）")
        .defaultValue(2.0).min(0.0).max(10.0).sliderMin(0.0).sliderMax(10.0)
        .visible(() -> lagMode.get() == LagMode.Smart || moveLagMode.get() == LagMode.Smart)
        .build());

    private final List<BlockPos> placedPositions = new ArrayList<>();
    private int placedCount;
    private Vec3d rotationOrigin = Vec3d.ZERO;
    private long fillTime;
    private long webTimeReset;

    public w_Burrow2() {
        super(wwssAddon.CATEGORY, "w_burrow2", "Places blocks inside your hitbox so you keep your position.（把方塊放進自身碰撞箱內保持位置，卡黑曜石）");
    }

    @Override
    public void onActivate() {
        if (mc.player == null || mc.world == null) {
            toggle();
            return;
        }
        placedPositions.clear();
        placedCount = 0;
        rotationOrigin = new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ());
        fillTime = System.currentTimeMillis();
        webTimeReset = 0;
    }

    @Override
    public void onDeactivate() {
        placedPositions.clear();
        placedCount = 0;
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.player == null || mc.world == null) return;
        if (!mc.player.isAlive()) return;

        if (inventorySwap.get() && mc.currentScreen != null && !(mc.currentScreen instanceof InventoryScreen)) return;

        slowDownInBlock();

        if (!disable.get() && jumpDisable.get() && mc.options.jumpKey.isPressed()) {
            toggle();
            return;
        }

        BlockPos playerPosition = mc.player.getBlockPos();
        if (mc.world.getBlockState(playerPosition).isOf(Blocks.COBWEB)) {
            webTimeReset = System.currentTimeMillis();
            return;
        }

        if (usingPause.get() && mc.player.isUsingItem()) return;
        if (System.currentTimeMillis() - webTimeReset < webTime.get()) return;
        if (!disable.get() && System.currentTimeMillis() - fillTime < delay.get()) return;
        if (!mc.player.isOnGround()) return;

        if (antiLag.get() && mc.world.getBlockState(playerPosition.down())
            .getCollisionShape(mc.world, playerPosition.down()).isEmpty()) return;

        if (singleBlock.get() && isInsideBlock()) {
            if (disable.get()) toggle();
            return;
        }

        placedPositions.clear();
        placedCount = 0;

        double offset = singleBlock.get() ? 0.0 : DESYNC_OFFSET;
        BlockPos feet1 = cornerPosition(offset, offset, 0.5);
        BlockPos feet2 = cornerPosition(-offset, offset, 0.5);
        BlockPos feet3 = cornerPosition(offset, -offset, 0.5);
        BlockPos feet4 = cornerPosition(-offset, -offset, 0.5);
        BlockPos head1 = cornerPosition(offset, offset, 1.5);
        BlockPos head2 = cornerPosition(-offset, offset, 1.5);
        BlockPos head3 = cornerPosition(offset, -offset, 1.5);
        BlockPos head4 = cornerPosition(-offset, -offset, 1.5);
        BlockPos down1 = cornerPosition(offset, offset, -1.0);
        BlockPos down2 = cornerPosition(-offset, offset, -1.0);
        BlockPos down3 = cornerPosition(offset, -offset, -1.0);
        BlockPos down4 = cornerPosition(-offset, -offset, -1.0);

        boolean feetBlocked = !canPlace(feet1) && !canPlace(feet2) && !canPlace(feet3) && !canPlace(feet4);
        boolean headFillPlacement = feetBlocked && headFill.get()
            && (canPlace(head1) || canPlace(head2) || canPlace(head3) || canPlace(head4));
        boolean downBlocked = !down.get()
            || (!canPlace(down1) && !canPlace(down2) && !canPlace(down3) && !canPlace(down4));

        if (feetBlocked && downBlocked && !headFillPlacement) {
            if (!wait.get() && disable.get()) toggle();
            return;
        }

        BlockPos headPosition = playerPosition.up(2);
        boolean above = headFillPlacement
            || mc.player.isCrawling()
            || trapped(headPosition)
            || trapped(headPosition.east())
            || trapped(headPosition.west())
            || trapped(headPosition.south())
            || trapped(headPosition.north())
            || trapped(headPosition.east().south())
            || trapped(headPosition.west().south())
            || trapped(headPosition.east().north())
            || trapped(headPosition.west().north());

        boolean rotate = rotateMode.get() == RotateMode.Normal;

        attackCrystals(feet1);
        attackCrystals(feet2);
        attackCrystals(feet3);
        attackCrystals(feet4);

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
            rotationOrigin = new Vec3d(x, y + 1.1661092609382138, z);
        }

        fillTime = System.currentTimeMillis();

        FindItemResult block = findBlock();
        if (!block.found()) {
            warning("w_burrow2 is out of blocks!");
            toggle();
            return;
        }

        if (rotateMode.get() == RotateMode.Bypass) {
            if (above) {
                Vec3d target = rotationOrigin.add(0.0, mc.player.getEyeHeight(mc.player.getPose()), 0.0);
                Rotations.rotate(Rotations.getYaw(target), Rotations.getPitch(target), 100, () -> {
                });
            } else {
                Rotations.rotate(mc.player.getYaw(), 90.0, 100, () -> {
                });
            }
        }

        boolean shouldRotate = rotateMode.get() != RotateMode.None;
        placeBlock(playerPosition, block, shouldRotate, rotate);
        placeBlock(feet1, block, shouldRotate, rotate);
        placeBlock(feet2, block, shouldRotate, rotate);
        placeBlock(feet3, block, shouldRotate, rotate);
        placeBlock(feet4, block, shouldRotate, rotate);

        if (down.get()) {
            placeBlock(down1, block, shouldRotate, rotate);
            placeBlock(down2, block, shouldRotate, rotate);
            placeBlock(down3, block, shouldRotate, rotate);
            placeBlock(down4, block, shouldRotate, rotate);
        }

        if (headFill.get() && above) {
            FindItemResult headBlock = block;
            if (enderChestFill.get()) {
                FindItemResult chest = findMainHand(Items.ENDER_CHEST);
                if (chest.found()) headBlock = chest;
            }
            placeBlock(head1, headBlock, shouldRotate, rotate);
            placeBlock(head2, headBlock, shouldRotate, rotate);
            placeBlock(head3, headBlock, shouldRotate, rotate);
            placeBlock(head4, headBlock, shouldRotate, rotate);
        }

        applyLagMode(above ? moveLagMode.get() : lagMode.get());

        if (disable.get()) toggle();
    }

    private void slowDownInBlock() {
        if (!isInsideBlock() || !mc.player.hasStatusEffect(StatusEffects.SLOW_FALLING)) return;
        boolean moving = mc.options.forwardKey.isPressed() || mc.options.backKey.isPressed()
            || mc.options.leftKey.isPressed() || mc.options.rightKey.isPressed();
        if (!moving) return;
        Vec3d velocity = mc.player.getVelocity();
        mc.player.setVelocity(velocity.x, -0.01, velocity.z);
    }

    private BlockPos cornerPosition(double xOffset, double zOffset, double yOffset) {
        return floored(mc.player.getX() + xOffset, mc.player.getY() + yOffset, mc.player.getZ() + zOffset);
    }

    private boolean isSelfIntersecting(BlockPos pos) {
        return mc.player.getBoundingBox().intersects(new Box(pos));
    }

    private boolean trapped(BlockPos pos) {
        boolean blocked = !mc.world.getBlockState(pos).getCollisionShape(mc.world, pos).isEmpty()
            || mc.world.getBlockState(pos).isOf(Blocks.COBWEB);
        return blocked && isSelfIntersecting(pos.down(2));
    }

    private boolean canMove(BlockPos pos) {
        return mc.world.getBlockState(pos).isAir() && mc.world.getBlockState(pos.up()).isAir();
    }

    private boolean canPlace(BlockPos pos) {
        if (noSelfPos.get() && pos.equals(mc.player.getBlockPos())) return false;
        if (!mc.world.getBlockState(pos).isReplaceable()) return false;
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

    private void attackCrystals(BlockPos pos) {
        if (!breakCrystal.get()) return;
        for (Entity entity : mc.world.getOtherEntities(mc.player, new Box(pos))) {
            if (entity instanceof EndCrystalEntity && entity.isAlive()) {
                mc.interactionManager.attackEntity(mc.player, entity);
                mc.player.swingHand(Hand.MAIN_HAND);
            }
        }
    }

    private void placeBlock(BlockPos pos, FindItemResult block, boolean shouldRotate, boolean normalRotate) {
        if (placedCount >= blocksPer.get()) return;
        if (placedPositions.contains(pos) || !canPlace(pos)) return;
        placedPositions.add(pos);

        Direction side = BlockUtils.getPlaceSide(pos);
        boolean placingInAir = side == null;
        if (placingInAir && !airPlace.get()) return;

        placedCount++;

        if (normalRotate) {
            Vec3d eyeTarget = rotationOrigin.add(0.0, mc.player.getEyeHeight(mc.player.getPose()), 0.0);
            Rotations.rotate(Rotations.getYaw(eyeTarget), Rotations.getPitch(eyeTarget), 100, () -> {
            });
        }

        if (sound.get()) {
            mc.world.playSound(mc.player, pos, SoundEvents.BLOCK_STONE_PLACE, SoundCategory.BLOCKS, 1.0f, 0.8f);
        }

        if (packetPlace.get() && !placingInAir) {
            // checkEntities=false: the block goes inside the player's own hitbox.
            BlockUtils.place(pos, block, shouldRotate, 100, true, false);
            return;
        }

        if (!block.isHotbar() && !block.isOffhand()) return;
        BlockPos neighbour = placingInAir ? pos : pos.offset(side);
        Direction hitSide = placingInAir ? Direction.DOWN : side.getOpposite();
        Vec3d hit = placingInAir
            ? pos.toCenterPos()
            : new Vec3d(
                pos.getX() + 0.5 + side.getOffsetX() * 0.5,
                pos.getY() + 0.5 + side.getOffsetY() * 0.5,
                pos.getZ() + 0.5 + side.getOffsetZ() * 0.5);
        InvUtils.swap(block.slot(), true);
        mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND,
            new BlockHitResult(hit, hitSide, neighbour, false));
        InvUtils.swapBack();
    }

    private FindItemResult findBlock() {
        FindItemResult result = findMainHand(Items.CRYING_OBSIDIAN);
        if (result.found()) return result;
        result = findMainHand(Items.OBSIDIAN);
        if (result.found()) return result;
        if (enderChest.get()) return findMainHand(Items.ENDER_CHEST);
        return new FindItemResult(-1, 0);
    }

    /** Main-hand only, like the original: offhand results are rejected. */
    private FindItemResult findMainHand(Item item) {
        FindItemResult result = InvUtils.findInHotbar(item);
        if (result.found() && !result.isOffhand()) return result;
        if (!inventorySwap.get()) return new FindItemResult(-1, 0);

        result = InvUtils.find(stack -> stack.isOf(item));
        if (result.found() && result.slot() >= 9 && result.slot() < 36) {
            InvUtils.move().from(result.slot()).toHotbar(mc.player.getInventory().getSelectedSlot());
            FindItemResult moved = InvUtils.findInHotbar(item);
            if (moved.found() && !moved.isOffhand()) return moved;
        }
        return new FindItemResult(-1, 0);
    }

    private boolean fakeMove() {
        BlockPos playerPosition = mc.player.getBlockPos();
        double[] offsets = {1.0, 0.0, -1.0};
        List<BlockPos> candidates = new ArrayList<>();
        for (double xOffset : offsets) {
            for (double zOffset : offsets) {
                candidates.add(floored(mc.player.getX() + xOffset, mc.player.getY(), mc.player.getZ() + zOffset));
            }
        }

        for (BlockPos candidate : candidates) {
            if (!isSelfIntersecting(candidate) || mc.world.getBlockState(candidate).isReplaceable()) continue;
            if (headFill.get() && mc.world.getBlockState(candidate.up()).isReplaceable()) continue;
            gotoPos(candidate);
            return true;
        }

        List<BlockPos> movable = new ArrayList<>();
        for (BlockPos candidate : candidates) {
            if (playerPosition.equals(candidate) || !isSelfIntersecting(candidate) || !canMove(candidate)) continue;
            movable.add(candidate);
        }
        if (!movable.isEmpty()) {
            gotoPos(findClosestPosition(movable));
            return true;
        }

        movable.clear();
        for (BlockPos candidate : candidates) {
            if (playerPosition.equals(candidate) || !isSelfIntersecting(candidate)) continue;
            movable.add(candidate);
        }
        if (!movable.isEmpty()) {
            gotoPos(findClosestPosition(movable));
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

    private BlockPos findClosestPosition(List<BlockPos> positions) {
        BlockPos closest = null;
        double closestDistance = 10.0;
        for (BlockPos pos : positions) {
            double distance = new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ()).squaredDistanceTo(pos.toCenterPos().add(0.0, -0.5, 0.0));
            if (closest != null && !(distance < closestDistance)) continue;
            closest = pos;
            closestDistance = distance;
        }
        return closest;
    }

    private void gotoPos(BlockPos target) {
        double targetX = target.getX() + 0.5;
        double targetZ = target.getZ() + 0.5;
        double x = mc.player.getX();
        double z = mc.player.getZ();
        double y = mc.player.getY() + yOffset.get();

        double xDifference = Math.abs(x - targetX);
        double zDifference = Math.abs(z - targetZ);

        double step = preCorrect.get();
        if (step > 0.0) {
            if (xDifference >= step) {
                x = x > targetX ? x - step : x + step;
                sendPosPacket(x, y, z);
            }
            if (zDifference >= step) {
                z = z > targetZ ? z - step : z + step;
                sendPosPacket(x, y, z);
            }
        }

        xDifference = Math.abs(x - targetX);
        zDifference = Math.abs(z - targetZ);

        step = moveDis.get();
        if (step > 0.0) {
            while (xDifference > step) {
                x = x > targetX ? x - step : x + step;
                sendPosPacket(x, y, z);
                xDifference = Math.abs(x - targetX);
            }
            while (zDifference > step) {
                z = z > targetZ ? z - step : z + step;
                sendPosPacket(x, y, z);
                zDifference = Math.abs(z - targetZ);
            }
        }

        step = moveDis2.get();
        if (step > 0.0) {
            while (xDifference > step) {
                x = x > targetX ? x - step : x + step;
                sendPosPacket(x, y, z);
                xDifference = Math.abs(x - targetX);
            }
            while (zDifference > step) {
                z = z > targetZ ? z - step : z + step;
                sendPosPacket(x, y, z);
                zDifference = Math.abs(z - targetZ);
            }
        }

        step = correct.get();
        if (step > 0.0) {
            if (xDifference >= step) {
                x = x > targetX ? x - step : x + step;
                sendPosPacket(x, y, z);
            }
            if (zDifference >= step) {
                z = z > targetZ ? z - step : z + step;
                sendPosPacket(x, y, z);
            }
        }

        rotationOrigin = new Vec3d(x, y, z);
    }

    private void applyLagMode(LagMode mode) {
        double x = mc.player.getX();
        double y = mc.player.getY();
        double z = mc.player.getZ();

        switch (mode) {
            case Smart -> moveToSmartPosition();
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
        }
    }

    private void moveToSmartPosition() {
        Vec3d origin = new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ());
        double xRange = smartXz.get();
        double upRange = smartUp.get();
        double downRange = smartDown.get();
        double minimumDistance = smartDistance.get();

        BlockPos bestPosition = null;
        double bestDistance = 0.0;

        for (double x = origin.x - xRange; x < origin.x + xRange; x += 1.0) {
            for (double z = origin.z - xRange; z < origin.z + xRange; z += 1.0) {
                for (double y = origin.y - downRange; y < origin.y + upRange; y += 1.0) {
                    BlockPos candidate = floored(x, y, z);
                    Vec3d sample = candidate.toCenterPos().add(0.0, -0.5, 0.0);
                    double distance = MathHelper.sqrt((float) mc.player.squaredDistanceTo(sample));
                    if (!canMove(candidate) || distance < minimumDistance) continue;
                    if (bestPosition != null
                        && !(mc.player.squaredDistanceTo(candidate.toCenterPos()) < bestDistance)) continue;
                    bestPosition = candidate;
                    bestDistance = mc.player.squaredDistanceTo(candidate.toCenterPos());
                }
            }
        }

        if (bestPosition == null) return;
        sendPosPacket(bestPosition.getX() + 0.5, bestPosition.getY(), bestPosition.getZ() + 0.5);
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

    private void sendPosPacket(double x, double y, double z) {
        if (mc.player == null || mc.player.networkHandler == null) return;
        mc.player.networkHandler.sendPacket(
            new PlayerMoveC2SPacket.PositionAndOnGround(x, y, z, false, false));
    }

    private static BlockPos floored(double x, double y, double z) {
        return new BlockPos(MathHelper.floor(x), MathHelper.floor(y), MathHelper.floor(z));
    }
}
