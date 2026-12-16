package org.wwss.addon.modules;

import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.friends.Friends;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.movement.NoFall;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.registry.Registries;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import org.wwss.addon.wwssAddon;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * w_SpearKill, passive spear-charge helper merged from Trouser-Streak's
 * SpearKill (etianl/Trouser-Streak, Lunge by etianl, Blink by Kimtaeho) and
 * DIH's SpearKill (ahigherdesire/dih-client, Poke + target selection).
 *
 * <p>Passive: the player charges the spear themselves; the module only
 * processes movement, and only while the use key (right mouse button) is
 * actually held down. It never sends attack packets, never swings and never
 * releases the charge. Spear charge damage is computed by the server from
 * the movement it sees, so the three modes fake or supply that movement:
 * Lunge = real velocity toward the target, Blink = hold movement packets
 * while charging and flush them near the target, Poke = stay in place and
 * send a back-and-forth movement burst so the server sees a fast step.
 *
 * <p>Differences from the originals: target selection follows DIH (cone FOV,
 * priority, lock) instead of Trouser's whitelist/blacklist, with targets
 * defaulting to players only; DIH's Rush is merged into Lunge; charge-ready
 * ticks use the official table (wood 15, gold/stone 14, copper 13, iron 12,
 * diamond 10, netherite 8) instead of Trouser's one-tick-early table;
 * hitbox-expand only widens the client targeting margin of the locked
 * target for aiming and does not affect server-side hit detection.
 */
public class w_SpearKill extends Module {
    public static w_SpearKill INSTANCE;

    public enum Mode { Lunge, Blink, Poke }
    public enum Priority { Crosshair, Distance, Health }
    public enum Targets { Players, PlayersHostile, AllLiving }
    public enum LungeDirection { DirectionBased, FromAbove, AutoFromAboveFirst }

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgTarget = settings.createGroup("Target");
    private final SettingGroup sgLunge = settings.createGroup("Lunge");
    private final SettingGroup sgBlink = settings.createGroup("Blink");
    private final SettingGroup sgPoke = settings.createGroup("Poke");
    private final SettingGroup sgRender = settings.createGroup("Render");

    // General
    private final Setting<Mode> mode = sgGeneral.add(new EnumSetting.Builder<Mode>()
        .name("mode")
        .description("Lunge = real velocity, Blink = packet delay, Poke = spoofed speed in place.（Lunge 真實突進，Blink 扣包，Poke 原地偽造速度）")
        .defaultValue(Mode.Lunge)
        .build());
    private final Setting<Boolean> faceTarget = sgGeneral.add(new BoolSetting.Builder()
        .name("face-target")
        .description("Turn toward the target while charging.（蓄力時輔助轉向目標）")
        .defaultValue(true)
        .build());
    private final Setting<Boolean> disableNoFall = sgGeneral.add(new BoolSetting.Builder()
        .name("disable-nofall")
        .description("Disable NoFall while charging.（蓄力時停用 NoFall）")
        .defaultValue(true)
        .build());
    private final Setting<Double> hitboxExpand = sgGeneral.add(new DoubleSetting.Builder()
        .name("hitbox-expand")
        .description("Expand the locked target's client hitbox margin for aiming; does not affect server hit detection and stacks with Meteor Hitboxes.（放大鎖定目標的客戶端碰撞箱邊距以利瞄準，不影響伺服器判定，與 Meteor Hitboxes 疊加）")
        .defaultValue(0.0)
        .min(0.0)
        .sliderRange(0.0, 1.0)
        .build());

    // Target
    private final Setting<Double> range = sgTarget.add(new DoubleSetting.Builder()
        .name("range")
        .description("How far targets can be picked.（索敵距離）")
        .defaultValue(12.0)
        .min(2.0)
        .sliderRange(2.0, 256.0)
        .build());
    private final Setting<Integer> fov = sgTarget.add(new IntSetting.Builder()
        .name("fov")
        .description("Target pick cone angle.（索敵錐形角度）")
        .defaultValue(90)
        .min(10)
        .sliderRange(10, 360)
        .build());
    private final Setting<Priority> priority = sgTarget.add(new EnumSetting.Builder<Priority>()
        .name("priority")
        .description("Which target wins in the cone.（錐形內目標優先級）")
        .defaultValue(Priority.Crosshair)
        .build());
    private final Setting<Boolean> crosshairFirst = sgTarget.add(new BoolSetting.Builder()
        .name("crosshair-first")
        .description("Take the entity under crosshair first.（優先準星下實體）")
        .defaultValue(true)
        .build());
    private final Setting<Boolean> lockTarget = sgTarget.add(new BoolSetting.Builder()
        .name("lock-target")
        .description("Keep the same target while valid.（鎖定同一目標）")
        .defaultValue(true)
        .build());
    private final Setting<Targets> targets = sgTarget.add(new EnumSetting.Builder<Targets>()
        .name("targets")
        .description("What the charge may aim at.（可瞄準的實體類型，預設只玩家）")
        .defaultValue(Targets.Players)
        .build());
    private final Setting<Boolean> ignoreFriends = sgTarget.add(new BoolSetting.Builder()
        .name("ignore-friends")
        .description("Do not target Meteor friends.（不瞄準 Meteor 好友）")
        .defaultValue(true)
        .build());
    private final Setting<Boolean> needSight = sgTarget.add(new BoolSetting.Builder()
        .name("need-sight")
        .description("Skip targets behind blocks.（跳過牆後目標）")
        .defaultValue(false)
        .build());
    private final Setting<Boolean> ignoreInvisible = sgTarget.add(new BoolSetting.Builder()
        .name("ignore-invisible")
        .description("Skip invisible entities.（跳過隱身實體）")
        .defaultValue(false)
        .build());
    private final Setting<Boolean> ignoreSleeping = sgTarget.add(new BoolSetting.Builder()
        .name("ignore-sleeping")
        .description("Skip sleeping entities.（跳過睡眠實體）")
        .defaultValue(true)
        .build());

    // Lunge
    private final Setting<Double> spearVelocity = sgLunge.add(new DoubleSetting.Builder()
        .name("spear-velocity")
        .description("Velocity applied toward the target.（朝目標的速度）")
        .defaultValue(5.0)
        .min(0.0)
        .sliderRange(0.0, 10.0)
        .visible(() -> mode.get() == Mode.Lunge)
        .build());
    private final Setting<Boolean> stopOnTarget = sgLunge.add(new BoolSetting.Builder()
        .name("stop-on-target")
        .description("Stop the lunge at the target.（到達目標時停止）")
        .defaultValue(true)
        .visible(() -> mode.get() == Mode.Lunge)
        .build());
    private final Setting<Double> stopDistance = sgLunge.add(new DoubleSetting.Builder()
        .name("stop-distance")
        .description("Distance to stop from the target hitbox.（距目標碰撞箱的停止距離）")
        .defaultValue(2.0)
        .min(0.0)
        .sliderRange(0.0, 10.0)
        .visible(() -> mode.get() == Mode.Lunge && stopOnTarget.get())
        .build());
    private final Setting<Integer> lungeDelayModifier = sgLunge.add(new IntSetting.Builder()
        .name("lunge-delay-modifier")
        .description("Percent of charge time before lunging.（蓄力完成百分比時突進）")
        .defaultValue(100)
        .min(0)
        .sliderRange(0, 100)
        .visible(() -> mode.get() == Mode.Lunge)
        .build());
    private final Setting<LungeDirection> lungeDirection = sgLunge.add(new EnumSetting.Builder<LungeDirection>()
        .name("lunge-direction")
        .description("Lunge direction mode.（突進方向模式）")
        .defaultValue(LungeDirection.DirectionBased)
        .visible(() -> mode.get() == Mode.Lunge)
        .build());
    private final Setting<Double> aboveHeight = sgLunge.add(new DoubleSetting.Builder()
        .name("above-height")
        .description("Blocks above target for FromAbove.（FromAbove 時高於目標格數）")
        .defaultValue(10.0)
        .min(5.0)
        .sliderRange(5.0, 50.0)
        .visible(() -> mode.get() == Mode.Lunge && lungeDirection.get() != LungeDirection.DirectionBased)
        .build());
    private final Setting<Double> aboveTriggerDistance = sgLunge.add(new DoubleSetting.Builder()
        .name("above-trigger-distance")
        .description("Distance to start the downward lunge.（開始向下突進的距離）")
        .defaultValue(3.0)
        .min(1.0)
        .sliderRange(1.0, 10.0)
        .visible(() -> mode.get() == Mode.Lunge && lungeDirection.get() != LungeDirection.DirectionBased)
        .build());
    private final Setting<Boolean> triggerValidation = sgLunge.add(new BoolSetting.Builder()
        .name("trigger-validation")
        .description("Validate the area above the target.（檢查目標上方區域有效性）")
        .defaultValue(true)
        .visible(() -> mode.get() == Mode.Lunge && lungeDirection.get() == LungeDirection.AutoFromAboveFirst)
        .build());

    // Blink
    private final Setting<Double> flushRange = sgBlink.add(new DoubleSetting.Builder()
        .name("flush-range")
        .description("Distance to target when flush occurs.（flush 時距目標距離）")
        .defaultValue(3.0)
        .min(1.0)
        .sliderRange(1.0, 10.0)
        .visible(() -> mode.get() == Mode.Blink)
        .build());
    private final Setting<Boolean> blinkLunge = sgBlink.add(new BoolSetting.Builder()
        .name("blink-lunge")
        .description("Combine Blink with velocity lunging.（Blink 疊加速度突進）")
        .defaultValue(false)
        .visible(() -> mode.get() == Mode.Blink)
        .build());
    private final Setting<Double> forceFlushDistance = sgBlink.add(new DoubleSetting.Builder()
        .name("force-flush-distance")
        .description("Distance to force a flush.（強制 flush 距離）")
        .defaultValue(9.5)
        .min(1.0)
        .sliderRange(1.0, 20.0)
        .visible(() -> mode.get() == Mode.Blink && !blinkLunge.get())
        .build());
    private final Setting<Double> distanceBoost = sgBlink.add(new DoubleSetting.Builder()
        .name("distance-boost")
        .description("Extra blocks added to start position.（起點後推的額外距離）")
        .defaultValue(0.0)
        .min(0.0)
        .sliderRange(0.0, 10.0)
        .visible(() -> mode.get() == Mode.Blink)
        .build());
    private final Setting<Double> blinkLungeStrength = sgBlink.add(new DoubleSetting.Builder()
        .name("blink-lunge-strength")
        .description("Velocity applied toward target.（朝目標速度）")
        .defaultValue(1.0)
        .min(0.1)
        .sliderRange(0.1, 2.0)
        .visible(() -> mode.get() == Mode.Blink && blinkLunge.get())
        .build());
    private final Setting<Integer> blinkLungeDelay = sgBlink.add(new IntSetting.Builder()
        .name("blink-lunge-delay")
        .description("Ticks to charge before lunging.（突進前蓄力 tick）")
        .defaultValue(15)
        .min(1)
        .sliderRange(1, 30)
        .visible(() -> mode.get() == Mode.Blink && blinkLunge.get())
        .build());

    // Poke
    private final Setting<Double> boost = sgPoke.add(new DoubleSetting.Builder()
        .name("boost")
        .description("Blocks per tick the server thinks you charge at.（伺服器以為的每 tick 衝刺距離）")
        .defaultValue(9.5)
        .min(1.0)
        .sliderRange(1.0, 22.0)
        .visible(() -> mode.get() == Mode.Poke)
        .build());

    // Render
    private final Setting<Boolean> renderTarget = sgRender.add(new BoolSetting.Builder()
        .name("render-target")
        .description("Render a box on the target.（渲染目標框）")
        .defaultValue(true)
        .build());

    private LivingEntity target;
    private boolean charging;
    private boolean wasCharging;

    // Blink state
    private final List<PlayerMoveC2SPacket> packets = new ArrayList<>();
    private boolean blinking;
    private boolean flushing;
    private Vec3d startPos;
    private double lastTargetDistance = Double.MAX_VALUE;
    private boolean wasApproaching;
    private int blinkChargeTicks;
    private int flushCooldown;

    // Lunge FromAbove state
    private boolean firstPhase;
    private Vec3d aboveTargetPos;

    // NoFall state
    private boolean wasNoFallEnabled;
    private boolean noFallToggled;

    public w_SpearKill() {
        super(wwssAddon.CATEGORY, "w_SpearKill", "Passive spear charge helper: Lunge, Blink or Poke movement only while holding right click to charge.（被動矛蓄力輔助，只在按住右鍵蓄力時生效，模塊加工移動，不模擬攻擊）");
        INSTANCE = this;
    }

    /** For the targeting-margin mixin: expand only the locked target. */
    public float getHitboxExpand(Entity entity) {
        if (!isActive() || !charging || entity != target) return 0.0f;
        return hitboxExpand.get().floatValue();
    }

    @Override
    public void onActivate() {
        resetState();
    }

    @Override
    public void onDeactivate() {
        if (blinking) flushPackets();
        resetState();
    }

    @Override
    public String getInfoString() {
        return mode.get().name();
    }

    private void resetState() {
        synchronized (packets) {
            packets.clear();
        }
        target = null;
        charging = false;
        wasCharging = false;
        blinking = false;
        flushing = false;
        startPos = null;
        lastTargetDistance = Double.MAX_VALUE;
        wasApproaching = false;
        blinkChargeTicks = 0;
        flushCooldown = 0;
        firstPhase = false;
        aboveTargetPos = null;
        restoreNoFall();
    }

    private Vec3d playerPos() {
        return new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ());
    }

    private boolean isChargingSpear() {
        // Only while the use key (right mouse button) is actually held:
        // releasing it stops everything even if isUsingItem lags a tick.
        if (mc.player == null || !mc.options.useKey.isPressed()
            || !mc.player.isUsingItem() || mc.player.hasVehicle()) return false;
        return Registries.ITEM.getId(mc.player.getActiveItem().getItem()).getPath().contains("spear");
    }

    /** Official charge activation delay in ticks, by spear material. */
    private int readyTicks(Item item) {
        String name = Registries.ITEM.getId(item).getPath();
        if (name.contains("wooden")) return 15;
        if (name.contains("stone") || name.contains("golden")) return 14;
        if (name.contains("copper")) return 13;
        if (name.contains("iron")) return 12;
        if (name.contains("diamond")) return 10;
        if (name.contains("netherite")) return 8;
        return 15;
    }

    private int activeReadyTicks() {
        Item item = mc.player.getActiveHand() == Hand.MAIN_HAND
            ? mc.player.getMainHandStack().getItem()
            : mc.player.getOffHandStack().getItem();
        return readyTicks(item);
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null) return;

        charging = isChargingSpear();
        handleNoFall();

        if (!charging) {
            if (wasCharging && blinking) {
                if (target != null && faceTarget.get()) rotateToTarget(target);
                flushPackets();
                blinking = false;
                startPos = null;
            }
            target = null;
            blinkChargeTicks = 0;
            lastTargetDistance = Double.MAX_VALUE;
            wasApproaching = false;
            firstPhase = false;
            aboveTargetPos = null;
            wasCharging = false;
            return;
        }

        if (target == null || !isValid(target) || !lockTarget.get()) {
            LivingEntity picked = pickTarget();
            if (picked != null) target = picked;
            else if (target != null && !isValid(target)) target = null;
        }
        if (target != null && faceTarget.get()) rotateToTarget(target);

        switch (mode.get()) {
            case Lunge -> tickLunge();
            case Blink -> tickBlink();
            case Poke -> { /* handled after the movement packet, in TickEvent.Post */ }
        }

        wasCharging = true;
    }

    @EventHandler
    private void onTickPost(TickEvent.Post event) {
        if (mode.get() != Mode.Poke || !charging || !mc.options.useKey.isPressed() || target == null) return;
        if (mc.player == null || mc.world == null || mc.player.hasVehicle() || mc.player.isSpectator()) return;
        if (mc.player.getItemUseTime() < activeReadyTicks()) return;
        if (!inReach(target)) return;

        float yaw = mc.player.getYaw();
        float pitch = mc.player.getPitch();
        Vec3d dir = flat(yaw);
        double perPacket = mc.player.isGliding() ? Math.sqrt(300.0) : 10.0;
        double room = clearDistance(dir.multiply(-1.0), reach(5, perPacket));
        Plan plan = returning(boost.get(), room, perPacket);
        if (plan.boost() < 1.0) return;
        sendBurst(playerPos(), dir, yaw, pitch, plan);
    }

    // --- Lunge (Trouser-Streak) ---

    private void tickLunge() {
        if (target == null) return;
        int trigger = Math.round(activeReadyTicks() * (lungeDelayModifier.get() / 100.0f));
        if (mc.player.getItemUseTime() < trigger) return;

        if (stopOnTarget.get()) {
            Box playerBox = mc.player.getBoundingBox().expand(stopDistance.get());
            if (playerBox.intersects(target.getBoundingBox())) {
                mc.player.setVelocity(Vec3d.ZERO);
                mc.player.setSprinting(false);
                firstPhase = false;
                aboveTargetPos = null;
                return;
            }
        }

        Vec3d playerPos = playerPos();
        Vec3d targetCenter = target.getBoundingBox().getCenter();
        Vec3d dir;

        switch (lungeDirection.get()) {
            case FromAbove, AutoFromAboveFirst -> {
                if (!firstPhase || aboveTargetPos == null) {
                    aboveTargetPos = new Vec3d(targetCenter.x, targetCenter.y + aboveHeight.get(), targetCenter.z);
                    firstPhase = true;
                }
                boolean pathValid = lungeDirection.get() == LungeDirection.FromAbove
                    || isFromAbovePathValid(aboveTargetPos, targetCenter);
                if (!pathValid || playerPos.distanceTo(aboveTargetPos) < aboveTriggerDistance.get()) {
                    dir = targetCenter.subtract(playerPos).normalize();
                    firstPhase = false;
                } else {
                    dir = aboveTargetPos.subtract(playerPos).normalize();
                }
            }
            default -> dir = targetCenter.subtract(playerPos).normalize();
        }

        mc.player.setSprinting(true);
        mc.player.setVelocity(dir.multiply(spearVelocity.get()));
    }

    private boolean isFromAbovePathValid(Vec3d abovePos, Vec3d targetCenter) {
        if (isInvalidPos(abovePos)) return false;
        if (triggerValidation.get()) {
            double checkDistance = aboveTriggerDistance.get();
            int radius = (int) checkDistance;
            for (int x = -radius; x <= radius; x++) {
                for (int y = -radius; y <= radius; y++) {
                    for (int z = -radius; z <= radius; z++) {
                        Vec3d testPos = abovePos.add(x, y, z);
                        if (testPos.distanceTo(abovePos) <= checkDistance && isInvalidPos(testPos)) return false;
                    }
                }
            }
        }
        int steps = Math.max(10, (int) (abovePos.distanceTo(targetCenter) * 2.5));
        for (int i = 1; i < steps; i++) {
            if (isInvalidPos(abovePos.lerp(targetCenter, i / (double) steps))) return false;
        }
        return true;
    }

    private boolean isInvalidPos(Vec3d pos) {
        if (mc.world == null || mc.player == null) return true;
        double clampedY = MathHelper.clamp(pos.y, mc.world.getBottomY(), mc.world.getTopYInclusive() - 1);
        if (clampedY != pos.y) return true;
        Box box = mc.player.getBoundingBox().offset(pos.subtract(playerPos()));
        return !mc.world.isSpaceEmpty(mc.player, box);
    }

    // --- Blink (Trouser-Streak) ---

    private void tickBlink() {
        blinkChargeTicks++;
        if (flushCooldown > 0) flushCooldown--;

        if (!wasCharging) startBlink();

        if (blinkLunge.get() && target != null && flushCooldown == 0
            && blinkChargeTicks >= blinkLungeDelay.get()) {
            Vec3d viewDir = Vec3d.fromPolar(mc.player.getPitch(), mc.player.getYaw());
            mc.player.setSprinting(true);
            mc.player.setVelocity(viewDir.multiply(blinkLungeStrength.get()));
        }

        if (!blinking || target == null) return;
        double currentDistance = mc.player.distanceTo(target);
        boolean approaching = currentDistance < lastTargetDistance;
        boolean shouldFlush = currentDistance <= flushRange.get()
            || (wasApproaching && !approaching && currentDistance < 8.0);

        if (!shouldFlush && !blinkLunge.get() && startPos != null
            && playerPos().distanceTo(startPos) >= forceFlushDistance.get()) {
            flushPackets();
            startBlink();
            return;
        }

        if (shouldFlush) {
            if (faceTarget.get()) rotateToTarget(target);
            flushPackets();
            if (blinkLunge.get()) flushCooldown = blinkLungeDelay.get();
            startBlink();
        } else {
            lastTargetDistance = currentDistance;
            wasApproaching = approaching;
        }
    }

    private void startBlink() {
        blinking = true;
        startPos = playerPos();
        synchronized (packets) {
            packets.clear();
        }
        lastTargetDistance = target != null ? mc.player.distanceTo(target) : Double.MAX_VALUE;
        wasApproaching = false;
    }

    private void flushPackets() {
        if (mc.player == null || mc.getNetworkHandler() == null) return;
        synchronized (packets) {
            if (packets.isEmpty()) return;
            flushing = true;
            Vec3d currentPos = playerPos();
            double distance = startPos != null ? startPos.distanceTo(currentPos) : 0;
            if (distance < flushRange.get()) {
                packets.clear();
                flushing = false;
                return;
            }

            Vec3d sendStartPos = startPos;
            double boostValue = distanceBoost.get();
            if (boostValue > 0 && startPos != null) {
                Vec3d direction = currentPos.subtract(startPos);
                Vec3d horizontalDir = new Vec3d(direction.x, 0, direction.z).normalize();
                if (horizontalDir.length() > 0.01) {
                    Vec3d targetPos = startPos.subtract(horizontalDir.multiply(boostValue));
                    HitResult hit = mc.world.raycast(new RaycastContext(
                        startPos, targetPos,
                        RaycastContext.ShapeType.COLLIDER,
                        RaycastContext.FluidHandling.NONE,
                        mc.player));
                    sendStartPos = hit.getType() == HitResult.Type.MISS
                        ? targetPos
                        : hit.getPos().add(horizontalDir.multiply(0.5));
                }
            }

            if (sendStartPos != null) {
                mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.Full(
                    sendStartPos.x, sendStartPos.y, sendStartPos.z,
                    mc.player.getYaw(), mc.player.getPitch(), false, false));
            }
            mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.Full(
                currentPos.x, currentPos.y, currentPos.z,
                mc.player.getYaw(), mc.player.getPitch(),
                mc.player.isOnGround(), mc.player.horizontalCollision));
            packets.clear();
            flushing = false;
        }
    }

    @EventHandler
    private void onSendPacket(PacketEvent.Send event) {
        if (mode.get() != Mode.Blink || !blinking || flushing) return;
        if (!(event.packet instanceof PlayerMoveC2SPacket packet)) return;
        event.cancel();
        synchronized (packets) {
            if (!packets.isEmpty() && isSamePacket(packet, packets.get(packets.size() - 1))) return;
            packets.add(packet);
        }
    }

    @EventHandler
    private void onReceivePacket(PacketEvent.Receive event) {
        if (!(event.packet instanceof PlayerPositionLookS2CPacket)) return;
        if (mode.get() == Mode.Blink && blinking && mc.player != null) {
            synchronized (packets) {
                packets.clear();
            }
            startPos = playerPos();
            lastTargetDistance = target != null ? mc.player.distanceTo(target) : Double.MAX_VALUE;
            wasApproaching = false;
        }
    }

    private boolean isSamePacket(PlayerMoveC2SPacket a, PlayerMoveC2SPacket b) {
        return a.isOnGround() == b.isOnGround()
            && a.getYaw(-1) == b.getYaw(-1)
            && a.getPitch(-1) == b.getPitch(-1)
            && a.getX(-1) == b.getX(-1)
            && a.getY(-1) == b.getY(-1)
            && a.getZ(-1) == b.getZ(-1);
    }

    // --- Poke (DIH velocity spoof, rewritten) ---

    private record Plan(int pads, double back, double forward) {
        double boost() {
            return back + forward;
        }
    }

    private static double reach(int n, double perPacket) {
        return perPacket * Math.sqrt(Math.max(1, Math.min(n, 5))) - 0.05;
    }

    private static Plan returning(double boostValue, double clearBack, double perPacket) {
        double want = Math.min(boostValue, clearBack);
        for (int pads = 0; pads < 5; pads++) {
            if (reach(pads + 1, perPacket) >= want) return new Plan(pads, Math.max(0.0, want), 0.0);
        }
        return new Plan(4, reach(5, perPacket), 0.0);
    }

    private double clearDistance(Vec3d dir, double max) {
        Box box = mc.player.getBoundingBox();
        double travelled = 0.0;
        while (travelled < max) {
            double next = Math.min(max, travelled + 0.25);
            if (!mc.world.isSpaceEmpty(mc.player, box.offset(dir.multiply(next)))) {
                return Math.max(0.0, travelled - 0.25);
            }
            travelled = next;
        }
        return max;
    }

    private void sendBurst(Vec3d start, Vec3d dir, float yaw, float pitch, Plan plan) {
        boolean onGround = mc.player.isOnGround();
        boolean collision = mc.player.horizontalCollision;
        boolean sprinting = mc.player.isSprinting();
        Vec3d back = start.subtract(dir.multiply(plan.back()));
        Vec3d ahead = start.add(dir.multiply(plan.forward()));
        if (sprinting) mc.getNetworkHandler().sendPacket(
            new ClientCommandC2SPacket(mc.player, ClientCommandC2SPacket.Mode.STOP_SPRINTING));
        for (int i = 0; i < plan.pads(); i++) {
            mc.getNetworkHandler().sendPacket(move(start, yaw, pitch, onGround, collision));
        }
        mc.getNetworkHandler().sendPacket(move(back, yaw, pitch, onGround, collision));
        mc.getNetworkHandler().sendPacket(move(ahead, yaw, pitch, onGround, collision));
        if (plan.forward() > 0.0) {
            mc.getNetworkHandler().sendPacket(move(start, yaw, pitch, onGround, collision));
        }
        if (sprinting) mc.getNetworkHandler().sendPacket(
            new ClientCommandC2SPacket(mc.player, ClientCommandC2SPacket.Mode.START_SPRINTING));
    }

    private static PlayerMoveC2SPacket move(Vec3d at, float yaw, float pitch, boolean onGround, boolean collision) {
        return new PlayerMoveC2SPacket.Full(at.x, at.y, at.z, yaw, pitch, onGround, collision);
    }

    /** Server hit-ray prediction with the vanilla 0.125 margin, never the expanded client box. */
    private boolean inReach(LivingEntity entity) {
        Vec3d eyes = mc.player.getEyePos();
        Vec3d look = Vec3d.fromPolar(mc.player.getPitch(), mc.player.getYaw());
        Box box = entity.getBoundingBox().expand(0.125);
        return box.contains(eyes) || box.raycast(eyes, eyes.add(look.multiply(4.5))).isPresent();
    }

    private static Vec3d flat(float yaw) {
        double rad = Math.toRadians(yaw);
        return new Vec3d(-Math.sin(rad), 0.0, Math.cos(rad));
    }

    // --- Target selection (DIH) ---

    private LivingEntity pickTarget() {
        double pickRange = range.get();
        if (crosshairFirst.get() && mc.crosshairTarget instanceof EntityHitResult hit
            && hit.getEntity() instanceof LivingEntity looked && isValid(looked)) {
            return looked;
        }
        Vec3d eyes = mc.player.getEyePos();
        Vec3d look = Vec3d.fromPolar(mc.player.getPitch(), mc.player.getYaw());
        double halfFov = fov.get() * 0.5;
        Comparator<LivingEntity> byAngle = Comparator.comparingDouble(
            e -> angleBetween(look, e.getBoundingBox().getCenter().subtract(eyes)));
        Comparator<LivingEntity> order = switch (priority.get()) {
            case Distance -> Comparator.comparingDouble(mc.player::squaredDistanceTo);
            case Health -> Comparator.comparingDouble(e -> e.getHealth() + e.getAbsorptionAmount());
            case Crosshair -> byAngle;
        };
        return mc.world.getEntitiesByClass(LivingEntity.class,
                mc.player.getBoundingBox().expand(pickRange),
                e -> isValid(e)
                    && angleBetween(look, e.getBoundingBox().getCenter().subtract(eyes)) <= halfFov)
            .stream()
            .min(order.thenComparing(byAngle))
            .orElse(null);
    }

    private static double angleBetween(Vec3d a, Vec3d b) {
        double dot = a.normalize().dotProduct(b.normalize());
        return Math.toDegrees(Math.acos(MathHelper.clamp(dot, -1.0, 1.0)));
    }

    private boolean isValid(LivingEntity entity) {
        if (entity == mc.player || !entity.isAlive() || entity.isRemoved()) return false;
        if (entity instanceof PlayerEntity player) {
            if (player.isSpectator()) return false;
            if (ignoreFriends.get() && Friends.get().isFriend(player)) return false;
            if (ignoreSleeping.get() && entity.isSleeping()) return false;
        }
        if (ignoreInvisible.get() && entity.isInvisible()) return false;
        boolean typeOk = switch (targets.get()) {
            case Players -> entity instanceof PlayerEntity;
            case PlayersHostile -> entity instanceof PlayerEntity || entity instanceof HostileEntity;
            case AllLiving -> true;
        };
        if (!typeOk) return false;
        if (mc.player.squaredDistanceTo(entity) > range.get() * range.get()) return false;
        return !needSight.get() || mc.player.canSee(entity);
    }

    private void rotateToTarget(LivingEntity entity) {
        Vec3d eyePos = mc.player.getEyePos();
        Box box = entity.getBoundingBox();
        double targetCenterY = box.getCenter().y;
        double heightDiff = targetCenterY - eyePos.y;
        double boxHeight = box.getLengthY();
        double targetY;
        if (Math.abs(heightDiff) < 1.0) {
            targetY = targetCenterY;
        } else if (heightDiff > 0) {
            targetY = targetCenterY - boxHeight * Math.min(heightDiff / 5.0, 0.4);
        } else {
            targetY = targetCenterY + boxHeight * Math.min(-heightDiff / 5.0, 0.4);
        }
        Vec3d toTarget = new Vec3d(box.getCenter().x, targetY, box.getCenter().z)
            .subtract(eyePos).normalize();
        float yaw = (float) (Math.toDegrees(Math.atan2(toTarget.z, toTarget.x)) - 90.0);
        float pitch = (float) -Math.toDegrees(Math.asin(toTarget.y));
        mc.player.setYaw(yaw);
        mc.player.setHeadYaw(yaw);
        mc.player.setPitch(pitch);
    }

    private void handleNoFall() {
        if (!disableNoFall.get()) {
            restoreNoFall();
            return;
        }
        if (charging && !noFallToggled) {
            wasNoFallEnabled = Modules.get().get(NoFall.class).isActive();
            if (wasNoFallEnabled) {
                Modules.get().get(NoFall.class).toggle();
                noFallToggled = true;
            }
        } else if (!charging) {
            restoreNoFall();
        }
    }

    private void restoreNoFall() {
        if (noFallToggled && wasNoFallEnabled && Modules.get().get(NoFall.class) != null
            && !Modules.get().get(NoFall.class).isActive()) {
            Modules.get().get(NoFall.class).toggle();
        }
        noFallToggled = false;
        wasNoFallEnabled = false;
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (!renderTarget.get() || !charging || target == null || mc.world == null) return;
        SettingColor side = new SettingColor(255, 60, 60, 60);
        SettingColor line = new SettingColor(255, 60, 60, 255);
        event.renderer.box(target.getBoundingBox(), side, line, ShapeMode.Both, 0);
    }
}
