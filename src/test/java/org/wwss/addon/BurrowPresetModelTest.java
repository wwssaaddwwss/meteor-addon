package org.wwss.addon;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * burrow1~6 參數組的編譯環境模型測試。
 *
 * 重要：這是「模型推演」，不是實測。本測試只存在於 src/test，
 * 不會打包進 jar，也不改變 src/main 的任何行為。
 *
 * 模型依據（2026-12-18 本地 Paper 1.21.11 伺服器時間軸紀錄）：
 * - 無 Grim（vanilla 行為）：jump 封包序列 -> packet-place 放置被接受
 *   （PLACE OBSIDIAN，黑曜石消耗）-> lagback 被接受 -> 自然落回，
 *   最終站在黑曜石上（已知 vanilla 限制，沒有 correction 卡入）。
 * - GrimAC 2.3.75 預設：burst 在放置處理前被 setback 丟棄，
 *   server 無放置事件，方塊不存在，人原地不動。
 * - xin-like：依使用者 2b2t.xin 影片證據建模——反作弊接受 burst、
 *   方塊保留、並發 correction 把人拉進方塊（舊版落點過深、眼睛進方塊，
 *   歸因於放置時序錯誤；packet-place 修復後假設 correction 落點為
 *   腳下黑曜石、頭/眼睛在外）。此環境的判定全部是假設，需實測驗證。
 *
 * 座標以玩家起點為相對原點：起點 y=0（站在平台上），
 * 放置目標為 y=0 的腳下格，站在黑曜石上為 y=1，卡入為 y=0 且腳下格為黑曜石。
 */
class BurrowPresetModelTest {

    /** w_Burrow jump 封包序列（與 src/main 常數一致）。 */
    static final List<Double> JUMP_OFFSETS = List.of(
        0.4199999868869781, 0.7531999805212017, 0.9999957640154541, 1.1661092609382138);

    enum Env { VANILLA, GRIM_DEFAULT, XIN_LIKE }

    /**
     * 一組 burrow 參數。
     *
     * @param name              組名
     * @param lagbackOffsets    lagback 封包 y 偏移序列（相對起點）
     * @param packetPlace       是否用 packet-place 直接送互動封包
     * @param interceptTicks    correction 後攔截移動包的 tick 數
     * @param clientSetPosition 是否由 client 直接把自己設進方塊
     * @param fakeMove          Fake Move 開關（僅頭頂受困時觸發）
     * @param smart             Smart lagback 開關
     */
    record Preset(String name, List<Double> lagbackOffsets, boolean packetPlace,
                  int interceptTicks, boolean clientSetPosition,
                  boolean fakeMove, boolean smart) {
        double maxLagback() {
            return lagbackOffsets.stream().mapToDouble(Double::doubleValue).max().orElse(0);
        }
        /** 封包順序：jump -> 放置 -> lagback，放置必須在 lagback 之前。 */
        List<String> packetOrder() {
            return List.of("jump", "place", "lagback");
        }
    }

    static final Preset BURROW1 = new Preset("burrow1",
        List.of(2.3400880035762786), true, 0, false, true, true);
    static final Preset BURROW2 = new Preset("burrow2",
        List.of(1.9), true, 0, false, true, true);
    static final Preset BURROW3 = new Preset("burrow3",
        List.of(1.1001, 1.0605, 1.0802, 1.1127), true, 0, false, true, true);
    static final Preset BURROW4 = new Preset("burrow4",
        List.of(2.3400880035762786), true, 3, false, true, true);
    static final Preset BURROW5 = new Preset("burrow5",
        List.of(2.3400880035762786), true, 0, true, true, true);
    static final Preset BURROW6 = new Preset("burrow6",
        List.of(2.3400880035762786), true, 0, false, false, false);

    static final List<Preset> ALL =
        List.of(BURROW1, BURROW2, BURROW3, BURROW4, BURROW5, BURROW6);

    /**
     * @param placed      方塊是否成立（server 接受放置）
     * @param finalY      最終相對 y
     * @param feetBlock   腳下格方塊（"Obsidian"/"Air"）
     * @param headBlock   頭部格方塊
     * @param burrowed    是否卡入（腳下黑曜石、頭在外）
     * @param stable      模型預期座標是否穩定（不被 client 物理擠歪）
     */
    record Outcome(boolean placed, double finalY, String feetBlock,
                   String headBlock, boolean burrowed, boolean stable) {}

    static Outcome simulate(Preset p, Env env) {
        // Grim 預設：burst 在放置前被丟棄（本地時間軸證據），六組皆同。
        if (env == Env.GRIM_DEFAULT) {
            return new Outcome(false, 0.0, "Air", "Air", false, true);
        }
        // 非 packet-place 的同步 interactBlock 會因 client 碰撞箱重疊 Fail
        // （commit 567310b 本地證據）；六組皆用 packet-place，故放置成立。
        boolean placed = p.packetPlace();
        if (!placed) return new Outcome(false, 0.0, "Air", "Air", false, true);

        if (env == Env.VANILLA) {
            // vanilla 無 correction：lagback 被接受後自然落回站在方塊上。
            // 只有 client 自己 setPosition 進方塊（burrow5）能卡入，
            // 且 vanilla 接受 client 位置，不會拉回。
            if (p.clientSetPosition()) {
                return new Outcome(true, 0.0, "Obsidian", "Air", true, true);
            }
            return new Outcome(true, 1.0, "Air", "Air", false, true);
        }

        // XIN_LIKE（假設，需實測）：接受 burst + correction。
        // - lagback 偏移 >= 2.34（TrollHack）或 Glide 序列：觸發 correction
        //   卡入，落點腳下黑曜石、頭在外（packet-place 修復後假設）。
        // - burrow2 的 y+1.9 等同 Normal 模式；xin 上 Normal 先前無效果，
        //   假設被當一般移動接受、無 correction，站在方塊上。
        // - 無攔截時 client 物理可能把人擠向邊角（本地無 Grim 曾觀察），
        //   stable=false；攔截 3 tick（burrow4）或 setPosition（burrow5）
        //   假設穩定。Fake Move/Smart 在空曠平台不觸發，burrow6 同 burrow1。
        boolean glide = p.lagbackOffsets().size() > 1;
        boolean correction = glide || p.maxLagback() >= 2.34;
        if (!correction) {
            return new Outcome(true, 1.0, "Air", "Air", false, true);
        }
        boolean stable = p.interceptTicks() > 0 || p.clientSetPosition();
        return new Outcome(true, 0.0, "Obsidian", "Air", true, stable);
    }

    @Test
    void packetOrderIsJumpPlaceLagback() {
        for (Preset p : ALL) {
            assertEquals(List.of("jump", "place", "lagback"), p.packetOrder(), p.name());
            assertTrue(p.packetPlace(), p.name() + " 必須用 packet-place 繞過 client 碰撞箱檢查");
        }
        assertEquals(1.1661092609382138, JUMP_OFFSETS.get(3), 1e-12);
    }

    @Test
    void grimDefaultDiscardsAllPresets() {
        for (Preset p : ALL) {
            Outcome o = simulate(p, Env.GRIM_DEFAULT);
            assertFalse(o.placed(), p.name());
            assertFalse(o.burrowed(), p.name());
            assertEquals(0.0, o.finalY(), p.name());
            assertEquals("Air", o.feetBlock(), p.name());
            assertEquals("Air", o.headBlock(), p.name());
        }
    }

    @Test
    void vanillaPlacesButStandsOnBlockExceptSetPosition() {
        for (Preset p : ALL) {
            Outcome o = simulate(p, Env.VANILLA);
            assertTrue(o.placed(), p.name());
            if (p.clientSetPosition()) {
                assertTrue(o.burrowed(), p.name());
                assertEquals("Obsidian", o.feetBlock(), p.name());
            } else {
                assertFalse(o.burrowed(), p.name());
                assertEquals(1.0, o.finalY(), p.name());
            }
            assertEquals("Air", o.headBlock(), p.name());
        }
    }

    @Test
    void xinLikeModelPredictions() {
        // burrow1 TrollHack 原版：卡入，但無攔截，穩定性存疑
        Outcome o1 = simulate(BURROW1, Env.XIN_LIKE);
        assertTrue(o1.placed() && o1.burrowed());
        assertEquals("Obsidian", o1.feetBlock());
        assertEquals("Air", o1.headBlock());
        assertFalse(o1.stable());

        // burrow2 降低 lagback 至 1.9：假設無 correction，站在方塊上
        Outcome o2 = simulate(BURROW2, Env.XIN_LIKE);
        assertTrue(o2.placed());
        assertFalse(o2.burrowed());
        assertEquals(1.0, o2.finalY());

        // burrow3 Glide 原版：卡入，穩定性存疑
        Outcome o3 = simulate(BURROW3, Env.XIN_LIKE);
        assertTrue(o3.placed() && o3.burrowed());
        assertFalse(o3.stable());

        // burrow4 攔截移動包 3 tick：卡入且穩定（模型預期最佳）
        Outcome o4 = simulate(BURROW4, Env.XIN_LIKE);
        assertTrue(o4.placed() && o4.burrowed() && o4.stable());

        // burrow5 client setPosition：卡入且穩定，但賭 xin 不校正 client 位置
        Outcome o5 = simulate(BURROW5, Env.XIN_LIKE);
        assertTrue(o5.placed() && o5.burrowed() && o5.stable());

        // burrow6 關 Fake Move/Smart：空曠平台同 burrow1，差異只在受困情境
        Outcome o6 = simulate(BURROW6, Env.XIN_LIKE);
        assertEquals(o1, o6);
        assertFalse(BURROW6.fakeMove() || BURROW6.smart());
    }
}
