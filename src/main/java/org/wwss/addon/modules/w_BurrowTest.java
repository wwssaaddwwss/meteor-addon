package org.wwss.addon.modules;

import java.util.ArrayList;
import java.util.List;

import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ExperienceOrbEntity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.projectile.ArrowEntity;
import net.minecraft.entity.projectile.thrown.ExperienceBottleEntity;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.CloseHandledScreenC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.wwss.addon.wwssAddon;

/**
 * w_burrow_test: in-game test module for burrow parameter presets.
 * Pick a preset, toggle once, it runs a single burrow attempt with that
 * preset's parameters and disables itself. Placement reuses w_Burrow's
 * packet-place logic via {@link BurrowPackets}; this module has no
 * Fake Move / Smart, so burrow6 (Fake Move and Smart off) is equivalent
 * to burrow1 here except it also documents that difference.
 *
 * <p>burrow1~6 all failed on 2b2t.xin with "block placed, player
 * standing on top": xin accepts the same-tick burst as a legal jump
 * and never setbacks the player into the block, while the old queued
 * placement (block appearing one tick after the lagback) did trigger
 * a correction. burrow7~12 each change exactly one variable against
 * the burrow1 baseline (TrollHack lagback y+2.34 + packet-place):
 * <ul>
 *   <li>burrow1: TrollHack lagback y+2.34 + packet-place.</li>
 *   <li>burrow2: TrollHack lagback lowered to y+1.9 + packet-place.</li>
 *   <li>burrow3: Glide lagback sequence + packet-place.</li>
 *   <li>burrow4: TrollHack, then intercept outgoing movement packets
 *       for 3 ticks after the server correction arrives. Times out
 *       after 20 ticks without a correction.</li>
 *   <li>burrow5: TrollHack, then client setPosition puts the player
 *       into the feet block one tick later.</li>
 *   <li>burrow6: TrollHack with Fake Move / Smart off (not present
 *       in this module).</li>
 *   <li>burrow7: placement delayed 1 tick (jump packets + lagback
 *       first, packet-place next tick).</li>
 *   <li>burrow8: Alien full sequence replica (single inventorySwap
 *       clickSlot SWAP, swing before interact, look packet with
 *       onGround=true, swap back + CloseHandledScreen packet, only
 *       then lagback).</li>
 *   <li>burrow9: lagback delayed 1 tick (placement same tick,
 *       y+2.34 next tick).</li>
 *   <li>burrow10: second lagback y+2.34 one tick after placement
 *       (two lagbacks, one tick apart).</li>
 *   <li>burrow11: center on the block first, place only the feet
 *       block, otherwise burrow1.</li>
 *   <li>burrow12: real jump, packet-place at apex, lagback y+12
 *       (Meteor style). Verified stable on 2b2t.xin.</li>
 *   <li>burrow13/14: burrow12 + fall velocity.y=-1.0 / -2.5.
 *       Both verified stable on xin.</li>
 *   <li>burrow16~18: burrow14 base (real jump, apex place, fall
 *       velocity.y=-2.5) with a horizontal lagback instead of
 *       y+12, direction relative to player yaw: burrow16 forward
 *       12, burrow17 diagonal forward-right 8.5/8.5 (total ~12),
 *       burrow18 forward 3. There is no burrow15.</li>
 * </ul>
 */
public class w_BurrowTest extends Module {
    public enum Preset {
        burrow1,
        burrow2,
        burrow3,
        burrow4,
        burrow5,
        burrow6,
        burrow7,
        burrow8,
        burrow9,
        burrow10,
        burrow11,
        burrow12,
        burrow13,
        burrow14,
        burrow16,
        burrow17,
        burrow18
    }

    /** Pending multi-tick step for burrow7/9/10/12. */
    private enum Phase {
        NONE,
        PLACE_NEXT_TICK,
        LAGBACK_NEXT_TICK,
        WAIT_APEX
    }

    private static final double CORNER_OFFSET = 0.3;
    private static final int MAX_BLOCKS = 4;
    private static final int INTERCEPT_TICKS = 3;
    private static final int CORRECTION_TIMEOUT_TICKS = 20;
    private static final int PHASE_TIMEOUT_TICKS = 40;
    private static final double TROLL_LAGBACK = 2.3400880035762786;
    private static final double APEX_TRIGGER_HEIGHT = 1.12;

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Preset> preset = sgGeneral.add(new EnumSetting.Builder<Preset>()
        .name("Preset")
        .description("Parameter preset to test, one variable changed per preset against burrow1: burrow1 TrollHack y+2.34, burrow2 TrollHack y+1.9, burrow3 Glide, burrow4 intercept movement packets 3 ticks after correction, burrow5 client setPosition into the block, burrow6 Fake Move/Smart off, burrow7 placement delayed 1 tick, burrow8 Alien full sequence, burrow9 lagback delayed 1 tick, burrow10 second lagback next tick, burrow11 center + feet block only, burrow12 real jump + apex place + lagback y+12, burrow13 burrow12 + fall velocity.y=-1.0, burrow14 burrow12 + fall velocity.y=-2.5, burrow16 burrow14 + horizontal lagback forward 12 (y unchanged), burrow17 burrow14 + diagonal lagback forward-right 8.5/8.5, burrow18 burrow14 + horizontal lagback forward 3; no burrow15.（要測試的參數組，每組只改一個變因：burrow1 原版 Troll、burrow2 降低 lagback、burrow3 Glide、burrow4 校正後攔截移動包、burrow5 setPosition 進方塊、burrow6 關 Fake Move/Smart、burrow7 放置延遲 1 tick、burrow8 Alien 完整序列、burrow9 lagback 延遲 1 tick、burrow10 下一 tick 第二個 lagback、burrow11 置中只放腳下一顆、burrow12 真實跳躍 apex 放置 lagback y+12、burrow13 同 12 加下墜 velocity.y=-1.0、burrow14 同 12 加下墜 velocity.y=-2.5、burrow16 同 14 改橫向拉回前方 12（y 不變）、burrow17 同 14 改斜向拉回右前方 8.5/8.5、burrow18 同 14 改橫向拉回前方 3；無 burrow15）")
        .defaultValue(Preset.burrow1)
        .build());

    private final Setting<Boolean> enderChest = sgGeneral.add(new BoolSetting.Builder()
        .name("Ender Chest")
        .description("Use an ender chest if no obsidian is found.（找不到黑曜石時改用終界箱）")
        .defaultValue(true)
        .build());

    private boolean done;
    private int waitCorrectionTicks;
    private int interceptTicks;
    private int setPosTicks;
    private double setPosX;
    private double setPosY;
    private double setPosZ;

    private Phase phase = Phase.NONE;
    private int phaseTicks;
    private double baseX;
    private double baseY;
    private double baseZ;
    private BlockPos baseFeet;
    private FindItemResult baseBlock;
    private double apexFallVelocity;
    private double apexLagbackX;
    private double apexLagbackY;
    private double apexLagbackZ;

    public w_BurrowTest() {
        super(wwssAddon.CATEGORY, "w_burrow_test", "Test module for burrow1~14 and burrow16~18 parameter presets (no burrow15), one variable per preset, toggle once per attempt.（測試用模塊，burrow1~14 與 burrow16~18 參數組（無 burrow15），每組只改一個變因，選好 preset 後 toggle 一次執行）");
    }

    @Override
    public void onActivate() {
        done = false;
        waitCorrectionTicks = 0;
        interceptTicks = 0;
        setPosTicks = 0;
        phase = Phase.NONE;
        phaseTicks = 0;
        baseBlock = null;
    }

    @Override
    public void onDeactivate() {
        // Always release packet interception and pending phases.
        waitCorrectionTicks = 0;
        interceptTicks = 0;
        setPosTicks = 0;
        phase = Phase.NONE;
        phaseTicks = 0;
        baseBlock = null;
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.player == null || mc.world == null) return;

        if (interceptTicks > 0) {
            interceptTicks--;
            if (interceptTicks == 0) toggle();
            return;
        }

        if (waitCorrectionTicks > 0) {
            waitCorrectionTicks--;
            if (waitCorrectionTicks == 0) toggle();
            return;
        }

        if (setPosTicks > 0) {
            setPosTicks--;
            if (setPosTicks == 0) {
                mc.player.setPosition(setPosX, setPosY, setPosZ);
                mc.player.setVelocity(0.0, 0.0, 0.0);
                toggle();
            }
            return;
        }

        if (phase != Phase.NONE) {
            tickPhase();
            return;
        }

        if (done) return;
        if (!mc.player.isOnGround()) return;
        if (mc.world.getBlockState(mc.player.getBlockPos()).isOf(Blocks.COBWEB)) return;

        FindItemResult block = BurrowPackets.findBlock(mc, enderChest.get(), true);
        if (!block.found()) {
            warning("No obsidian or ender chest found.");
            toggle();
            return;
        }

        done = true;
        double x = mc.player.getX();
        double y = mc.player.getY();
        double z = mc.player.getZ();
        BlockPos feet = mc.player.getBlockPos();

        switch (preset.get()) {
            case burrow7 -> {
                // Jump + lagback first, placement next tick: reproduces
                // the old queued-placement timing that did trigger a
                // correction on xin.
                jumpPackets(x, y, z);
                BurrowPackets.sendLookDown(mc);
                BurrowPackets.sendPos(mc, x, y + TROLL_LAGBACK, z);
                startPhase(Phase.PLACE_NEXT_TICK, x, y, z, feet, block);
            }
            case burrow8 -> {
                alienSequence(x, y, z, feet);
                toggle();
            }
            case burrow9 -> {
                jumpPackets(x, y, z);
                BurrowPackets.sendLookDown(mc);
                placeTargets(x, y, z, feet, block, false);
                startPhase(Phase.LAGBACK_NEXT_TICK, x, y, z, feet, block);
            }
            case burrow10 -> {
                jumpPackets(x, y, z);
                BurrowPackets.sendLookDown(mc);
                placeTargets(x, y, z, feet, block, false);
                BurrowPackets.sendPos(mc, x, y + TROLL_LAGBACK, z);
                startPhase(Phase.LAGBACK_NEXT_TICK, x, y, z, feet, block);
            }
            case burrow11 -> {
                double cx = feet.getX() + 0.5;
                double cz = feet.getZ() + 0.5;
                mc.player.setPosition(cx, y, cz);
                mc.player.setVelocity(0.0, mc.player.getVelocity().y, 0.0);
                jumpPackets(cx, y, cz);
                BurrowPackets.sendLookDown(mc);
                placeTargets(cx, y, cz, feet, block, true);
                BurrowPackets.sendPos(mc, cx, y + TROLL_LAGBACK, cz);
                toggle();
            }
            case burrow12, burrow13, burrow14, burrow16, burrow17, burrow18 -> {
                baseX = x;
                baseY = y;
                baseZ = z;
                baseFeet = feet;
                baseBlock = block;
                // burrow13/14: burrow12 plus a fast fall after the
                // apex placement + lagback.
                apexFallVelocity = switch (preset.get()) {
                    case burrow13 -> -1.0;
                    case burrow14, burrow16, burrow17, burrow18 -> -2.5;
                    default -> 0.0;
                };
                // Lagback offset from the base position. burrow12~14
                // pull straight up y+12; burrow16~18 pull horizontally
                // relative to the player's yaw (forward = -sin/cos,
                // right = forward rotated -90 degrees), y unchanged.
                double yawRad = Math.toRadians(mc.player.getYaw());
                double fwdX = -Math.sin(yawRad);
                double fwdZ = Math.cos(yawRad);
                double rightX = -fwdZ;
                double rightZ = fwdX;
                switch (preset.get()) {
                    case burrow16 -> {
                        apexLagbackX = fwdX * 12.0;
                        apexLagbackY = 0.0;
                        apexLagbackZ = fwdZ * 12.0;
                    }
                    case burrow17 -> {
                        apexLagbackX = (fwdX + rightX) * 8.5;
                        apexLagbackY = 0.0;
                        apexLagbackZ = (fwdZ + rightZ) * 8.5;
                    }
                    case burrow18 -> {
                        apexLagbackX = fwdX * 3.0;
                        apexLagbackY = 0.0;
                        apexLagbackZ = fwdZ * 3.0;
                    }
                    default -> {
                        apexLagbackX = 0.0;
                        apexLagbackY = 12.0;
                        apexLagbackZ = 0.0;
                    }
                }
                phase = Phase.WAIT_APEX;
                phaseTicks = PHASE_TIMEOUT_TICKS;
                mc.player.jump();
            }
            default -> {
                // burrow1~6: same-tick burst.
                jumpPackets(x, y, z);
                BurrowPackets.sendLookDown(mc);
                placeTargets(x, y, z, feet, block, false);

                switch (preset.get()) {
                    case burrow2 -> BurrowPackets.sendPos(mc, x, y + 1.9, z);
                    case burrow3 -> {
                        BurrowPackets.sendPos(mc, x, y + 1.1001, z);
                        BurrowPackets.sendPos(mc, x, y + 1.0605, z);
                        BurrowPackets.sendPos(mc, x, y + 1.0802, z);
                        BurrowPackets.sendPos(mc, x, y + 1.1127, z);
                    }
                    default -> BurrowPackets.sendPos(mc, x, y + TROLL_LAGBACK, z);
                }

                switch (preset.get()) {
                    case burrow4 -> waitCorrectionTicks = CORRECTION_TIMEOUT_TICKS;
                    case burrow5 -> {
                        setPosX = x;
                        setPosY = feet.getY();
                        setPosZ = z;
                        setPosTicks = 1;
                    }
                    default -> toggle();
                }
            }
        }
    }

    private void startPhase(Phase next, double x, double y, double z, BlockPos feet, FindItemResult block) {
        phase = next;
        phaseTicks = PHASE_TIMEOUT_TICKS;
        baseX = x;
        baseY = y;
        baseZ = z;
        baseFeet = feet;
        baseBlock = block;
    }

    private void tickPhase() {
        if (--phaseTicks <= 0) {
            // Never get stuck in a pending phase.
            toggle();
            return;
        }

        switch (phase) {
            case PLACE_NEXT_TICK -> {
                phase = Phase.NONE;
                placeTargets(baseX, baseY, baseZ, baseFeet, baseBlock, false);
                toggle();
            }
            case LAGBACK_NEXT_TICK -> {
                phase = Phase.NONE;
                BurrowPackets.sendPos(mc, baseX, baseY + TROLL_LAGBACK, baseZ);
                toggle();
            }
            case WAIT_APEX -> {
                boolean atApex = mc.player.getY() >= baseY + APEX_TRIGGER_HEIGHT
                    || (mc.player.getVelocity().y < 0 && mc.player.getY() > baseY + 1.0);
                if (!atApex) return;
                phase = Phase.NONE;
                BurrowPackets.sendLookDown(mc);
                placeTargets(baseX, baseY, baseZ, baseFeet, baseBlock, false);
                BurrowPackets.sendPos(mc, baseX + apexLagbackX, baseY + apexLagbackY, baseZ + apexLagbackZ);
                if (apexFallVelocity != 0.0) {
                    mc.player.setVelocity(mc.player.getVelocity().x, apexFallVelocity, mc.player.getVelocity().z);
                }
                toggle();
            }
            default -> toggle();
        }
    }

    /**
     * burrow8: Alien's exact packet order. One inventorySwap
     * (clickSlot SWAP) before placing, swing before each interact,
     * look packet with onGround=true, swap back plus a
     * CloseHandledScreen packet, and only then the lagback.
     */
    private void alienSequence(double x, double y, double z, BlockPos feet) {
        int invSlot = findBlockSlot();
        if (invSlot == -1) {
            warning("No obsidian or ender chest found.");
            return;
        }
        int selected = mc.player.getInventory().getSelectedSlot();
        boolean swapped = invSlot != selected;

        jumpPackets(x, y, z);
        if (swapped) inventorySwap(invSlot, selected);
        // Alien snapAt sends LookAndOnGround with the player's real
        // onGround flag (true here), unlike our sendLookDown (false).
        mc.player.networkHandler.sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(
            mc.player.getYaw(), 90.0f, true, false));

        List<BlockPos> targets = targetList(x, y, z, feet, false);
        int placed = 0;
        List<BlockPos> seen = new ArrayList<>();
        for (BlockPos pos : targets) {
            if (placed >= MAX_BLOCKS || seen.contains(pos)) continue;
            seen.add(pos);
            if (!canPlace(pos)) continue;
            placeAlien(pos);
            placed++;
        }

        if (swapped) inventorySwap(invSlot, selected);
        mc.player.networkHandler.sendPacket(
            new CloseHandledScreenC2SPacket(mc.player.currentScreenHandler.syncId));
        BurrowPackets.sendPos(mc, x, y + TROLL_LAGBACK, z);
    }

    /** Alien clickBlock: swing first, then the interact packet. */
    private void placeAlien(BlockPos pos) {
        Direction side = BlockUtils.getPlaceSide(pos);
        if (side == null) return;
        BlockPos neighbour = pos.offset(side);
        Vec3d hit = new Vec3d(
            pos.getX() + 0.5 + side.getOffsetX() * 0.5,
            pos.getY() + 0.5 + side.getOffsetY() * 0.5,
            pos.getZ() + 0.5 + side.getOffsetZ() * 0.5
        );
        BlockHitResult hitResult = new BlockHitResult(hit, side.getOpposite(), neighbour, false);
        mc.player.swingHand(Hand.MAIN_HAND);
        BurrowPackets.interact(mc, Hand.MAIN_HAND, hitResult, true);
    }

    /** Inventory index (0-35) of the burrow block, or -1. */
    private int findBlockSlot() {
        Item[] items = enderChest.get()
            ? new Item[]{Items.CRYING_OBSIDIAN, Items.OBSIDIAN, Items.ENDER_CHEST}
            : new Item[]{Items.CRYING_OBSIDIAN, Items.OBSIDIAN};
        for (Item item : items) {
            for (int i = 0; i <= 35; i++) {
                if (mc.player.getInventory().getStack(i).isOf(item)) return i;
            }
        }
        return -1;
    }

    /** Alien inventorySwap: one clickSlot SWAP with the selected slot. */
    private void inventorySwap(int invSlot, int selected) {
        int screenSlot = invSlot < 9 ? invSlot + 36 : invSlot;
        mc.interactionManager.clickSlot(
            mc.player.currentScreenHandler.syncId, screenSlot, selected,
            SlotActionType.SWAP, mc.player);
        mc.player.getInventory().updateItems();
    }

    private void jumpPackets(double x, double y, double z) {
        // Raise the server-side position so placement at the feet
        // passes the server canBuild entity-overlap check.
        BurrowPackets.sendPos(mc, x, y + 0.4199999868869781, z);
        BurrowPackets.sendPos(mc, x, y + 0.7531999805212017, z);
        BurrowPackets.sendPos(mc, x, y + 0.9999957640154541, z);
        BurrowPackets.sendPos(mc, x, y + 1.1661092609382138, z);
    }

    private List<BlockPos> targetList(double x, double y, double z, BlockPos feet, boolean feetOnly) {
        List<BlockPos> targets = new ArrayList<>();
        targets.add(feet);
        if (!feetOnly) {
            targets.add(floored(x + CORNER_OFFSET, y + 0.5, z + CORNER_OFFSET));
            targets.add(floored(x - CORNER_OFFSET, y + 0.5, z + CORNER_OFFSET));
            targets.add(floored(x + CORNER_OFFSET, y + 0.5, z - CORNER_OFFSET));
            targets.add(floored(x - CORNER_OFFSET, y + 0.5, z - CORNER_OFFSET));
        }
        return targets;
    }

    private void placeTargets(double x, double y, double z, BlockPos feet, FindItemResult block, boolean feetOnly) {
        int placed = 0;
        List<BlockPos> seen = new ArrayList<>();
        for (BlockPos pos : targetList(x, y, z, feet, feetOnly)) {
            if (placed >= MAX_BLOCKS || seen.contains(pos)) continue;
            seen.add(pos);
            if (!canPlace(pos)) continue;
            BurrowPackets.place(mc, pos, block, true, false);
            placed++;
        }
    }

    @EventHandler
    private void onPacketReceive(PacketEvent.Receive event) {
        if (waitCorrectionTicks <= 0) return;
        if (!(event.packet instanceof PlayerPositionLookS2CPacket)) return;
        // Server correction arrived: hold outgoing movement packets
        // for a few ticks so client physics does not push us out of
        // the block before the server position settles. The teleport
        // confirm packet is not a PlayerMove packet, so the
        // correction handshake itself is unaffected.
        waitCorrectionTicks = 0;
        interceptTicks = INTERCEPT_TICKS;
    }

    @EventHandler
    private void onPacketSend(PacketEvent.Send event) {
        if (interceptTicks <= 0) return;
        if (event.packet instanceof PlayerMoveC2SPacket) event.cancel();
    }

    private boolean canPlace(BlockPos pos) {
        if (!mc.world.getBlockState(pos).isReplaceable()) return false;
        if (BlockUtils.getPlaceSide(pos) == null) return false;
        for (Entity entity : mc.world.getOtherEntities(mc.player, new Box(pos))) {
            if (!entity.isAlive()) continue;
            if (entity instanceof ItemEntity || entity instanceof ExperienceOrbEntity
                || entity instanceof ExperienceBottleEntity || entity instanceof ArrowEntity
                || entity instanceof EndCrystalEntity) continue;
            return false;
        }
        return true;
    }

    private static BlockPos floored(double x, double y, double z) {
        return new BlockPos(MathHelper.floor(x), MathHelper.floor(y), MathHelper.floor(z));
    }
}
