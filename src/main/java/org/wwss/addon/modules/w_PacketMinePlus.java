package org.wwss.addon.modules;

import java.util.TimerTask;

import meteordevelopment.meteorclient.events.entity.player.StartBreakingBlockEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.renderer.text.TextRenderer;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.ColorSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.combat.AnchorAura;
import meteordevelopment.meteorclient.systems.modules.combat.AutoWeb;
import meteordevelopment.meteorclient.utils.render.NametagUtils;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.PendingUpdateManager;
import net.minecraft.client.network.SequencedPacketCreator;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ItemEnchantmentsComponent;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.Entity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.HandSwingC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.registry.RegistryKey;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;
import org.joml.Vector3d;
import org.wwss.addon.mixin.ClientWorldAccessor;
import org.wwss.addon.wwssAddon;

/**
 * PacketMine+, ported from LeavesHack's PacketMine
 * (com.dev.leavesHack.modules.PacketMine, "數據包挖掘", MrBZBZ/LeavesHack).
 *
 * <p>Intercepts block breaking and mines with sequenced
 * {@link PlayerActionC2SPacket}s instead of vanilla mining: START_DESTROY_BLOCK
 * is sent immediately, progress is simulated client-side from hardness / tool /
 * efficiency / haste / fatigue / ground state, and STOP_DESTROY_BLOCK is sent
 * once the simulated progress reaches the Damage threshold. Supports double
 * mining (a second target whose STOP is scheduled right after its START),
 * instant re-mining of a completed position, silent/delayed auto tool switch,
 * and a growing-box + percentage render.
 *
 * <p>LeavesHack-only dependencies were replaced with minimal equivalents:
 * <ul>
 *   <li>LeavesHack category -&gt; wwss-addon category; module name kept as
 *       "w_PacketMine+" so it does not clash with Meteor's PacketMine.</li>
 *   <li>{@code InventoryUtil} -&gt; local helpers below. switchToSlot uses
 *       GlobalSetting's default ClientSwitch=true (set client slot + send
 *       packet); the duplicate UpdateSelectedSlot filter (NoBadPackets,
 *       default on) runs in this module's packet handler instead of globally,
 *       so it only applies while PacketMine+ is active.</li>
 *   <li>{@code EntityUtil.attackSwingHand} -&gt; GlobalSetting defaults
 *       (MainHand + Packet swing): only a HandSwing packet is sent.</li>
 *   <li>{@code BlockUtil.getClickSide/hasCrystal/getBlock} -&gt; local helpers
 *       with the same raycast + Grim-direction logic.</li>
 *   <li>{@code BlockPosX(0, -999, 0)} -&gt; plain {@code new BlockPos(0, -999, 0)}
 *       (the FastBypass dummy START packet).</li>
 *   <li>{@code Timer} -&gt; the small {@link MineTimer} below.</li>
 *   <li>{@code IClientWorld} accessor -&gt; {@link ClientWorldAccessor},
 *       registered in wwss-addon.mixins.json.</li>
 *   <li>PreferAnchor / PreferAutoWeb originally checked LeavesHack's own
 *       AutoAnchor.currentPos / AutoWeb.webPos, which do not exist here.
 *       They now check whether Meteor's AnchorAura / AutoWeb is active
 *       (AutoWeb also requires the target to be cobweb, as before); the exact
 *       position match for AutoWeb is dropped.</li>
 *   <li>Unused LeavesHack imports (CombatUtil, Rotation, etc.) were dropped;
 *       the empty AutoGlass setting group is kept for parity.</li>
 * </ul>
 */
public class w_PacketMinePlus extends Module {
    public static w_PacketMinePlus INSTANCE;

    public enum MineSwitchMode {
        Delay,
        Silent,
        None
    }

    public w_PacketMinePlus() {
        super(wwssAddon.CATEGORY, "w_PacketMine+", "Packet mining with double break, instant mine and auto switch.");
        INSTANCE = this;
    }

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgGlass = settings.createGroup("AutoGlass");
    private final SettingGroup sgRender = settings.createGroup("Render");

    private final Setting<Boolean> usingPause = sgGeneral.add(new BoolSetting.Builder()
        .name("UsingPause")
        .description("Pause while using an item.")
        .defaultValue(true)
        .build()
    );
    private final Setting<Boolean> onlyMain = sgGeneral.add(new BoolSetting.Builder()
        .name("OnlyMain")
        .description("Only check the main hand.")
        .defaultValue(true)
        .visible(usingPause::get)
        .build()
    );
    public final Setting<MineSwitchMode> autoSwitch = sgGeneral.add(new EnumSetting.Builder<MineSwitchMode>()
        .name("AutoSwitch")
        .description("Automatically switch to a pickaxe.")
        .defaultValue(MineSwitchMode.Silent)
        .build()
    );
    public final Setting<Integer> range = sgGeneral.add(new IntSetting.Builder()
        .name("Range")
        .description("Operation range.")
        .defaultValue(6)
        .min(0)
        .sliderMax(12)
        .build()
    );
    public final Setting<Integer> maxBreaks = sgGeneral.add(new IntSetting.Builder()
        .name("TryBreakTime")
        .description("Maximum mining attempts.")
        .defaultValue(6)
        .min(0)
        .sliderMax(10)
        .build()
    );
    private final Setting<Boolean> preferAnchor = sgGeneral.add(new BoolSetting.Builder()
        .name("PreferAnchor")
        .description("Prefer respawn anchors.")
        .defaultValue(true)
        .build()
    );
    private final Setting<Boolean> preferWeb = sgGeneral.add(new BoolSetting.Builder()
        .name("PreferAutoWeb")
        .description("Prefer cobwebs.")
        .defaultValue(true)
        .build()
    );
    private final Setting<Boolean> farCancel = sgGeneral.add(new BoolSetting.Builder()
        .name("FarCancel")
        .description("Cancel when too far away.")
        .defaultValue(true)
        .build()
    );
    private final Setting<Boolean> swing = sgGeneral.add(new BoolSetting.Builder()
        .name("SwingHand")
        .description("Swing hand.")
        .defaultValue(true)
        .build()
    );
    private final Setting<Boolean> instantMine = sgGeneral.add(new BoolSetting.Builder()
        .name("InstantMine")
        .description("Instant mine.")
        .defaultValue(false)
        .build()
    );
    private final Setting<Integer> instantDelay = sgGeneral.add(new IntSetting.Builder()
        .name("InstantDelay")
        .description("Instant mine delay.")
        .defaultValue(10)
        .min(0)
        .sliderMax(1000)
        .build()
    );
    private final Setting<Boolean> fastBypass = sgGeneral.add(new BoolSetting.Builder()
        .name("FastBypass")
        .description("Fast mining bypass.")
        .defaultValue(true)
        .build()
    );
    private final Setting<Boolean> doubleBreak = sgGeneral.add(new BoolSetting.Builder()
        .name("DoubleBreak")
        .description("Double break.")
        .defaultValue(false)
        .build()
    );
    private final Setting<Boolean> checkGround = sgGeneral.add(new BoolSetting.Builder()
        .name("CheckGround")
        .description("Check whether on the ground.")
        .defaultValue(true)
        .build()
    );
    private final Setting<Boolean> bypassGround = sgGeneral.add(new BoolSetting.Builder()
        .name("BypassGround")
        .description("Mine while airborne bypass.")
        .defaultValue(false)
        .build()
    );
    private final Setting<Integer> switchDamage = sgGeneral.add(new IntSetting.Builder()
        .name("SwitchDamage")
        .description("Mining progress threshold for auto switch.")
        .defaultValue(95)
        .min(0)
        .sliderMax(100)
        .build()
    );
    private final Setting<Integer> switchTime = sgGeneral.add(new IntSetting.Builder()
        .name("SwitchTime")
        .description("Time to hold the pickaxe.")
        .defaultValue(100)
        .min(0)
        .sliderMax(1000)
        .build()
    );
    public final Setting<Integer> mineDelay = sgGeneral.add(new IntSetting.Builder()
        .name("MineDelay")
        .description("Mining selection delay.")
        .defaultValue(300)
        .min(0)
        .sliderMax(1000)
        .build()
    );
    private final Setting<Integer> packetDelay = sgGeneral.add(new IntSetting.Builder()
        .name("PacketDelay")
        .description("Bypass packet send delay.")
        .defaultValue(0)
        .min(0)
        .sliderMax(1000)
        .build()
    );
    private final Setting<Double> mineDamage = sgGeneral.add(new DoubleSetting.Builder()
        .name("Damage")
        .description("Total mining progress setting.")
        .defaultValue(0.8)
        .sliderMax(2.0)
        .build()
    );
    private final Setting<Double> animationExp = sgRender.add(new DoubleSetting.Builder()
        .name("Animation Exponent")
        .description("Exponent of the mining progress render animation.")
        .defaultValue(3)
        .range(0, 10)
        .sliderRange(0, 10)
        .build()
    );
    private final Setting<Boolean> renderProgress = sgRender.add(new BoolSetting.Builder()
        .name("RenderProgress")
        .description("Render progress.")
        .defaultValue(true)
        .build()
    );
    private final Setting<SettingColor> targetColor = sgRender.add(new ColorSetting.Builder()
        .name("TargetColor")
        .description("Main mining text color.")
        .defaultValue(new SettingColor(140, 142, 255, 255))
        .build()
    );
    private final Setting<SettingColor> secondColor = sgRender.add(new ColorSetting.Builder()
        .name("SecondColor")
        .description("Secondary mining text color.")
        .defaultValue(new SettingColor(140, 142, 255, 255))
        .build()
    );
    private final Setting<ShapeMode> shapeMode = sgRender.add(new EnumSetting.Builder<ShapeMode>()
        .name("ShapeMode")
        .description("Render shape mode for the mining box.")
        .defaultValue(ShapeMode.Both)
        .build()
    );
    private final Setting<SettingColor> sideStartColor = sgRender.add(new ColorSetting.Builder()
        .name("SideStart")
        .description("Start color of the mining box sides.")
        .defaultValue(new SettingColor(140, 142, 255, 50))
        .build()
    );
    private final Setting<SettingColor> sideEndColor = sgRender.add(new ColorSetting.Builder()
        .name("SideEnd")
        .description("End color of the mining box sides.")
        .defaultValue(new SettingColor(140, 142, 255, 50))
        .build()
    );
    private final Setting<SettingColor> lineStartColor = sgRender.add(new ColorSetting.Builder()
        .name("LineStart")
        .description("Start color of the mining box lines.")
        .defaultValue(new SettingColor(140, 142, 255, 255))
        .build()
    );
    private final Setting<SettingColor> lineEndColor = sgRender.add(new ColorSetting.Builder()
        .name("LineEnd")
        .description("End color of the mining box lines.")
        .defaultValue(new SettingColor(140, 142, 255, 255))
        .build()
    );
    private final Setting<SettingColor> secondSideStartColor = sgRender.add(new ColorSetting.Builder()
        .name("SecondSideStart")
        .description("Start color of the second mining box sides.")
        .defaultValue(new SettingColor(140, 142, 255, 50))
        .build()
    );
    private final Setting<SettingColor> secondSideEndColor = sgRender.add(new ColorSetting.Builder()
        .name("SecondSideEnd")
        .description("End color of the second mining box sides.")
        .defaultValue(new SettingColor(140, 142, 255, 50))
        .build()
    );
    private final Setting<SettingColor> secondLineStartColor = sgRender.add(new ColorSetting.Builder()
        .name("SecondLineStart")
        .description("Start color of the second mining box lines.")
        .defaultValue(new SettingColor(140, 142, 255, 255))
        .build()
    );
    private final Setting<SettingColor> secondLineEndColor = sgRender.add(new ColorSetting.Builder()
        .name("SecondLineEnd")
        .description("End color of the second mining box lines.")
        .defaultValue(new SettingColor(140, 142, 255, 255))
        .build()
    );

    public static BlockPos selfClickPos = null;
    public static int maxBreaksCount;
    public static int publicProgress = 0, secondPublicProgress = 0;
    public static boolean completed = false;
    public static BlockPos targetPos, secondPos;
    private static float progress, secondProgress;
    private long lastTime, secondLastTime;
    private static boolean started, secondStarted;
    private double render = 1, secondRender = 1;
    private int oldSlot = -1;
    private int serverSlot = 0;
    private final MineTimer bypassTimer = new MineTimer();
    private final MineTimer timer = new MineTimer();
    private final MineTimer secondTimer = new MineTimer();
    public final MineTimer mineTimer = new MineTimer();
    private final MineTimer instantTimer = new MineTimer();
    private boolean hasSwitch = false, secondHasSwitch = false;

    @Override
    public void onActivate() {
        reset();
    }

    @Override
    public void onDeactivate() {
        if (hasSwitch) {
            switchToSlot(oldSlot);
            hasSwitch = false;
        }
        if (secondHasSwitch) {
            switchToSlot(oldSlot);
            secondHasSwitch = false;
        }
    }

    @EventHandler
    public void onBreak(PacketEvent.Send event) {
        if (event.packet instanceof PlayerActionC2SPacket packet) {
            if (packet.getAction() == PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK) mineTimer.reset();
        }
        // LeavesHack InventoryUtil's NoBadPackets filter (default on): drop
        // UpdateSelectedSlot packets that repeat the server's current slot.
        if (event.packet instanceof UpdateSelectedSlotC2SPacket packet) {
            if (packet.getSelectedSlot() == serverSlot) event.cancel();
            serverSlot = packet.getSelectedSlot();
        }
    }

    @EventHandler
    private void onStartBreakingBlock(StartBreakingBlockEvent event) {
        if (!BlockUtils.canBreak(event.blockPos)) return;
        event.cancel();
        if (mineDelay.get() > 0 && !mineTimer.passedMs(mineDelay.get()) && completed) {
            targetPos = null;
            publicProgress = 0;
            started = false;
            progress = 0;
            completed = false;
            return;
        }
        if (!mineTimer.passedMs(mineDelay.get())) return;
        selfClickPos = event.blockPos;
        mine(event.blockPos);
    }

    public void mine(BlockPos pos) {
        mineTimer.reset();
        maxBreaksCount = 0;
        if (doubleBreak.get()) {
            if (targetPos != null && secondPos == null && !targetPos.equals(pos)) {
                if (completed) {
                    targetPos = pos;
                    secondStarted = false;
                    secondProgress = 0;
                    secondPublicProgress = 0;
                    publicProgress = 0;
                    started = false;
                    progress = 0;
                    completed = false;
                } else {
                    secondPos = targetPos;
                    targetPos = pos;
                    secondStarted = false;
                    secondProgress = 0;
                    secondPublicProgress = 0;
                    started = false;
                }
            } else if (targetPos == null || !targetPos.equals(pos)) {
                publicProgress = 0;
                targetPos = pos;
                started = false;
                progress = 0;
                completed = false;
            }
        } else {
            if (!pos.equals(targetPos)) {
                publicProgress = 0;
                targetPos = pos;
                started = false;
                progress = 0;
                completed = false;
            }
        }
        mineTimer.reset();
    }

    @Override
    public String getInfoString() {
        if (mc.player == null || mc.world == null) return null;
        if (targetPos == null) return null;
        double max = getMineTicks(getTool(targetPos));
        if (progress >= max * mineDamage.get()) return "[100%]";
        return "[" + publicProgress + "%]";
    }

    @EventHandler
    private void onRender2D(Render2DEvent event) {
        renderProgressText();
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (mc.world == null || mc.player == null) return;
        renderProgressText();
        if ((targetPos == null || completed) && secondPos == null) selfClickPos = null;
        if (publicProgress >= 100) {
            if (!instantMine.get()) targetPos = null;
        }
        if (secondPublicProgress >= 100) {
            secondPos = null;
        }
        if (timer.passedMs(switchTime.get()) && hasSwitch && autoSwitch.get() != MineSwitchMode.None) {
            if (autoSwitch.get() == MineSwitchMode.Delay) switchToSlot(oldSlot);
            if (autoSwitch.get() == MineSwitchMode.Silent) sendPacket(new UpdateSelectedSlotC2SPacket(oldSlot));
            hasSwitch = false;
        }
        if (maxBreaksCount >= maxBreaks.get() * 10) {
            maxBreaksCount = 0;
            targetPos = null;
            secondPos = null;
        }
        if (secondPos != null && doubleBreak.get()) {
            if (farCancel.get() && Math.sqrt(mc.player.getEyePos().squaredDistanceTo(secondPos.toCenterPos())) > range.get()) {
                secondPos = null;
                return;
            }
            double secondMax = getMineTicks2(getTool(secondPos));
            double secondDelta = (System.currentTimeMillis() - secondLastTime) / 1000d;
            secondPublicProgress = (int) (secondProgress / (secondMax * mineDamage.get()) * 100);
            secondLastTime = System.currentTimeMillis();
            if (!secondStarted) {
                sendStart(secondPos);
                secondStarted = true;
                secondProgress = 0;
                return;
            }
            Double secondDamage = mineDamage.get();
            if (!checkGround.get() || mc.player.isOnGround()) {
                secondProgress += secondDelta * 20;
            } else if (checkGround.get() && !mc.player.isOnGround()) {
                secondProgress += secondDelta * 4;
            }
            renderSecondAnimation(event, secondDelta, secondDamage);
            if (secondProgress >= secondMax * secondDamage) {
                countMaxBreaks(secondPos);
                sendStopSecond();
            }
        }
        if (doubleBreak.get()) {
            if (!usingPause.get() || !checkPause(onlyMain.get())) {
                if ((secondPublicProgress >= switchDamage.get() || publicProgress >= switchDamage.get()) && !hasSwitch && secondPos != null) {
                    int bestSlot = getTool(secondPos);
                    if (!hasSwitch) oldSlot = mc.player.getInventory().getSelectedSlot();
                    if (autoSwitch.get() != MineSwitchMode.None && bestSlot != -1) {
                        if (autoSwitch.get() == MineSwitchMode.Delay) switchToSlot(bestSlot);
                        if (autoSwitch.get() == MineSwitchMode.Silent) sendPacket(new UpdateSelectedSlotC2SPacket(bestSlot));
                        timer.reset();
                        hasSwitch = true;
                    }
                }
            }
        }
        if (targetPos != null) {
            if (farCancel.get() && Math.sqrt(mc.player.getEyePos().squaredDistanceTo(targetPos.toCenterPos())) > range.get()) {
                targetPos = null;
                return;
            }
            double max = getMineTicks(getTool(targetPos));
            publicProgress = (int) (progress / (max * mineDamage.get()) * 100);
            if (progress >= max * mineDamage.get() && completed) {
                countMaxBreaks(targetPos);
            }
            if (instantMine.get() && completed) {
                Color side = getColor(sideStartColor.get(), sideEndColor.get(), 1);
                Color line = getColor(lineStartColor.get(), lineEndColor.get(), 1);
                event.renderer.box(new Box(targetPos), side, line, shapeMode.get(), 0);
                if (!mc.world.isAir(targetPos) && !mc.world.getBlockState(targetPos).isReplaceable() && instantTimer.passedMs(instantDelay.get())) {
                    sendStop();
                    instantTimer.reset();
                }
                return;
            }
            double delta = (System.currentTimeMillis() - lastTime) / 1000d;
            lastTime = System.currentTimeMillis();
            if (!started) {
                sendStart(targetPos);
                return;
            }
            Double damage = mineDamage.get();
            if (!checkGround.get() || mc.player.isOnGround()) {
                progress += delta * 20;
            } else if (checkGround.get() && !mc.player.isOnGround()) {
                progress += delta * 4;
            }
            renderAnimation(event, delta, damage);
            if (progress >= max * damage) {
                if (!instantMine.get()) sendStop();
                completed = true;
                if (!instantMine.get() && secondPos == null) targetPos = null;
            }
        }
    }

    private void countMaxBreaks(BlockPos pos) {
        if (isAir(pos) || mc.world.getBlockState(pos).isReplaceable()) {
            maxBreaksCount = 0;
            return;
        }
        if (usingPause.get() && checkPause(onlyMain.get())) return;
        maxBreaksCount++;
    }

    private void sendStart(BlockPos pos) {
        sendSequencedPacket(id -> new PlayerActionC2SPacket(PlayerActionC2SPacket.Action.START_DESTROY_BLOCK, pos, getClickSide(pos), id));
        if (fastBypass.get()) {
            BlockPos bypassPos = new BlockPos(0, -999, 0);
            sendSequencedPacket(id -> new PlayerActionC2SPacket(PlayerActionC2SPacket.Action.START_DESTROY_BLOCK, bypassPos, Direction.UP, id));
        }
        if (doubleBreak.get()) {
            // The second target's STOP is scheduled right after its START
            // (after PacketDelay); sendStopSecond() therefore sends nothing.
            long delay = packetDelay.get();
            java.util.Timer stopTimer = new java.util.Timer();
            stopTimer.schedule(new TimerTask() {
                @Override
                public void run() {
                    mc.execute(() -> {
                        sendSequencedPacket(id -> new PlayerActionC2SPacket(PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK, pos, getClickSide(pos), id));
                    });
                    stopTimer.cancel();
                }
            }, delay);
        }
        mc.player.swingHand(Hand.MAIN_HAND);
        if (pos.equals(targetPos)) {
            started = true;
            progress = 0;
        } else {
            secondStarted = true;
            secondProgress = 0;
        }
    }

    private void sendStop() {
        if (targetPos == null) return;
        if (preferAnchor.get()) {
            AnchorAura anchorAura = Modules.get().get(AnchorAura.class);
            if (anchorAura != null && anchorAura.isActive()) return;
        }
        if (preferWeb.get()) {
            AutoWeb autoWeb = Modules.get().get(AutoWeb.class);
            if (autoWeb != null && autoWeb.isActive() && getBlock(targetPos) == Blocks.COBWEB) return;
        }
        if (usingPause.get() && checkPause(onlyMain.get())) {
            return;
        }
        int bestSlot = getTool(targetPos);
        if (!doubleBreak.get() || secondPos == null) {
            if (!hasSwitch) oldSlot = mc.player.getInventory().getSelectedSlot();
            if (autoSwitch.get() != MineSwitchMode.None && bestSlot != -1) {
                if (autoSwitch.get() == MineSwitchMode.Delay) switchToSlot(bestSlot);
                if (autoSwitch.get() == MineSwitchMode.Silent) sendPacket(new UpdateSelectedSlotC2SPacket(bestSlot));
                timer.reset();
                hasSwitch = true;
            }
        }
        if (bypassGround.get() && !mc.player.isGliding() && !isAir(targetPos) && !mc.player.isOnGround()) {
            mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.Full(mc.player.getX(), mc.player.getY() + 1.0e-9, mc.player.getZ(), mc.player.getYaw(), mc.player.getPitch(), true, mc.player.horizontalCollision));
            mc.player.onLanding();
        }
        if (swing.get()) attackSwingHand();
        sendSequencedPacket(id -> new PlayerActionC2SPacket(PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK, targetPos, getClickSide(targetPos), id));
    }

    private void sendStopSecond() {
        if (bypassGround.get() && !mc.player.isGliding() && secondPos != null && !isAir(secondPos) && !mc.player.isOnGround()) {
            mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.Full(mc.player.getX(), mc.player.getY() + 1.0e-9, mc.player.getZ(), mc.player.getYaw(), mc.player.getPitch(), true, mc.player.horizontalCollision));
            mc.player.onLanding();
        }
        // STOP for the second target was already scheduled in sendStart().
    }

    private boolean isAir(BlockPos breakPos) {
        return mc.world.isAir(breakPos) || getBlock(breakPos) == Blocks.FIRE && hasCrystal(breakPos);
    }

    private float getMineTicks(int slot) {
        return getMineTicksFor(targetPos, slot);
    }

    private float getMineTicks2(int slot) {
        return getMineTicksFor(secondPos, slot);
    }

    private float getMineTicksFor(BlockPos pos, int slot) {
        if (pos == null || mc.world == null || mc.player == null) return 20;
        BlockState state = mc.world.getBlockState(pos);
        float hardness = state.getHardness(mc.world, pos);
        if (hardness < 0) return Float.MAX_VALUE;
        if (hardness == 0) return 1;
        ItemStack stack = slot == -1
            ? ItemStack.EMPTY
            : mc.player.getInventory().getStack(slot);
        boolean canHarvest = stack.isSuitableFor(state);
        float speed = stack.getMiningSpeedMultiplier(state);
        int efficiency = getEnchantmentLevel(stack, Enchantments.EFFICIENCY);
        if (efficiency > 0 && speed > 1.0f) {
            speed += efficiency * efficiency + 1;
        }
        if (mc.player.hasStatusEffect(StatusEffects.HASTE)) {
            int amp = mc.player.getStatusEffect(StatusEffects.HASTE).getAmplifier();
            speed *= 1.0f + (amp + 1) * 0.2f;
        }
        if (mc.player.hasStatusEffect(StatusEffects.MINING_FATIGUE)) {
            int amp = mc.player.getStatusEffect(StatusEffects.MINING_FATIGUE).getAmplifier();
            speed *= switch (amp) {
                case 0 -> 0.3f;
                case 1 -> 0.09f;
                case 2 -> 0.0027f;
                default -> 0.00081f;
            };
        }
        float damage = speed / hardness / (canHarvest ? 30f : 100f);
        if (damage <= 0) return Float.MAX_VALUE;
        return 1f / damage;
    }

    private void renderAnimation(Render3DEvent event, double delta, double damage) {
        render = MathHelper.clamp(render + delta * 2, -2, 2);
        double max = getMineTicks(getTool(targetPos));
        double p = 1 - MathHelper.clamp(progress / (max * damage), 0, 1);
        p = Math.pow(p, animationExp.get());
        p = 1 - p;
        double size = p / 2;
        Box box = new Box(
            targetPos.getX() + 0.5 - size,
            targetPos.getY() + 0.5 - size,
            targetPos.getZ() + 0.5 - size,
            targetPos.getX() + 0.5 + size,
            targetPos.getY() + 0.5 + size,
            targetPos.getZ() + 0.5 + size
        );
        Color side = getColor(sideStartColor.get(), sideEndColor.get(), p);
        Color line = getColor(lineStartColor.get(), lineEndColor.get(), p);
        event.renderer.box(box, side, line, shapeMode.get(), 0);
    }

    private void renderSecondAnimation(Render3DEvent event, double delta, double damage) {
        secondRender = MathHelper.clamp(secondRender + delta * 2, -2, 2);
        double max = getMineTicks2(getTool(secondPos));
        double p = 1 - MathHelper.clamp(secondProgress / (max * damage), 0, 1);
        p = Math.pow(p, animationExp.get());
        p = 1 - p;
        double size = p / 2;
        Box box = new Box(
            secondPos.getX() + 0.5 - size,
            secondPos.getY() + 0.5 - size,
            secondPos.getZ() + 0.5 - size,
            secondPos.getX() + 0.5 + size,
            secondPos.getY() + 0.5 + size,
            secondPos.getZ() + 0.5 + size
        );
        Color side = getColor(secondSideStartColor.get(), secondSideEndColor.get(), p);
        Color line = getColor(secondLineStartColor.get(), secondLineEndColor.get(), p);
        event.renderer.box(box, side, line, shapeMode.get(), 0);
    }

    private void renderProgressText() {
        if (!renderProgress.get()) return;
        if (mc.player == null || mc.world == null) return;
        TextRenderer textRenderer = TextRenderer.get();
        if (targetPos != null) {
            Vector3d pos = new Vector3d(
                targetPos.getX() + 0.5,
                targetPos.getY() + 0.5,
                targetPos.getZ() + 0.5
            );
            if (NametagUtils.to2D(pos, 1.5, true)) {
                NametagUtils.begin(pos);
                textRenderer.begin(NametagUtils.scale, false, true);
                String text = completed ? "Done" : publicProgress + "%";
                double width = textRenderer.getWidth(text, true);
                double height = textRenderer.getHeight(true);
                textRenderer.render(
                    text,
                    -width / 2,
                    -height / 2,
                    targetColor.get(),
                    true
                );
                textRenderer.end();
                NametagUtils.end();
            }
        }
        if (secondPos != null) {
            Vector3d pos = new Vector3d(
                secondPos.getX() + 0.5,
                secondPos.getY() + 0.5,
                secondPos.getZ() + 0.5
            );
            if (NametagUtils.to2D(pos, 1.5, true)) {
                NametagUtils.begin(pos);
                textRenderer.begin(NametagUtils.scale, false, true);
                String text = secondPublicProgress + "%";
                double width = textRenderer.getWidth(text, true);
                double height = textRenderer.getHeight(true);
                textRenderer.render(
                    text,
                    -width / 2,
                    -height / 2,
                    secondColor.get(),
                    true
                );
                textRenderer.end();
                NametagUtils.end();
            }
        }
    }

    private Color getColor(Color start, Color end, double progress) {
        return new Color(
            lerp(start.r, end.r, progress),
            lerp(start.g, end.g, progress),
            lerp(start.b, end.b, progress),
            lerp(start.a, end.a, progress)
        );
    }

    private int lerp(double start, double end, double d) {
        return (int) Math.round(start + (end - start) * d);
    }

    private int getTool(BlockPos pos) {
        if (pos == null || mc.player == null || mc.world == null) return -1;
        int index = -1;
        float currentFastest = 1.0f;
        for (int i = 0; i < 9; ++i) {
            final ItemStack stack = mc.player.getInventory().getStack(i);
            if (stack != ItemStack.EMPTY) {
                final float digSpeed = getEnchantmentLevel(stack, Enchantments.EFFICIENCY);
                final float destroySpeed = stack.getMiningSpeedMultiplier(mc.world.getBlockState(pos));
                if (digSpeed + destroySpeed > currentFastest) {
                    currentFastest = digSpeed + destroySpeed;
                    index = i;
                }
            }
        }
        return index;
    }

    public void sendSequencedPacket(SequencedPacketCreator packetCreator) {
        if (mc.getNetworkHandler() == null || mc.world == null) return;
        try (PendingUpdateManager pendingUpdateManager = ((ClientWorldAccessor) mc.world).invokeGetPendingUpdateManager().incrementSequence()) {
            int i = pendingUpdateManager.getSequence();
            mc.getNetworkHandler().sendPacket(packetCreator.predict(i));
        }
    }

    public boolean checkPause(boolean onlyMain) {
        return mc.options.useKey.isPressed() && (!onlyMain || mc.player.getActiveHand() == Hand.MAIN_HAND);
    }

    public void reset() {
        maxBreaksCount = 0;
        hasSwitch = false;
        secondHasSwitch = false;
        bypassTimer.setMs(999999);
        mineTimer.setMs(999999);
        instantTimer.setMs(999999);
        timer.setMs(999999);
        secondTimer.setMs(999999);
        targetPos = null;
        secondPos = null;
        started = false;
        secondStarted = false;
        publicProgress = 0;
        secondPublicProgress = 0;
        progress = 0;
        secondProgress = 0;
        lastTime = System.currentTimeMillis();
        secondLastTime = System.currentTimeMillis();
        render = 1;
    }

    // ---- LeavesHack util equivalents (minimal, see class javadoc) ----

    private void sendPacket(Packet<?> packet) {
        if (mc.getNetworkHandler() != null) mc.getNetworkHandler().sendPacket(packet);
    }

    /** InventoryUtil.switchToSlot with GlobalSetting ClientSwitch=true. */
    private void switchToSlot(int slot) {
        if (mc.player == null || slot < 0 || slot > 8) return;
        mc.player.getInventory().setSelectedSlot(slot);
        sendPacket(new UpdateSelectedSlotC2SPacket(slot));
    }

    /** EntityUtil.attackSwingHand with MainHand + Packet swing defaults. */
    private void attackSwingHand() {
        sendPacket(new HandSwingC2SPacket(Hand.MAIN_HAND));
    }

    /** InventoryUtil.getEnchantmentLevel. */
    private static int getEnchantmentLevel(ItemStack stack, RegistryKey<Enchantment> enchantment) {
        if (stack.isEmpty()) return 0;
        ItemEnchantmentsComponent enchantments = stack.getItem() == Items.ENCHANTED_BOOK
            ? stack.getOrDefault(DataComponentTypes.STORED_ENCHANTMENTS, ItemEnchantmentsComponent.DEFAULT)
            : stack.getEnchantments();
        for (var entry : enchantments.getEnchantmentEntries()) {
            if (entry.getKey().matchesKey(enchantment)) return entry.getIntValue();
        }
        return 0;
    }

    private Block getBlock(BlockPos pos) {
        return mc.world.getBlockState(pos).getBlock();
    }

    /** BlockUtil.hasCrystal: a live end crystal intersecting the block box. */
    private boolean hasCrystal(BlockPos pos) {
        Box box = new Box(pos);
        for (Entity entity : mc.world.getEntities()) {
            if (!entity.isAlive() || !(entity instanceof EndCrystalEntity)) continue;
            if (entity.getBoundingBox().intersects(box)) return true;
        }
        return false;
    }

    private boolean canSee(BlockPos pos, Direction side) {
        Vec3d testVec = pos.toCenterPos().add(side.getVector().getX() * 0.5, side.getVector().getY() * 0.5, side.getVector().getZ() * 0.5);
        HitResult result = mc.world.raycast(new RaycastContext(mc.player.getEyePos(), testVec, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, mc.player));
        return result == null || result.getType() == HitResult.Type.MISS;
    }

    /** BlockUtil.getClickSide: nearest visible side, Grim-direction fallback. */
    private Direction getClickSide(BlockPos pos) {
        Direction side = null;
        double range = 100;
        for (Direction i : Direction.values()) {
            if (!canSee(pos, i)) continue;
            double dist = MathHelper.sqrt((float) mc.player.getEyePos().squaredDistanceTo(pos.offset(i).toCenterPos()));
            if (dist > range) continue;
            side = i;
            range = dist;
        }
        if (side != null) return side;
        side = Direction.UP;
        for (Direction i : Direction.values()) {
            if (!isGrimDirection(pos, i)) continue;
            double dist = MathHelper.sqrt((float) mc.player.getEyePos().squaredDistanceTo(pos.offset(i).toCenterPos()));
            if (dist > range) continue;
            side = i;
            range = dist;
        }
        return side;
    }

    private static Box getCombinedBox(BlockPos pos, World level) {
        VoxelShape shape = level.getBlockState(pos).getCollisionShape(level, pos).offset(pos.getX(), pos.getY(), pos.getZ());
        Box combined = new Box(pos);
        for (Box box : shape.getBoundingBoxes()) {
            double minX = Math.max(box.minX, combined.minX);
            double minY = Math.max(box.minY, combined.minY);
            double minZ = Math.max(box.minZ, combined.minZ);
            double maxX = Math.min(box.maxX, combined.maxX);
            double maxY = Math.min(box.maxY, combined.maxY);
            double maxZ = Math.min(box.maxZ, combined.maxZ);
            combined = new Box(minX, minY, minZ, maxX, maxY, maxZ);
        }
        return combined;
    }

    private static boolean isIntersected(Box bb, Box other) {
        return other.maxX - VoxelShapes.MIN_SIZE > bb.minX
            && other.minX + VoxelShapes.MIN_SIZE < bb.maxX
            && other.maxY - VoxelShapes.MIN_SIZE > bb.minY
            && other.minY + VoxelShapes.MIN_SIZE < bb.maxY
            && other.maxZ - VoxelShapes.MIN_SIZE > bb.minZ
            && other.minZ + VoxelShapes.MIN_SIZE < bb.maxZ;
    }

    private static final double MIN_EYE_HEIGHT = 0.4;
    private static final double MAX_EYE_HEIGHT = 1.62;
    private static final double MOVEMENT_THRESHOLD = 0.0002;

    /** BlockUtil.isGrimDirection (Grim scaffolding position check). */
    private boolean isGrimDirection(BlockPos pos, Direction direction) {
        Box combined = getCombinedBox(pos, mc.world);
        ClientPlayerEntity player = mc.player;
        Box eyePositions = new Box(player.getX(), player.getY() + MIN_EYE_HEIGHT, player.getZ(), player.getX(), player.getY() + MAX_EYE_HEIGHT, player.getZ()).expand(MOVEMENT_THRESHOLD);
        if (isIntersected(eyePositions, combined)) {
            return true;
        }
        return !switch (direction) {
            case NORTH -> eyePositions.minZ > combined.minZ;
            case SOUTH -> eyePositions.maxZ < combined.maxZ;
            case EAST -> eyePositions.maxX < combined.maxX;
            case WEST -> eyePositions.minX > combined.minX;
            case UP -> eyePositions.maxY < combined.maxY;
            case DOWN -> eyePositions.minY > combined.minY;
        };
    }

    /** LeavesHack utils.math.Timer, trimmed to what this module uses. */
    public static class MineTimer {
        private long time;

        public MineTimer() {
            reset();
        }

        public MineTimer reset() {
            time = System.nanoTime();
            return this;
        }

        public boolean passedMs(long ms) {
            return System.nanoTime() - time >= ms * 1_000_000L;
        }

        public void setMs(long ms) {
            time = System.nanoTime() - ms * 1_000_000L;
        }
    }
}
