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
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import org.wwss.addon.wwssAddon;

/**
 * w_burrow_test: in-game test module for the burrow1~6 parameter presets
 * from src/test (BurrowPresetModelTest). Pick a preset, toggle once, it
 * runs a single burrow attempt with that preset's parameters and disables
 * itself. Placement reuses w_Burrow's packet-place logic via
 * {@link BurrowPackets}; this module has no Fake Move / Smart, so burrow6
 * (Fake Move and Smart off) is equivalent to burrow1 here except it also
 * documents that difference.
 *
 * <p>Presets:
 * <ul>
 *   <li>burrow1: TrollHack lagback y+2.34 + packet-place.</li>
 *   <li>burrow2: TrollHack lagback lowered to y+1.9 + packet-place.</li>
 *   <li>burrow3: Glide lagback sequence + packet-place.</li>
 *   <li>burrow4: TrollHack, then intercept outgoing movement packets for
 *       3 ticks after the server correction (PlayerPositionLook) arrives,
 *       so client physics cannot push the player out of the block.
 *       Times out after 20 ticks without a correction.</li>
 *   <li>burrow5: TrollHack, then client setPosition puts the player into
 *       the feet block one tick later.</li>
 *   <li>burrow6: TrollHack with Fake Move / Smart off (not present in
 *       this module).</li>
 * </ul>
 */
public class w_BurrowTest extends Module {
    public enum Preset {
        burrow1,
        burrow2,
        burrow3,
        burrow4,
        burrow5,
        burrow6
    }

    private static final double CORNER_OFFSET = 0.3;
    private static final int MAX_BLOCKS = 4;
    private static final int INTERCEPT_TICKS = 3;
    private static final int CORRECTION_TIMEOUT_TICKS = 20;

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Preset> preset = sgGeneral.add(new EnumSetting.Builder<Preset>()
        .name("Preset")
        .description("Parameter preset to test: burrow1 TrollHack y+2.34, burrow2 TrollHack y+1.9, burrow3 Glide, burrow4 TrollHack + intercept movement packets 3 ticks after correction, burrow5 TrollHack + client setPosition into the block, burrow6 TrollHack with Fake Move/Smart off.（要測試的參數組：burrow1 原版 Troll、burrow2 降低 lagback、burrow3 Glide、burrow4 校正後攔截移動包 3 tick、burrow5 client setPosition 進方塊、burrow6 關 Fake Move/Smart）")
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

    public w_BurrowTest() {
        super(wwssAddon.CATEGORY, "w_burrow_test", "Test module for the burrow1~6 parameter presets from src/test, toggle once per attempt.（測試用模塊，burrow1~6 參數組，選好 preset 後 toggle 一次執行）");
    }

    @Override
    public void onActivate() {
        done = false;
        waitCorrectionTicks = 0;
        interceptTicks = 0;
        setPosTicks = 0;
    }

    @Override
    public void onDeactivate() {
        // Always release packet interception when the module goes off.
        waitCorrectionTicks = 0;
        interceptTicks = 0;
        setPosTicks = 0;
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

        // Jump packets: raise the server-side position so placement at
        // the feet passes the server canBuild entity-overlap check.
        BurrowPackets.sendPos(mc, x, y + 0.4199999868869781, z);
        BurrowPackets.sendPos(mc, x, y + 0.7531999805212017, z);
        BurrowPackets.sendPos(mc, x, y + 0.9999957640154541, z);
        BurrowPackets.sendPos(mc, x, y + 1.1661092609382138, z);

        BurrowPackets.sendLookDown(mc);

        List<BlockPos> targets = new ArrayList<>();
        targets.add(feet);
        targets.add(floored(x + CORNER_OFFSET, y + 0.5, z + CORNER_OFFSET));
        targets.add(floored(x - CORNER_OFFSET, y + 0.5, z + CORNER_OFFSET));
        targets.add(floored(x + CORNER_OFFSET, y + 0.5, z - CORNER_OFFSET));
        targets.add(floored(x - CORNER_OFFSET, y + 0.5, z - CORNER_OFFSET));

        int placed = 0;
        List<BlockPos> seen = new ArrayList<>();
        for (BlockPos pos : targets) {
            if (placed >= MAX_BLOCKS || seen.contains(pos)) continue;
            seen.add(pos);
            if (!canPlace(pos)) continue;
            BurrowPackets.place(mc, pos, block, true, false);
            placed++;
        }

        switch (preset.get()) {
            case burrow1, burrow4, burrow5, burrow6 ->
                BurrowPackets.sendPos(mc, x, y + 2.3400880035762786, z);
            case burrow2 ->
                BurrowPackets.sendPos(mc, x, y + 1.9, z);
            case burrow3 -> {
                BurrowPackets.sendPos(mc, x, y + 1.1001, z);
                BurrowPackets.sendPos(mc, x, y + 1.0605, z);
                BurrowPackets.sendPos(mc, x, y + 1.0802, z);
                BurrowPackets.sendPos(mc, x, y + 1.1127, z);
            }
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

    @EventHandler
    private void onPacketReceive(PacketEvent.Receive event) {
        if (waitCorrectionTicks <= 0) return;
        if (!(event.packet instanceof PlayerPositionLookS2CPacket)) return;
        // Server correction arrived: hold outgoing movement packets for
        // a few ticks so client physics does not push us out of the
        // block before the server position settles. The teleport
        // confirm packet is not a PlayerMove packet, so the correction
        // handshake itself is unaffected.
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
