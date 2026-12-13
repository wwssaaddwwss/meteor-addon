package org.wwss.addon.modules.betterelytrafly;

import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Category;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.misc.InventoryTweaks;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.MovementType;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.wwss.addon.events.MoveEvent;
import org.wwss.addon.events.TravelEvent;
import org.wwss.addon.utils.elytra.ElytraSpeedRamp;

/**
 * Extracted Better Elytra Fly module.
 * Pass the category registered by your MeteorAddon when constructing this module.
 */
public class w_BetterElytraFly extends Module {
    private static final MinecraftClient mc = MinecraftClient.getInstance();
    private static final int ELYTRA_MAX_DAMAGE = new ItemStack(Items.ELYTRA).getMaxDamage();
    private static final int REPLACE_RETRY_DELAY_TICKS = 5;
    private static final int NO_REPLACEMENT_WARNING_DELAY_TICKS = 100;

    private final ElytraSpeedRamp speedRamp = new ElytraSpeedRamp();
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgSpeedAcceleration = settings.createGroup("Speed Acceleration");
    private final SettingGroup sgElytraReplace = settings.createGroup("Elytra Replace");

    public final Setting<Boolean> autoStop = sgGeneral.add(new BoolSetting.Builder()
        .name("Stop in Unloaded Chunks")
        .description("Stops flight movement when the current chunk is unloaded.（目前區塊未載入時停止飛行移動）")
        .defaultValue(true)
        .build());

    public final Setting<Double> speed = sgGeneral.add(new DoubleSetting.Builder()
        .name("Flight Speed")
        .description("Horizontal flight speed before acceleration.（加速前的水平飛行速度）")
        .defaultValue(1.8).min(0.1).sliderMin(0.1).max(20).sliderMax(20)
        .onChanged(this::onInitialSpeedChanged)
        .build());

    public final Setting<Double> downSpeed = sgGeneral.add(new DoubleSetting.Builder()
        .name("Descent Speed")
        .description("Descent speed while sneaking.（潛行時的下降速度）")
        .defaultValue(1).min(0.1).sliderMin(0.1).max(3).sliderMax(3)
        .build());

    private final Setting<Boolean> w_NoCrash = sgGeneral.add(new BoolSetting.Builder()
        .name("w_NoCrash")
        .description("Anti-crash when approaching an obstacle.（接近障礙物時防撞）")
        .defaultValue(true)
        .build());

    private final Setting<Double> distance = sgGeneral.add(new DoubleSetting.Builder()
        .name("distance")
        .defaultValue(5.0)
        .min(0.0)
        .max(10.0)
        .sliderMin(0.0)
        .sliderMax(10.0)
        .build());

    public final Setting<Boolean> speedAcceleration = sgSpeedAcceleration.add(new BoolSetting.Builder()
        .name("Enable")
        .description("Increases flight speed while gliding.（滑翔時提升飛行速度）")
        .defaultValue(false)
        .onChanged(value -> speedRamp.reset())
        .build());

    public final Setting<Double> speedIncreasePerSecond = sgSpeedAcceleration.add(new DoubleSetting.Builder()
        .name("Speed Increase Per Second")
        .description("Speed added for each second of active gliding.（滑翔每秒增加的速度）")
        .defaultValue(0.1).min(0.0).sliderMin(0.0).max(20.0).sliderMax(2.0)
        .visible(speedAcceleration::get)
        .build());

    public final Setting<Double> maxSpeed = sgSpeedAcceleration.add(new DoubleSetting.Builder()
        .name("Max Speed")
        .description("Maximum accelerated flight speed; never lower than Flight Speed.（加速後的最高飛行速度，不低於飛行速度）")
        .defaultValue(1.8).min(0.1).sliderMin(0.1).max(20.0).sliderMax(20.0)
        .onChanged(this::onMaxSpeedChanged)
        .visible(speedAcceleration::get)
        .build());

    public final Setting<Boolean> disableAccelerationWhileAscending = sgSpeedAcceleration.add(new BoolSetting.Builder()
        .name("Disable Acceleration While Ascending")
        .description("Pauses acceleration while holding jump without reducing current speed.（按住跳躍時暫停加速，不降低目前速度）")
        .defaultValue(false)
        .visible(speedAcceleration::get)
        .build());

    public final Setting<Boolean> resetAfterLagback = sgSpeedAcceleration.add(new BoolSetting.Builder()
        .name("Reset After Lagback")
        .description("Resets to Flight Speed and holds it for five seconds after a server position correction.（伺服器拉回位置後重置為飛行速度並保持五秒）")
        .defaultValue(true)
        .visible(speedAcceleration::get)
        .build());

    private final Setting<Boolean> elytraReplace = sgElytraReplace.add(new BoolSetting.Builder()
        .name("Enabled")
        .description("Automatically replaces a nearly broken equipped elytra.（自動更換快壞的已裝備鞘翅）")
        .defaultValue(false)
        .build());

    private final Setting<Integer> durabilityThreshold = sgElytraReplace.add(new IntSetting.Builder()
        .name("Durability Threshold")
        .description("Replace the equipped elytra when remaining durability reaches this value.（已裝備鞘翅剩餘耐久達到此值時更換）")
        .defaultValue(2).min(1).max(ELYTRA_MAX_DAMAGE - 1).sliderMin(1).sliderMax(ELYTRA_MAX_DAMAGE - 1)
        .visible(elytraReplace::get)
        .build());

    private final Setting<Boolean> chatFeedback = sgElytraReplace.add(new BoolSetting.Builder()
        .name("Chat Feedback")
        .description("Shows replacement and compatibility messages in chat.（在聊天欄顯示更換與相容性訊息）")
        .defaultValue(true)
        .visible(elytraReplace::get)
        .build());

    private final Setting<Boolean> onlyWhileFlying = sgElytraReplace.add(new BoolSetting.Builder()
        .name("Only While Flying")
        .description("Only replaces the equipped elytra while the player is gliding.（只在玩家滑翔時更換已裝備鞘翅）")
        .defaultValue(false)
        .visible(elytraReplace::get)
        .build());

    private final Setting<Boolean> inventoryTweaksCompatibility = sgElytraReplace.add(new BoolSetting.Builder()
        .name("InventoryTweaks Compatibility")
        .description("Temporarily disables Inventory Tweaks while replacing the elytra.（更換鞘翅時暫時停用 Inventory Tweaks）")
        .defaultValue(true)
        .visible(elytraReplace::get)
        .build());

    private final Setting<Integer> compatibilityDelay = sgElytraReplace.add(new IntSetting.Builder()
        .name("Compatibility Delay")
        .description("Ticks to wait before restoring Inventory Tweaks after replacement.（更換後等待多少 tick 才恢復 Inventory Tweaks）")
        .defaultValue(10).min(1).max(60).sliderMin(1).sliderMax(60)
        .visible(() -> elytraReplace.get() && inventoryTweaksCompatibility.get())
        .build());


    private boolean hasElytra;
    private boolean inventoryTweaksWasActive;
    private int inventoryTweaksRestoreCountdown;
    private int replaceRetryCountdown;
    private int noReplacementWarningCountdown;
    private boolean normalizingMaxSpeed;

    private boolean hasBlockInDirection(Vec3d horizontalDir, double maxDistance) {
        if (mc.player == null || mc.world == null || maxDistance <= 0) return false;

        Vec3d dir = new Vec3d(horizontalDir.x, 0, horizontalDir.z);
        if (dir.lengthSquared() < 1.0E-8) return false;
        dir = dir.normalize();

        Vec3d pos = new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ());
        double step = 0.5;

        for (double d = step; d <= maxDistance; d += step) {
            Vec3d targetVec = pos.add(dir.multiply(d));
            BlockPos target = BlockPos.ofFloored(targetVec.x, targetVec.y, targetVec.z);
            BlockState state = mc.world.getBlockState(target);
            if (!state.getCollisionShape(mc.world, target).isEmpty()) {
                return true;
            }
        }

        Vec3d endVec = pos.add(dir.multiply(maxDistance));
        BlockPos endTarget = BlockPos.ofFloored(endVec.x, endVec.y, endVec.z);
        return !mc.world.getBlockState(endTarget).getCollisionShape(mc.world, endTarget).isEmpty();
    }

    private boolean hasBlockAhead(double maxDistance) {
        if (mc.player == null) return false;
        Vec3d rotation = mc.player.getRotationVec(1.0f);
        return hasBlockInDirection(new Vec3d(rotation.x, 0, rotation.z), maxDistance);
    }

    private float vectorToYaw(double x, double z) {
        return (float) Math.toDegrees(Math.atan2(-x, z));
    }

    private void turnTowards(Vec3d horizontalDir) {
        if (mc.player == null || horizontalDir.lengthSquared() < 1.0E-8) return;
        float targetYaw = vectorToYaw(horizontalDir.x, horizontalDir.z);
        mc.player.setYaw(targetYaw);
        mc.player.headYaw = targetYaw;
        info("angle changed to " + mc.player.getYaw());
    }

    private void stopElytraFlight() {
        if (mc.player == null) return;
        if (mc.player.isGliding()) {
            mc.player.stopGliding();
        }
        mc.player.setVelocity(0.0, 0.0, 0.0);
    }

    public w_BetterElytraFly(Category category) {
        super(category, "w_better-elytra-fly", "Improves elytra flight control and can automatically replace a nearly broken elytra. From WaveXinAddon（改善鞘翅飛行控制，快壞的鞘翅會自動更換，來源 WaveXinAddon）");
    }

    @Override
    public void onActivate() {
        if (mc.player != null) {
            if (!mc.player.isCreative()) mc.player.getAbilities().allowFlying = false;
            mc.player.getAbilities().flying = false;
        }
        hasElytra = false;
        inventoryTweaksWasActive = false;
        inventoryTweaksRestoreCountdown = 0;
        replaceRetryCountdown = 0;
        noReplacementWarningCountdown = 0;
        speedRamp.reset();
    }

    @Override
    public void onDeactivate() {
        hasElytra = false;
        restoreInventoryTweaks();
        inventoryTweaksRestoreCountdown = 0;
        replaceRetryCountdown = 0;
        noReplacementWarningCountdown = 0;
        speedRamp.reset();
        if (mc.player != null) {
            if (!mc.player.isCreative()) mc.player.getAbilities().allowFlying = false;
            mc.player.getAbilities().flying = false;
        }
    }

    @EventHandler
    public void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null) {
            hasElytra = false;
            speedRamp.reset();
            return;
        }
        if (w_NoCrash.get() && mc.player.isGliding() && hasBlockAhead(distance.get())) {
            Vec3d rot = mc.player.getRotationVec(1.0f);
            Vec3d forward = new Vec3d(rot.x, 0, rot.z);

            if (forward.lengthSquared() > 1.0E-8) {
                forward = forward.normalize();
                Vec3d leftTangent = new Vec3d(-forward.z, 0, forward.x);
                Vec3d rightTangent = new Vec3d(forward.z, 0, -forward.x);

                boolean leftBlocked = hasBlockInDirection(leftTangent, distance.get());
                boolean rightBlocked = hasBlockInDirection(rightTangent, distance.get());

                if (!leftBlocked) {
                    turnTowards(leftTangent);
                } else if (!rightBlocked) {
                    turnTowards(rightTangent);
                } else {
                    stopElytraFlight();
                    return;
                }
            }
        }
        ItemStack chestStack = mc.player.getEquippedStack(EquipmentSlot.CHEST);
        hasElytra = isUsableElytra(chestStack);
        speedRamp.tick(hasElytra && mc.player.isGliding(),
            !disableAccelerationWhileAscending.get() || !mc.options.jumpKey.isPressed());
    }

    @EventHandler
    private void onPacketReceive(PacketEvent.Receive event) {
        if (event.packet instanceof PlayerPositionLookS2CPacket) {
            speedRamp.onLagback(resetAfterLagback.get());
        }
    }

    @EventHandler
    private void onElytraReplaceTick(TickEvent.Post event) {
        updateReplacementCountdowns();
        if (!elytraReplace.get()) {
            restoreInventoryTweaks();
            return;
        }
        if (mc.player == null || mc.world == null || replaceRetryCountdown > 0) return;

        ItemStack equipped = mc.player.getEquippedStack(EquipmentSlot.CHEST);
        if (!equipped.isOf(Items.ELYTRA)) return;
        if (onlyWhileFlying.get() && !mc.player.isGliding()) return;
        int remainingDurability = remainingDurability(equipped);
        if (remainingDurability > durabilityThreshold.get()) return;

        int[] replacementDurability = {0};
        FindItemResult replacement = InvUtils.find(stack -> {
            if (!stack.isOf(Items.ELYTRA)) return false;
            int remaining = remainingDurability(stack);
            if (remaining <= durabilityThreshold.get()) return false;
            replacementDurability[0] = remaining;
            return true;
        });

        if (!replacement.found()) {
            warnNoReplacement();
            return;
        }

        temporarilyDisableInventoryTweaks();
        InvUtils.move().from(replacement.slot()).toArmor(2);
        replaceRetryCountdown = REPLACE_RETRY_DELAY_TICKS;
        noReplacementWarningCountdown = 0;
        if (chatFeedback.get()) info("Replaced elytra (remaining durability: %d -> %d).", remainingDurability, replacementDurability[0]);
        if (inventoryTweaksWasActive) {
            inventoryTweaksRestoreCountdown = Math.max(inventoryTweaksRestoreCountdown, compatibilityDelay.get());
        }
    }

    private void updateReplacementCountdowns() {
        if (replaceRetryCountdown > 0) replaceRetryCountdown--;
        if (noReplacementWarningCountdown > 0) noReplacementWarningCountdown--;
        if (inventoryTweaksRestoreCountdown > 0 && --inventoryTweaksRestoreCountdown == 0) restoreInventoryTweaks();
    }

    private void warnNoReplacement() {
        if (!chatFeedback.get() || noReplacementWarningCountdown > 0) return;
        warning("No replacement elytra was found with durability above %d.", durabilityThreshold.get());
        noReplacementWarningCountdown = NO_REPLACEMENT_WARNING_DELAY_TICKS;
    }

    private void temporarilyDisableInventoryTweaks() {
        if (!inventoryTweaksCompatibility.get() || inventoryTweaksWasActive) return;
        InventoryTweaks module = Modules.get().get(InventoryTweaks.class);
        if (module == null || !module.isActive()) return;
        inventoryTweaksWasActive = true;
        module.toggle();
        if (chatFeedback.get()) info("Temporarily disabled Inventory Tweaks.");
    }

    private void restoreInventoryTweaks() {
        if (!inventoryTweaksWasActive) return;
        InventoryTweaks module = Modules.get().get(InventoryTweaks.class);
        if (module != null && !module.isActive()) {
            module.toggle();
            if (chatFeedback.get()) info("Restored Inventory Tweaks.");
        }
        inventoryTweaksWasActive = false;
    }

    protected final Vec3d getRotationVector(float pitch, float yaw) {
        float f = pitch * 0.017453292F;
        float g = -yaw * 0.017453292F;
        float h = MathHelper.cos(g);
        float i = MathHelper.sin(g);
        float j = MathHelper.cos(f);
        float k = MathHelper.sin(f);
        return new Vec3d(i * j, -k, h * j);
    }

    public final Vec3d getRotationVec(float tickDelta) {
        return getRotationVector(0, mc.player.getYaw(tickDelta));
    }

    public static boolean recastElytra(ClientPlayerEntity player) {
        if (checkConditions(player) && ignoreGround(player)) {
            player.networkHandler.sendPacket(new ClientCommandC2SPacket(player, ClientCommandC2SPacket.Mode.START_FALL_FLYING));
            return true;
        }
        return false;
    }

    public static boolean checkConditions(ClientPlayerEntity player) {
        ItemStack stack = player.getEquippedStack(EquipmentSlot.CHEST);
        return !player.getAbilities().flying && !player.hasVehicle() && !player.isClimbing()
            && stack.isOf(Items.ELYTRA) && isUsableElytra(stack);
    }

    private static boolean ignoreGround(ClientPlayerEntity player) {
        if (player.isTouchingWater() || player.hasStatusEffect(StatusEffects.LEVITATION)) return false;
        ItemStack stack = player.getEquippedStack(EquipmentSlot.CHEST);
        if (!isUsableElytra(stack)) return false;
        player.startGliding();
        return true;
    }

    public static double[] directionSpeedKey(double speed) {
        if (mc.player == null) return new double[]{0, 0};
        float forward = (mc.options.forwardKey.isPressed() ? 1 : 0) + (mc.options.backKey.isPressed() ? -1 : 0);
        float side = (mc.options.leftKey.isPressed() ? 1 : 0) + (mc.options.rightKey.isPressed() ? -1 : 0);
        float yaw = mc.player.getYaw();
        if (forward != 0.0f) {
            if (side > 0.0f) yaw += forward > 0.0f ? -45 : 45;
            else if (side < 0.0f) yaw += forward > 0.0f ? 45 : -45;
            side = 0.0f;
            forward = forward > 0.0f ? 1.0f : -1.0f;
        }
        double sin = Math.sin(Math.toRadians(yaw + 90.0f));
        double cos = Math.cos(Math.toRadians(yaw + 90.0f));
        return new double[]{forward * speed * cos + side * speed * sin, forward * speed * sin - side * speed * cos};
    }

    @EventHandler
    public void onPlayerMove(MoveEvent event) {
        if (mc.player == null || mc.world == null) return;
        if (!mc.player.getEquippedStack(EquipmentSlot.CHEST).isOf(Items.ELYTRA) || !mc.player.isGliding()) return;
        ChunkPos chunk = mc.player.getChunkPos();
        if (autoStop.get() && !mc.world.getChunkManager().isChunkLoaded(chunk.x, chunk.z)) {
            event.setX(0);
            event.setY(0);
            event.setZ(0);
        }
    }

    @EventHandler
    public void onMove(TravelEvent event) {
        if (mc.player == null || mc.world == null || !hasElytra || !mc.player.isGliding() || event.isPost()) return;
        Vec3d lookVec = getRotationVec(1.0f);
        double lookDist = Math.sqrt(lookVec.x * lookVec.x + lookVec.z * lookVec.z);
        double motionDist = Math.sqrt(getX() * getX() + getZ() * getZ());

        if (mc.options.sneakKey.isPressed()) setY(-downSpeed.get());
        else if (!mc.options.jumpKey.isPressed()) setY(0.0D);

        if (mc.options.jumpKey.isPressed()) {
            if (motionDist > 0) {
                double rawUpSpeed = motionDist * 0.01325D;
                setY(getY() + rawUpSpeed * 3.2D);
                setX(getX() - lookVec.x * rawUpSpeed / lookDist);
                setZ(getZ() - lookVec.z * rawUpSpeed / lookDist);
            } else {
                double[] direction = directionSpeedKey(currentFlightSpeed());
                setX(direction[0]);
                setZ(direction[1]);
            }
        }

        if (lookDist > 0.0D) {
            setX(getX() + (lookVec.x / lookDist * motionDist - getX()) * 0.1D);
            setZ(getZ() + (lookVec.z / lookDist * motionDist - getZ()) * 0.1D);
        }
        if (!mc.options.jumpKey.isPressed()) {
            double[] direction = directionSpeedKey(currentFlightSpeed());
            setX(direction[0]);
            setZ(direction[1]);
        }
        setY(getY() * 0.9900000095367432D);
        setX(getX() * 0.9800000190734863D);
        setZ(getZ() * 0.9900000095367432D);
        event.cancel();
        mc.player.move(MovementType.SELF, mc.player.getVelocity());
    }

    private double currentFlightSpeed() {
        return speedRamp.speed(speedAcceleration.get(), speed.get(), speedIncreasePerSecond.get(), maxSpeed.get());
    }
    private void onInitialSpeedChanged(double value) {
        if (maxSpeed != null && maxSpeed.get() < value) maxSpeed.set(value);
        speedRamp.reset();
    }
    private void onMaxSpeedChanged(double value) {
        if (normalizingMaxSpeed || value >= speed.get()) return;
        normalizingMaxSpeed = true;
        maxSpeed.set(speed.get());
        normalizingMaxSpeed = false;
    }
    private double getX() { return mc.player.getVelocity().x; }
    private double getY() { return mc.player.getVelocity().y; }
    private double getZ() { return mc.player.getVelocity().z; }
    private void setX(double value) { Vec3d v = mc.player.getVelocity(); mc.player.setVelocity(new Vec3d(value, v.y, v.z)); }
    private void setY(double value) { Vec3d v = mc.player.getVelocity(); mc.player.setVelocity(new Vec3d(v.x, value, v.z)); }
    private void setZ(double value) { Vec3d v = mc.player.getVelocity(); mc.player.setVelocity(new Vec3d(v.x, v.y, value)); }
    private static int remainingDurability(ItemStack stack) { return stack.getMaxDamage() - stack.getDamage(); }
    private static boolean isUsableElytra(ItemStack stack) { return stack.isOf(Items.ELYTRA) && stack.getDamage() < stack.getMaxDamage() - 1; }

    @Override
    public String getInfoString() {
        if (!elytraReplace.get() || mc.player == null) return null;
        ItemStack equipped = mc.player.getEquippedStack(EquipmentSlot.CHEST);
        return equipped.isOf(Items.ELYTRA) ? Integer.toString(remainingDurability(equipped)) : null;
    }
}
