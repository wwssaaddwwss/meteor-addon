package org.wwss.addon.modules;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.friends.Friends;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.Blocks;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.wwss.addon.api.CevCrystalLogic;
import org.wwss.addon.api.MeteorCevCrystalLogic;
import org.wwss.addon.wwssAddon;

/**
 * w_CevBreaker (w_CevBreaker, "自動炸頭"), ported to Meteor from AlienClient's
 * w_CevBreaker (dev.luminous.mod.modules.impl.combat.w_CevBreaker,
 * NyaNRC4/AlienClient1.21.11).
 *
 * <p>Finds the closest enemy, places an obsidian base next to (Bevel) or
 * above (Top) their head, puts an end crystal on it, mines the base with
 * w_PacketMine+ and detonates the crystal once the base is gone.
 *
 * <p>All crystal-related steps go through the {@link CevCrystalLogic} API.
 * The {@code CrystalLogic} setting selects the implementation:
 * {@code Meteor} (default) uses {@link MeteorCevCrystalLogic}, built on
 * Meteor's own API; {@code Custom} uses the implementation registered via
 * {@link #registerCustomCrystalLogic(CevCrystalLogic)}. If {@code Custom}
 * is selected but nothing was registered, the module does nothing. Custom
 * implementations are called as-is, without exception handling.
 *
 * <p>Differences from the Alien original: Alien's PacketMine had a crystal
 * mode that placed and broke the crystal; w_PacketMine+ does not, so the
 * crystal steps live in the crystal logic here. Alien's InventorySwap
 * required the inventory screen to be open; here it means obsidian and
 * crystals may be taken from the main inventory instead of only the hotbar.
 * w_PacketMine+ is enabled automatically when this module is turned on.
 */
public class w_CevBreaker extends Module {
    public enum CrystalLogicMode {
        Meteor,
        Custom
    }

    private static final CevCrystalLogic METEOR_LOGIC = new MeteorCevCrystalLogic();
    private static CevCrystalLogic customLogic;

    /**
     * Registers a custom crystal logic implementation for w_CevBreaker.
     * It is used when the module's {@code CrystalLogic} setting is set to
     * {@code Custom}. Call this during your addon's initialization:
     *
     * <pre>{@code
     * w_CevBreaker.registerCustomCrystalLogic(new MyCrystalLogic());
     * }</pre>
     */
    public static void registerCustomCrystalLogic(CevCrystalLogic logic) {
        customLogic = logic;
    }

    public static CevCrystalLogic getCustomCrystalLogic() {
        return customLogic;
    }

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<CrystalLogicMode> crystalLogic = sgGeneral.add(new EnumSetting.Builder<CrystalLogicMode>()
        .name("CrystalLogic")
        .description("Crystal logic implementation. Meteor uses Meteor's own API; Custom uses the logic registered via w_CevBreaker.registerCustomCrystalLogic().（水晶邏輯實作，Meteor 用 Meteor 自帶 API、Custom 用註冊的自訂邏輯）")
        .defaultValue(CrystalLogicMode.Meteor)
        .build());

    private final Setting<Double> targetRange = sgGeneral.add(new DoubleSetting.Builder()
        .name("TargetRange")
        .description("Range to search for a target.（搜尋目標的範圍）")
        .defaultValue(5).min(0).max(8).sliderMin(0).sliderMax(8)
        .build());

    private final Setting<Double> breakRange = sgGeneral.add(new DoubleSetting.Builder()
        .name("BreakRange")
        .description("Range to place and mine the obsidian base.（放置與挖掘黑曜石底座的範圍）")
        .defaultValue(5).min(0).max(8).sliderMin(0).sliderMax(8)
        .build());

    private final Setting<Integer> delay = sgGeneral.add(new IntSetting.Builder()
        .name("Delay")
        .description("Delay in milliseconds between placing blocks.（放置方塊之間的延遲毫秒數）")
        .defaultValue(100).min(0).max(500).sliderMin(0).sliderMax(500)
        .build());

    private final Setting<Boolean> rotate = sgGeneral.add(new BoolSetting.Builder()
        .name("Rotate")
        .description("Rotate towards the position while placing and detonating.（放置與引爆時轉向該位置）")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> ground = sgGeneral.add(new BoolSetting.Builder()
        .name("Ground")
        .description("Only work while on the ground.（只在地面上時運作）")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> inventorySwap = sgGeneral.add(new BoolSetting.Builder()
        .name("InventorySwap")
        .description("Take obsidian and crystals from the main inventory instead of only the hotbar.（從主背包拿黑曜石與水晶，不只快捷欄）")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> top = sgGeneral.add(new BoolSetting.Builder()
        .name("Top")
        .description("Place the base directly above the target's head.（底座放在目標頭部正上方）")
        .defaultValue(false)
        .build());

    private final Setting<Boolean> bevel = sgGeneral.add(new BoolSetting.Builder()
        .name("Bevel")
        .description("Place the base next to the target's head.（底座放在目標頭部旁邊）")
        .defaultValue(true)
        .build());

    private PlayerEntity target;
    private long lastPlaceTime;

    public w_CevBreaker() {
        super(wwssAddon.CATEGORY, "w_CevBreaker", "Places obsidian and a crystal above the target, mines the obsidian and detonates the crystal.（自動炸頭，在敵人頭上放黑曜石與水晶，挖掉黑曜石後引爆）");
    }

    @Override
    public void onActivate() {
        target = null;
        ensurePacketMine();
    }

    @Override
    public void onDeactivate() {
        target = null;
    }

    @Override
    public String getInfoString() {
        return target != null ? target.getName().getString() : null;
    }

    private CevCrystalLogic logic() {
        return crystalLogic.get() == CrystalLogicMode.Custom ? customLogic : METEOR_LOGIC;
    }

    private void ensurePacketMine() {
        w_PacketMinePlus packetMine = Modules.get().get(w_PacketMinePlus.class);
        if (packetMine != null && !packetMine.isActive()) packetMine.toggle();
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null) return;
        if (ground.get() && !mc.player.isOnGround()) return;

        CevCrystalLogic logic = logic();
        if (logic == null) return;

        target = getClosestEnemy();
        if (target == null) return;

        ensurePacketMine();
        if (w_PacketMinePlus.INSTANCE == null) return;

        BlockPos targetPos = target.getBlockPos();
        for (Direction facing : Direction.values()) {
            if (facing == Direction.DOWN) continue;
            if (facing == Direction.UP) {
                if (!top.get()) continue;
            } else if (!bevel.get()) continue;

            BlockPos basePos = targetPos.up(1).offset(facing);
            BlockPos crystalPos = basePos.up();
            if (crystalPos.toCenterPos().distanceTo(mc.player.getEntityPos()) > breakRange.get()) continue;

            EndCrystalEntity crystal = logic.findCrystal(crystalPos);
            boolean baseIsObsidian = mc.world.getBlockState(basePos).isOf(Blocks.OBSIDIAN);
            boolean baseIsAir = mc.world.isAir(basePos);

            if (crystal != null) {
                if (baseIsAir) {
                    // Base mined away: detonate the floating crystal.
                    logic.detonate(crystal, rotate.get());
                    lastPlaceTime = System.currentTimeMillis();
                    return;
                }
                if (baseIsObsidian) {
                    w_PacketMinePlus.INSTANCE.mine(basePos);
                    return;
                }
                continue;
            }

            if (baseIsAir) {
                // The crystal spot above the future base must be free.
                if (!mc.world.isAir(crystalPos)) continue;
                if (!BlockUtils.canPlace(basePos)) continue;
                if (System.currentTimeMillis() - lastPlaceTime < delay.get()) return;
                if (logic.placeBase(basePos, inventorySwap.get(), rotate.get())) {
                    lastPlaceTime = System.currentTimeMillis();
                    return;
                }
                continue;
            }

            if (baseIsObsidian) {
                if (logic.canPlaceCrystal(crystalPos)) {
                    if (System.currentTimeMillis() - lastPlaceTime < delay.get()) return;
                    if (logic.placeCrystal(basePos, inventorySwap.get(), rotate.get())) {
                        lastPlaceTime = System.currentTimeMillis();
                        return;
                    }
                }
                w_PacketMinePlus.INSTANCE.mine(basePos);
                return;
            }
        }
    }

    private PlayerEntity getClosestEnemy() {
        PlayerEntity closest = null;
        double closestDistance = targetRange.get();

        for (PlayerEntity player : mc.world.getPlayers()) {
            if (player == mc.player || !player.isAlive() || player.isSpectator()) continue;
            if (Friends.get().isFriend(player)) continue;

            double distance = mc.player.distanceTo(player);
            if (distance < closestDistance) {
                closestDistance = distance;
                closest = player;
            }
        }
        return closest;
    }
}
