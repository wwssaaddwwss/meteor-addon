package org.wwss.addon.api;

import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.util.math.BlockPos;
import org.wwss.addon.modules.w_CevBreaker;

/**
 * Crystal logic API for {@link w_CevBreaker} (w_CevBreaker).
 *
 * <p>Every crystal-related step of the module goes through this interface:
 * checking whether a crystal can be placed, placing the obsidian base,
 * placing the crystal, finding the placed crystal and detonating it.
 * The module itself only handles target selection, candidate positions,
 * timing and mining the base through w_PacketMine+.
 *
 * <p>The built-in implementation is {@link MeteorCevCrystalLogic}, selected
 * by default through the module's {@code CrystalLogic} setting. To use your
 * own logic, implement this interface, register it and switch the setting
 * to {@code Custom}:
 *
 * <pre>{@code
 * public class MyCrystalLogic implements CevCrystalLogic {
 *     // implement all methods
 * }
 *
 * // during your addon's onInitialize()
 * w_CevBreaker.registerCustomCrystalLogic(new MyCrystalLogic());
 * }</pre>
 *
 * <p>Custom implementations are called as-is: exceptions they throw are not
 * caught by w_CevBreaker. If {@code Custom} is selected but no custom logic
 * has been registered, the module does nothing.
 */
public interface CevCrystalLogic {
    /**
     * Whether an end crystal can be placed at {@code crystalPos}
     * (the position the crystal entity would occupy, above the base).
     */
    boolean canPlaceCrystal(BlockPos crystalPos);

    /**
     * Places the obsidian base at {@code basePos}.
     *
     * @param inventorySwap whether the obsidian may be taken from the main
     *                      inventory instead of only the hotbar
     * @param rotate        whether to rotate towards the position while placing
     * @return true if a placement was attempted
     */
    boolean placeBase(BlockPos basePos, boolean inventorySwap, boolean rotate);

    /**
     * Places an end crystal on top of the base at {@code basePos}.
     *
     * @param inventorySwap whether the crystal may be taken from the main
     *                      inventory instead of only the hotbar
     * @param rotate        whether to rotate towards the position while placing
     * @return true if a placement was attempted
     */
    boolean placeCrystal(BlockPos basePos, boolean inventorySwap, boolean rotate);

    /**
     * Finds the end crystal entity at {@code crystalPos}, or null if there
     * is none.
     */
    EndCrystalEntity findCrystal(BlockPos crystalPos);

    /**
     * Detonates (attacks) the given crystal.
     *
     * @param rotate whether to rotate towards the crystal before attacking
     */
    void detonate(EndCrystalEntity crystal, boolean rotate);
}
