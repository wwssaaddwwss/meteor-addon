package org.wwss.addon.modules;

import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.friends.Friends;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.HandSwingC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.wwss.addon.mixin.PlayerInteractEntityAccessor;
import org.wwss.addon.wwssAddon;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.IntPredicate;

/**
 * w_MaceKill, passive mace smash helper merged from Trouser-Streak's
 * MaceKill (etianl/Trouser-Streak, packet skeleton, offset and totem
 * bypass) and DIH's MaceKill (ahigherdesire/dih-client, protection rules).
 *
 * <p>Passive: the player swings the mace themselves; the module only
 * intercepts their own attack packet and, just before it goes out, tells
 * the server the player went up and came back down, so the hit lands as a
 * smash carrying that fall. By default it never attacks on its own and
 * never swaps weapons (see AutoStrike below). A few rotation packets first raise the server's movement
 * allowance (100 square blocks per move packet that tick, five counted at
 * most), which caps a vanilla fake fall at 22 blocks; heights above that
 * only work on Paper/Spigot. A smash resets the attacker's fall, but one
 * the server turns down leaves it to be taken on landing, hence the DIH
 * protections: skip hurt/blocking targets, ceiling clearance check and
 * the spam-packets default of 3 (at 4, a normal move already sent that
 * tick makes six counted packets and the server turns the lift down).
 *
 * <p>Differences from the originals: fall-height above 22 keeps Trouser's
 * Paper behaviour (no allowance cap, spam packets are the user's
 * responsibility), while 22 and below is capped by DIH's allowance formula
 * and ceiling check; skip-blocking defaults to true (Trouser's value, to
 * avoid taking the fall after a shield block) instead of DIH's false; the
 * already-smashing check uses fall distance against the 1.5 block smash
 * threshold instead of MaceItem.canSmashAttack; Trouser's offset validity
 * cache and entity-collision scan are simplified to a hazard-block and
 * space-empty check; the Meteor move-packet tag is not set. AutoStrike
 * (off by default) additionally attacks targets that come in range and
 * can swap to a hotbar mace and back, selected-slot packets only, never
 * moving the player.
 */
public class w_MaceKill extends Module {
    /** Square blocks of movement the server allows per move packet in one of its ticks (DIH). */
    private static final double MOVE_ALLOWANCE = 100.0;
    /** Move packets per server tick that count toward the allowance (DIH). */
    private static final int COUNTED_PACKETS = 5;
    /** Smash threshold is a fall of 1.5 blocks; below ceil(1.5) + 1 = 3 a fake fall is no smash (DIH). */
    private static final int MIN_HEIGHT = 3;
    private static final double SMASH_FALL_THRESHOLD = 1.5;

    public enum Targets { Players, PlayersHostile, AllLiving }
    public enum Prefer { Density, Breach, WindBurst }

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgTargets = settings.createGroup("Targets");
    private final SettingGroup sgTotemBypass = settings.createGroup("Totem Bypass");
    private final SettingGroup sgAutoStrike = settings.createGroup("AutoStrike");

    // General
    private final Setting<Integer> fallHeight = sgGeneral.add(new IntSetting.Builder()
        .name("fall-height")
        .description("Simulated fall distance; above 22 only works on Paper/Spigot, vanilla caps at 22.（模擬下落距離，超過 22 僅 Paper/Spigot 有效，原版上限 22）")
        .defaultValue(22)
        .min(3)
        .max(169)
        .sliderRange(3, 169)
        .build());
    private final Setting<Integer> minHeight = sgGeneral.add(new IntSetting.Builder()
        .name("min-height")
        .description("Swing normally if the ceiling leaves less room than this.（淨空不足此高度時正常揮擊，不偽造下落）")
        .defaultValue(3)
        .min(3)
        .max(22)
        .sliderRange(3, 22)
        .build());
    private final Setting<Integer> spamPackets = sgGeneral.add(new IntSetting.Builder()
        .name("spam-packets")
        .description("Rotation packets sent first to raise the server movement allowance; 4 can exceed it and get the lift refused.（先送的旋轉包數，用來墊高伺服器移動額度；設 4 可能超額被拒）")
        .defaultValue(3)
        .min(0)
        .max(4)
        .sliderRange(0, 4)
        .build());
    private final Setting<Boolean> onlyOnGround = sgGeneral.add(new BoolSetting.Builder()
        .name("only-on-ground")
        .description("Only fake the fall for hits made standing on the ground.（只在地面時偽造下落）")
        .defaultValue(false)
        .build());
    private final Setting<Boolean> swingArm = sgGeneral.add(new BoolSetting.Builder()
        .name("swing-arm")
        .description("Swing arm on attack.（攻擊時揮手）")
        .defaultValue(true)
        .build());
    private final Setting<Boolean> useOffset = sgGeneral.add(new BoolSetting.Builder()
        .name("use-offset")
        .description("Offset position after the fake fall to avoid fall damage.（偽造下落後偏移位置，防摔傷）")
        .defaultValue(true)
        .build());
    private final Setting<Double> horizontalOffset = sgGeneral.add(new DoubleSetting.Builder()
        .name("horizontal-offset")
        .description("Horizontal offset after the fake fall.（偽造下落後的水平偏移）")
        .defaultValue(0.05)
        .min(0.0)
        .sliderRange(0.0, 0.99)
        .visible(useOffset::get)
        .build());
    private final Setting<Double> yOffset = sgGeneral.add(new DoubleSetting.Builder()
        .name("y-offset")
        .description("Vertical offset after the fake fall.（偽造下落後的垂直偏移）")
        .defaultValue(0.01)
        .min(0.0)
        .sliderRange(0.0, 0.99)
        .visible(useOffset::get)
        .build());

    // Targets
    private final Setting<Targets> targets = sgTargets.add(new EnumSetting.Builder<Targets>()
        .name("targets")
        .description("Which targets get smash hits; others get a normal swing.（哪些目標吃砸擊，其他正常揮擊）")
        .defaultValue(Targets.AllLiving)
        .build());
    private final Setting<Boolean> skipHurt = sgTargets.add(new BoolSetting.Builder()
        .name("skip-hurt")
        .description("Swing normally at a target still recovering from a hit; a refused smash would leave you the fall.（對受傷恢復中的目標正常揮擊，避免砸擊被拒後自己吃摔傷）")
        .defaultValue(true)
        .build());
    private final Setting<Boolean> skipBlocking = sgTargets.add(new BoolSetting.Builder()
        .name("skip-blocking")
        .description("Swing normally at a blocking target; default on to avoid taking the fall after a shield block.（對舉盾目標正常揮擊；預設開，防盾擋後摔傷）")
        .defaultValue(true)
        .build());
    private final Setting<Boolean> ignoreFriends = sgTargets.add(new BoolSetting.Builder()
        .name("ignore-friends")
        .description("AutoStrike does not target Meteor friends.（AutoStrike 不瞄準 Meteor 好友）")
        .defaultValue(true)
        .build());

    // Totem Bypass
    private final Setting<Boolean> bypassTotems = sgTotemBypass.add(new BoolSetting.Builder()
        .name("bypass-totems")
        .description("Multi-hit with increasing fall height to bypass totems, Paper only.（連打遞增下落高度破圖騰，僅 Paper 有效）")
        .defaultValue(false)
        .build());
    private final Setting<Integer> attacks = sgTotemBypass.add(new IntSetting.Builder()
        .name("attacks")
        .description("Number of attacks.（攻擊次數）")
        .defaultValue(3)
        .min(0)
        .max(3)
        .sliderRange(0, 3)
        .visible(bypassTotems::get)
        .build());
    private final Setting<Integer> heightIncrease = sgTotemBypass.add(new IntSetting.Builder()
        .name("height-increase")
        .description("Extra fall height per follow-up hit; each hit must deal more damage than the last to beat invulnerability frames.（每次後續攻擊增加的下落高度，每擊傷害須遞增才能穿無敵幀）")
        .defaultValue(9)
        .min(1)
        .max(100)
        .sliderRange(1, 100)
        .visible(bypassTotems::get)
        .build());

    // AutoStrike
    private final Setting<Boolean> autoStrike = sgAutoStrike.add(new BoolSetting.Builder()
        .name("auto-strike")
        .description("Automatically strike targets that come in range, without moving you.（目標接近時自動打擊，不移動玩家）")
        .defaultValue(false)
        .build());
    private final Setting<Double> autoStrikeRange = sgAutoStrike.add(new DoubleSetting.Builder()
        .name("auto-strike-range")
        .description("Range at which AutoStrike attacks.（AutoStrike 觸發距離）")
        .defaultValue(3.0)
        .min(0.0)
        .sliderRange(0.0, 6.0)
        .visible(autoStrike::get)
        .build());
    private final Setting<Integer> autoStrikeDelay = sgAutoStrike.add(new IntSetting.Builder()
        .name("auto-strike-delay")
        .description("Minimum ticks between AutoStrike hits; attack cooldown is also respected.（AutoStrike 兩次打擊的最小間隔 tick，同時尊重攻擊冷卻）")
        .defaultValue(10)
        .min(0)
        .max(40)
        .sliderRange(0, 40)
        .visible(autoStrike::get)
        .build());
    private final Setting<Boolean> faceTarget = sgAutoStrike.add(new BoolSetting.Builder()
        .name("face-target")
        .description("Turn toward the AutoStrike target before hitting; head only, no movement.（打擊前輔助轉向，只轉頭不移動）")
        .defaultValue(true)
        .visible(autoStrike::get)
        .build());
    private final Setting<Boolean> swapToMace = sgAutoStrike.add(new BoolSetting.Builder()
        .name("swap-to-mace")
        .description("Swap to a mace in the hotbar before striking if not holding one; selected slot only, no movement.（未手持重錘時從快捷欄切換，只切欄位不移動）")
        .defaultValue(true)
        .visible(autoStrike::get)
        .build());
    private final Setting<Prefer> prefer = sgAutoStrike.add(new EnumSetting.Builder<Prefer>()
        .name("prefer")
        .description("Preferred mace enchantment when swapping.（切換重錘時優先的附魔）")
        .defaultValue(Prefer.Density)
        .visible(() -> autoStrike.get() && swapToMace.get())
        .build());
    private final Setting<Boolean> swapBack = sgAutoStrike.add(new BoolSetting.Builder()
        .name("swap-back")
        .description("Swap back to the previous slot after striking.（打擊後切回原欄位）")
        .defaultValue(true)
        .visible(() -> autoStrike.get() && swapToMace.get())
        .build());
    private final Setting<Integer> swapBackDelay = sgAutoStrike.add(new IntSetting.Builder()
        .name("swap-back-delay")
        .description("Ticks before swapping back.（切回延遲 tick）")
        .defaultValue(2)
        .min(0)
        .max(20)
        .sliderRange(0, 20)
        .visible(() -> autoStrike.get() && swapToMace.get() && swapBack.get())
        .build());

    private boolean sendingAttacks = false;
    private int strikeCooldown = 0;
    private int swapBackTimer = -1;
    private int swappedFromSlot = -1;
    private int swappedToSlot = -1;

    public w_MaceKill() {
        super(wwssAddon.CATEGORY, "w_MaceKill", "Passive mace smash helper: fakes a fall before your own mace hit.（被動重錘砸擊輔助，在你自己揮錘前偽造下落，不自動攻擊）");
    }

    @EventHandler
    private void onSendPacket(PacketEvent.Send event) {
        if (sendingAttacks) return;
        if (mc.player == null || mc.world == null || mc.getNetworkHandler() == null) return;
        if (!(event.packet instanceof PlayerInteractEntityC2SPacket packet)) return;
        if (!isAttack(packet)) return;
        if (mc.player.getMainHandStack().getItem() != Items.MACE) return;
        // Already falling far enough for a real smash: leave the hit alone.
        if (mc.player.fallDistance > SMASH_FALL_THRESHOLD) return;
        if (mc.player.hasVehicle() || mc.player.isGliding() || mc.player.getAbilities().flying || mc.player.isSpectator()) return;
        if (onlyOnGround.get() && !mc.player.isOnGround()) return;

        Entity entity = mc.world.getEntityById(((PlayerInteractEntityAccessor) packet).getEntityId());
        if (!(entity instanceof LivingEntity target) || !target.isAlive()) return;
        if (!isTarget(target)) return;
        if (skipHurt.get() && target.hurtTime > 0) return;
        if (skipBlocking.get() && target.isBlocking()) return;
        // Trouser protection: never fake a fall into a target that cannot take the hit.
        if (target.isInvulnerable()) return;
        if (target instanceof PlayerEntity player && player.getAbilities().creativeMode) return;

        int attackCount = bypassTotems.get() ? attacks.get() : 1;
        if (attackCount <= 0) return;

        int base = fallHeight.get();
        int needed = base + (attackCount - 1) * heightIncrease.get();
        Box box = mc.player.getBoundingBox();
        int clearCap = clearHeight(needed, up -> mc.world.isSpaceEmpty(mc.player, box.offset(0.0, up, 0.0)));
        // Vanilla path (22 and below) is capped by the movement allowance; above 22 is Paper territory.
        int firstHeight = base <= 22
            ? Math.min(Math.min(base, allowedHeight(spamPackets.get())), clearCap)
            : Math.min(base, clearCap);
        if (firstHeight < Math.max(MIN_HEIGHT, minHeight.get())) return;

        event.cancel();

        Vec3d home = new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ());
        float yaw = mc.player.getYaw();
        float pitch = mc.player.getPitch();
        boolean sneaking = ((PlayerInteractEntityAccessor) packet).isPlayerSneaking();

        sendingAttacks = true;
        try {
            for (int i = 0; i < spamPackets.get(); i++) {
                mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(yaw, pitch, false, mc.player.horizontalCollision));
            }

            for (int i = 0; i < attackCount; i++) {
                int height = Math.min(firstHeight + i * heightIncrease.get(), Math.max(clearCap, firstHeight));
                sendMove(home.add(0.0, height, 0.0), yaw, pitch);
                sendMove(home, yaw, pitch);

                if (swingArm.get()) {
                    mc.getNetworkHandler().sendPacket(new HandSwingC2SPacket(Hand.MAIN_HAND));
                    mc.player.swingHand(Hand.MAIN_HAND);
                }
                mc.getNetworkHandler().sendPacket(PlayerInteractEntityC2SPacket.attack(target, sneaking));
            }

            if (useOffset.get()) {
                Vec3d offsetHome = getOffset(home);
                if (!offsetHome.equals(home)) {
                    sendMove(offsetHome, yaw, pitch);
                    mc.player.setPosition(offsetHome.x, offsetHome.y, offsetHome.z);
                }
            }
        } finally {
            sendingAttacks = false;
        }
    }

    @Override
    public void onDeactivate() {
        doSwapBack();
        strikeCooldown = 0;
    }

    /**
     * AutoStrike: attack a target that comes in range, through the same
     * fake-fall processing as a manual swing. Never moves the player;
     * swapping to a hotbar mace only sends selected-slot packets.
     */
    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null) return;

        if (swapBackTimer > 0) {
            swapBackTimer--;
            if (swapBackTimer == 0) doSwapBack();
        }
        if (strikeCooldown > 0) strikeCooldown--;

        if (!autoStrike.get() || mc.currentScreen != null) return;
        if (strikeCooldown > 0 || mc.player.getAttackCooldownProgress(0.0f) < 1.0f) return;
        if (mc.player.hasVehicle() || mc.player.isGliding() || mc.player.getAbilities().flying || mc.player.isSpectator()) return;
        if (mc.player.isUsingItem()) return;
        if (onlyOnGround.get() && !mc.player.isOnGround()) return;

        LivingEntity target = pickAutoStrikeTarget();
        if (target == null) return;

        if (mc.player.getMainHandStack().getItem() != Items.MACE) {
            if (!swapToMace.get()) return;
            int slot = findMaceSlot();
            if (slot < 0) return;
            swappedFromSlot = mc.player.getInventory().getSelectedSlot();
            swappedToSlot = slot;
            InvUtils.swap(slot, false);
            swapBackTimer = swapBack.get() ? Math.max(1, swapBackDelay.get()) : -1;
        }

        if (faceTarget.get()) rotateToTarget(target);
        // Goes through onSendPacket above, so the fake fall is applied the same way.
        mc.getNetworkHandler().sendPacket(PlayerInteractEntityC2SPacket.attack(target, mc.player.isSneaking()));
        mc.player.resetTicksSinceLastAttack();
        strikeCooldown = autoStrikeDelay.get();
    }

    private void doSwapBack() {
        if (swappedFromSlot < 0) return;
        // Only swap back if the player is still on the slot we swapped to.
        if (mc.player != null && mc.player.getInventory().getSelectedSlot() == swappedToSlot) {
            InvUtils.swap(swappedFromSlot, false);
        }
        swappedFromSlot = -1;
        swappedToSlot = -1;
        swapBackTimer = -1;
    }

    private LivingEntity pickAutoStrikeTarget() {
        double rangeSq = autoStrikeRange.get() * autoStrikeRange.get();
        LivingEntity best = null;
        double bestDistSq = Double.MAX_VALUE;
        for (Entity entity : mc.world.getEntities()) {
            if (!(entity instanceof LivingEntity living) || !living.isAlive() || living == mc.player) continue;
            if (!isTarget(living)) continue;
            if (ignoreFriends.get() && living instanceof PlayerEntity player && Friends.get().isFriend(player)) continue;
            if (skipHurt.get() && living.hurtTime > 0) continue;
            if (skipBlocking.get() && living.isBlocking()) continue;
            if (living.isInvulnerable()) continue;
            if (living instanceof PlayerEntity player && player.getAbilities().creativeMode) continue;
            double distSq = mc.player.squaredDistanceTo(living);
            if (distSq > rangeSq || distSq >= bestDistSq) continue;
            best = living;
            bestDistSq = distSq;
        }
        return best;
    }

    /** Best hotbar mace slot by preferred enchantment level, or -1 if the hotbar has no mace. */
    private int findMaceSlot() {
        String wanted = switch (prefer.get()) {
            case Density -> "density";
            case Breach -> "breach";
            case WindBurst -> "wind_burst";
        };
        int bestSlot = -1;
        int bestScore = -1;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (!stack.isOf(Items.MACE)) continue;
            int score = 0;
            for (var entry : stack.getEnchantments().getEnchantmentEntries()) {
                String path = entry.getKey().getKey().map(key -> key.getValue().getPath()).orElse("");
                if (path.equals(wanted)) score += entry.getIntValue() * 100;
                score += entry.getIntValue();
            }
            if (score > bestScore) {
                bestScore = score;
                bestSlot = i;
            }
        }
        return bestSlot;
    }

    private void rotateToTarget(LivingEntity entity) {
        Vec3d eyePos = mc.player.getEyePos();
        Vec3d center = entity.getBoundingBox().getCenter();
        Vec3d toTarget = center.subtract(eyePos).normalize();
        float yaw = (float) (Math.toDegrees(Math.atan2(toTarget.z, toTarget.x)) - 90.0);
        float pitch = (float) -Math.toDegrees(Math.asin(toTarget.y));
        mc.player.setYaw(yaw);
        mc.player.setHeadYaw(yaw);
        mc.player.setPitch(pitch);
    }

    /** InteractType is private in Yarn; ask the packet through its Handler instead. */
    private static boolean isAttack(PlayerInteractEntityC2SPacket packet) {
        boolean[] attack = {false};
        packet.handle(new PlayerInteractEntityC2SPacket.Handler() {
            @Override
            public void interact(Hand hand) {
            }

            @Override
            public void interactAt(Hand hand, Vec3d pos) {
            }

            @Override
            public void attack() {
                attack[0] = true;
            }
        });
        return attack[0];
    }

    private boolean isTarget(LivingEntity entity) {
        return switch (targets.get()) {
            case Players -> entity instanceof PlayerEntity;
            case PlayersHostile -> entity instanceof PlayerEntity || entity instanceof HostileEntity;
            case AllLiving -> true;
        };
    }

    /** The highest fall the server lets one move cover after {@code spam} other move packets in the same tick (DIH). */
    private static int allowedHeight(int spam) {
        int counted = Math.max(1, Math.min(COUNTED_PACKETS, spam + 1));
        return (int) Math.floor(Math.sqrt(MOVE_ALLOWANCE * counted));
    }

    /** Highest whole blocks, up to {@code max}, the player can be lifted with every height on the way clear (DIH). */
    private static int clearHeight(int max, IntPredicate clear) {
        int height = 0;
        while (height < max && clear.test(height + 1)) height++;
        return height;
    }

    private void sendMove(Vec3d pos, float yaw, float pitch) {
        mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.Full(
            pos.x, pos.y, pos.z, yaw, pitch, false, mc.player.horizontalCollision));
    }

    /** A nearby offset position that is not inside a block or a hazard, shuffled like Trouser's. */
    private Vec3d getOffset(Vec3d base) {
        double dx = horizontalOffset.get();
        double dy = yOffset.get();

        List<Vec3d> offsets = new ArrayList<>(List.of(
            base.add(dx, dy, 0),
            base.add(-dx, dy, 0),
            base.add(0, dy, dx),
            base.add(0, dy, -dx),
            base.add(dx, dy, dx),
            base.add(-dx, dy, -dx),
            base.add(-dx, dy, dx),
            base.add(dx, dy, -dx)
        ));
        Collections.shuffle(offsets);

        for (Vec3d pos : offsets) {
            if (!invalid(pos)) return pos;
        }

        Vec3d noHorizontal = base.add(0, dy, 0);
        if (!invalid(noHorizontal)) return noHorizontal;

        return base;
    }

    private boolean invalid(Vec3d pos) {
        if (mc.world == null) return true;

        int flooredX = MathHelper.floor(pos.x);
        int flooredY = MathHelper.floor(pos.y);
        int flooredZ = MathHelper.floor(pos.z);
        for (int x = -1; x <= 1; x++) {
            for (int y = -1; y <= 1; y++) {
                for (int z = -1; z <= 1; z++) {
                    BlockState state = mc.world.getBlockState(new BlockPos(flooredX + x, flooredY + y, flooredZ + z));
                    if (state.isOf(Blocks.LAVA) || state.isOf(Blocks.FIRE) || state.isOf(Blocks.SOUL_FIRE)
                        || state.isOf(Blocks.MAGMA_BLOCK) || state.isOf(Blocks.CAMPFIRE)
                        || state.isOf(Blocks.SWEET_BERRY_BUSH) || state.isOf(Blocks.POWDER_SNOW)) {
                        return true;
                    }
                }
            }
        }

        Box box = mc.player.getBoundingBox().offset(pos.subtract(mc.player.getX(), mc.player.getY(), mc.player.getZ()));
        return !mc.world.isSpaceEmpty(mc.player, box);
    }
}
