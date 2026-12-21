package org.wwss.addon.modules;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.item.Items;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.wwss.addon.wwssAddon;

/**
 * w_burrow_test: single-shot test presets for the VoxelAlign
 * micro-embedding hypothesis (Mojang's 1e-7 tolerance in VoxelShape
 * collision, per Ryan100c's Bilibili video BV1YCScziEyM). An entity
 * embedded at most 1e-7 into a non-full block's surface is not
 * blocked by that block, because cut lines closer than 1e-7 merge
 * during the VoxelShape join; full blocks use plain AABB collision
 * and have no such entry point.
 *
 * <p>All presets share the verified RealJump skeleton from
 * {@link w_Burrow} (real jump, packet-place at the apex) and differ
 * in exactly one variable, the landing alignment:
 * <ul>
 *   <li>micro1EnderChest: place an ender chest (14/16 = 0.875 high,
 *       non-full), then set the client position to
 *       feetY + 0.875 - 5e-8 just before landing and let gravity
 *       take over. Expected if the hypothesis holds on the server:
 *       the player sinks into the ender chest and stands back on
 *       the ground inside it.</li>
 *   <li>micro2Obsidian: control group, same alignment against a
 *       full obsidian block (feetY + 1.0 - 5e-8). Expected to fail:
 *       the player lands and stands on top, isolating the
 *       non-full-block condition.</li>
 *   <li>micro3PacketOnly: same ender chest and target y as micro1,
 *       but only a position packet is sent and the client position
 *       is untouched, isolating whether the server accepts the
 *       micro-embedded position on its own (the client lands on
 *       top; any correction behaviour differs from micro1).</li>
 * </ul>
 *
 * <p>Stand at the block centre before enabling: the ender chest
 * collision box is inset 1/16 on every side, and the alignment
 * only adjusts y. Runs once per enable, then auto-disables; a
 * timeout guarantees it can never stick.
 */
public class w_BurrowTest extends Module {
    public enum Preset {
        micro1EnderChest,
        micro2Obsidian,
        micro3PacketOnly
    }

    private static final int TIMEOUT_TICKS = 60;
    private static final double APEX_HEIGHT = 1.12;
    // Half the 1e-7 tolerance: safely inside the merge range, still
    // far above double precision noise at these coordinates.
    private static final double EMBED_DEPTH = 5.0e-8;
    private static final double ENDER_CHEST_TOP = 0.875;
    private static final double FULL_BLOCK_TOP = 1.0;

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Preset> preset = sgGeneral.add(new EnumSetting.Builder<Preset>()
        .name("Preset")
        .description("Micro-embedding (VoxelAlign) test preset, runs once then auto-disables; stand at the block centre first. micro1EnderChest aligns the client y to ender chest top minus 5e-8 before landing, micro2Obsidian is the full-block control, micro3PacketOnly sends only the aligned position packet without moving the client.（微嵌入 VoxelAlign 測試 preset，執行一次後自動關閉，請先站在方塊中心。micro1EnderChest 落地前把客戶端 y 精確對齊到終界箱頂面下 5e-8、micro2Obsidian 是完整方塊對照組、micro3PacketOnly 只送對齊後的位置封包不動客戶端）")
        .defaultValue(Preset.micro1EnderChest)
        .build());

    private enum Phase { START, JUMPING, FALLING, DONE }

    private Phase phase = Phase.DONE;
    private int ticks;
    private double baseX;
    private double baseY;
    private double baseZ;
    private double targetY;
    private BlockPos feet;
    private FindItemResult block;

    public w_BurrowTest() {
        super(wwssAddon.CATEGORY, "w_burrow_test",
            "Test presets for VoxelAlign micro-embedding burrow: precise y alignment into an ender chest top (1e-7 VoxelShape tolerance), runs once then auto-disables.（測試用：VoxelAlign 微嵌入 burrow preset，精確 y 對齊沉入終界箱頂面，執行一次後自動關閉）");
    }

    @Override
    public void onActivate() {
        phase = Phase.START;
        ticks = 0;
    }

    @Override
    public void onDeactivate() {
        phase = Phase.DONE;
        feet = null;
        block = null;
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null) return;
        if (++ticks > TIMEOUT_TICKS) {
            toggle();
            return;
        }

        switch (phase) {
            case START -> start();
            case JUMPING -> tickJumping();
            case FALLING -> tickFalling();
            case DONE -> toggle();
        }
    }

    private void start() {
        if (!mc.player.isOnGround()) {
            warning("Stand on the ground at the block centre first.");
            toggle();
            return;
        }

        boolean obsidian = preset.get() == Preset.micro2Obsidian;
        block = BurrowPackets.findItem(mc, obsidian ? Items.OBSIDIAN : Items.ENDER_CHEST, true);
        if (!block.found()) {
            warning(obsidian ? "No obsidian found." : "No ender chest found.");
            toggle();
            return;
        }

        baseX = mc.player.getX();
        baseY = mc.player.getY();
        baseZ = mc.player.getZ();
        feet = mc.player.getBlockPos();
        targetY = feet.getY() + (obsidian ? FULL_BLOCK_TOP : ENDER_CHEST_TOP) - EMBED_DEPTH;

        mc.player.jump();
        phase = Phase.JUMPING;
    }

    private void tickJumping() {
        boolean atApex = mc.player.getY() >= baseY + APEX_HEIGHT
            || (mc.player.getVelocity().y < 0 && mc.player.getY() > baseY + 1.0);
        if (!atApex) return;

        BurrowPackets.sendLookDown(mc);
        BurrowPackets.place(mc, feet, block, true, false);
        phase = Phase.FALLING;
    }

    private void tickFalling() {
        if (mc.player.isOnGround()) {
            // Landed (on top, or back on the ground inside the block
            // if the sink worked): either way the test is over.
            toggle();
            return;
        }

        // Align in the last tick before contact. TickEvent.Pre runs
        // before this tick's movement, so predict the y after one
        // gravity step ((vy - 0.08) * 0.98, vanilla player physics):
        // if that step would reach or pass the target, snap to the
        // exact embedded y now. Aligning after contact is useless -
        // vanilla collision would already have stopped the player
        // flush on the top surface with zero embedding depth.
        double vy = mc.player.getVelocity().y;
        double predictedY = mc.player.getY() + (vy - 0.08) * 0.98;
        if (vy >= 0 || predictedY > targetY) return;

        if (preset.get() == Preset.micro3PacketOnly) {
            BurrowPackets.sendPos(mc, baseX, targetY, baseZ);
        } else {
            Vec3d velocity = mc.player.getVelocity();
            mc.player.setPosition(baseX, targetY, baseZ);
            mc.player.setVelocity(velocity);
            BurrowPackets.sendPos(mc, baseX, targetY, baseZ);
        }
        phase = Phase.DONE;
    }
}
