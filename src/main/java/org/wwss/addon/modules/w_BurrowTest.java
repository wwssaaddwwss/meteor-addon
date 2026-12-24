package org.wwss.addon.modules;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.Direction;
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
 * <p>The selffill preset instead recreates the GGBOY SelfFill
 * design (static deobfuscation of GGBOY 0.3.5, design reference
 * only, no code copied): a single-tick fake-jump burrow with
 * JumpMode Packet/None/Bypass/Normal, a Burrow toggle separating
 * placing from embedding, ObsidianOnly, StrictDirection and
 * Rotate, hotbar-only blocks and chat feedback on failure. Its
 * lagback offsets are Alien-family values (y+1.9, Bypass y+2.34)
 * inferred as plausible constants, NOT recovered GGBOY values;
 * the Bypass sequence (Full packets carrying rotation) is likewise
 * an inference from the constant pool. Expected to fail on
 * 2b2t.xin like the earlier fake-jump presets burrow1~6, which is
 * the point of the comparison.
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
        micro3PacketOnly,
        selffill
    }

    /** GGBOY SelfFill JumpMode, recreated for comparison. */
    public enum JumpMode {
        Packet,
        None,
        Bypass,
        Normal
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

    private final Setting<JumpMode> jumpMode = sgGeneral.add(new EnumSetting.Builder<JumpMode>()
        .name("Jump Mode")
        .description("SelfFill preset only: fake-jump mode. Packet sends position packets up then a lagback packet, None places without jumping, Bypass uses Full packets carrying rotation with a larger lagback (inferred sequence), Normal moves the client position up with setPosition.（僅 selffill preset：假跳模式。Packet 送位置封包上移後再送 lagback 拉回封包、None 不跳直接放、Bypass 用帶旋轉的 Full 封包加較大 lagback（推斷序列）、Normal 用 setPosition 移動客戶端位置）")
        .defaultValue(JumpMode.Packet)
        .build());

    private final Setting<Boolean> burrow = sgGeneral.add(new BoolSetting.Builder()
        .name("Burrow")
        .description("SelfFill preset only: teleports you inside of the block that was placed; off places the block only.（僅 selffill preset：把你傳送進放下的方塊裡；關閉時只放方塊不埋）")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> obsidianOnly = sgGeneral.add(new BoolSetting.Builder()
        .name("Obsidian Only")
        .description("SelfFill preset only: only places using obsidian; off also allows crying obsidian and ender chest fallback.（僅 selffill preset：只用黑曜石放置；關閉時允許哭泣黑曜石與終界箱備援）")
        .defaultValue(false)
        .build());

    private final Setting<Boolean> strictDirection = sgGeneral.add(new BoolSetting.Builder()
        .name("Strict Direction")
        .description("SelfFill preset only: only places using directions that face you.（僅 selffill preset：只用面向自己的放置面）")
        .defaultValue(false)
        .build());

    private final Setting<Boolean> rotate = sgGeneral.add(new BoolSetting.Builder()
        .name("Rotate")
        .description("SelfFill preset only: rotate when placing (look-down packet before placing).（僅 selffill preset：放置時旋轉，先送低頭封包）")
        .defaultValue(true)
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
            "Test presets for burrow variants, runs once then auto-disables: VoxelAlign micro-embedding (micro1~3) and a GGBOY SelfFill-style fake-jump burrow (selffill).（測試用 burrow preset，執行一次後自動關閉：VoxelAlign 微嵌入 micro1~3 與 GGBOY SelfFill 式假跳 burrow selffill）");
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
        if (preset.get() == Preset.selffill) {
            runSelfFill();
            toggle();
            return;
        }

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

    // ---- GGBOY SelfFill recreation (design reference from static
    // deobfuscation; lagback offsets are Alien-family inferences,
    // not recovered GGBOY constants) ----

    private static final double FAKE_JUMP_HEIGHT = 1.166;
    private static final double LAGBACK_OFFSET = 1.9;
    private static final double BYPASS_LAGBACK_OFFSET = 2.34;

    private void runSelfFill() {
        if (!mc.player.isOnGround()) {
            warning("You are in the air.");
            return;
        }

        // Hotbar only, like SelfFill: no inventory swap.
        FindItemResult result = obsidianOnly.get()
            ? BurrowPackets.findItem(mc, Items.OBSIDIAN, false)
            : BurrowPackets.findBlock(mc, true, false);
        if (!result.found()) {
            warning("No valid blocks in hotbar.");
            return;
        }

        double x = mc.player.getX();
        double y = mc.player.getY();
        double z = mc.player.getZ();
        BlockPos pos = mc.player.getBlockPos();
        float yaw = mc.player.getYaw();
        float pitch = mc.player.getPitch();

        switch (jumpMode.get()) {
            case Packet -> {
                BurrowPackets.sendPos(mc, x, y + FAKE_JUMP_HEIGHT, z);
                placeSelfFill(pos, result);
                if (burrow.get()) BurrowPackets.sendPos(mc, x, y + LAGBACK_OFFSET, z);
            }
            case None -> {
                placeSelfFill(pos, result);
                if (burrow.get()) BurrowPackets.sendPos(mc, x, y + LAGBACK_OFFSET, z);
            }
            case Bypass -> {
                // Inferred: Full packets carrying the real rotation,
                // larger lagback offset (Alien TrollHack value).
                sendFull(x, y + FAKE_JUMP_HEIGHT, z, yaw, pitch);
                placeSelfFill(pos, result);
                if (burrow.get()) sendFull(x, y + BYPASS_LAGBACK_OFFSET, z, yaw, pitch);
            }
            case Normal -> {
                // Inferred: client-side setPosition up, place, back.
                mc.player.setPosition(x, y + FAKE_JUMP_HEIGHT, z);
                BurrowPackets.sendPos(mc, x, y + FAKE_JUMP_HEIGHT, z);
                placeSelfFill(pos, result);
                mc.player.setPosition(x, y, z);
                if (burrow.get()) BurrowPackets.sendPos(mc, x, y + LAGBACK_OFFSET, z);
            }
        }
    }

    private void sendFull(double x, double y, double z, float yaw, float pitch) {
        if (mc.player.networkHandler == null) return;
        mc.player.networkHandler.sendPacket(
            new PlayerMoveC2SPacket.Full(x, y, z, yaw, pitch, false, false));
    }

    private void placeSelfFill(BlockPos pos, FindItemResult result) {
        if (rotate.get()) BurrowPackets.sendLookDown(mc);

        if (!strictDirection.get()) {
            BurrowPackets.place(mc, pos, result, true, false);
            return;
        }

        // StrictDirection: only a placement face whose normal points
        // toward the player.
        Direction side = BlockUtils.getPlaceSide(pos);
        if (side == null) {
            warning("No valid placement direction.");
            return;
        }
        Vec3d hit = new Vec3d(
            pos.getX() + 0.5 + side.getOffsetX() * 0.5,
            pos.getY() + 0.5 + side.getOffsetY() * 0.5,
            pos.getZ() + 0.5 + side.getOffsetZ() * 0.5);
        Direction face = side.getOpposite();
        Vec3d toPlayer = mc.player.getEyePos().subtract(hit);
        double dot = face.getOffsetX() * toPlayer.x
            + face.getOffsetY() * toPlayer.y
            + face.getOffsetZ() * toPlayer.z;
        if (dot <= 0) {
            warning("No placement direction faces you.");
            return;
        }

        BlockHitResult hitResult = new BlockHitResult(hit, face, pos.offset(side), false);
        if (result.isOffhand()) {
            BurrowPackets.interact(mc, Hand.OFF_HAND, hitResult, true);
            mc.player.swingHand(Hand.OFF_HAND);
        } else {
            InvUtils.swap(result.slot(), true);
            BurrowPackets.interact(mc, Hand.MAIN_HAND, hitResult, true);
            InvUtils.swapBack();
            mc.player.swingHand(Hand.MAIN_HAND);
        }
    }
}
