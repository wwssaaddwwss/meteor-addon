# wwss-Addon

made by wwssaaddwwss

## Modules

<table>
  <tr>
    <th width="20%">模塊</th>
    <th width="55%">說明</th>
    <th width="25%">來源</th>
  </tr>
  <tr>
    <td>w_BetterElytraFly</td>
    <td>Improves elytra flight control and can automatically replace a nearly broken elytra.（適用於xin服的無鞘翅飛行）</td>
    <td>WaveXinAddon</td>
  </tr>
  <tr>
    <td>w_NoCrash</td>
    <td>Stops or slows elytra flight when a block is ahead to avoid crashing.（手搓的，有點耗能，可以攔截到原版，但部分無法攔截）</td>
    <td>-</td>
  </tr>
  <tr>
    <td>w_Burrow</td>
    <td>Puts an obsidian block at your feet to burrow into it, blocking melee attacks. Default Lag Mode is RealJump (real jump, place at apex, lagback y+12), verified stable on 2b2t.xin, with Hide Jump camera lock and experimental Fall Speed.（卡黑曜石，把自己封進腳下的黑曜石方塊裡擋近戰攻擊；預設 Lag Mode 為 RealJump，真實跳躍 apex 放置 lagback y+12，2b2t.xin 實測穩定，含 Hide Jump 相機鎖定與實驗性 Fall Speed）</td>
    <td>NyaNRC4/AlienClient1.21.11, TheLiuwentao/Mio-26.2（Detect Mining / Air Place / Head Fill Ender Chest）</td>
  </tr>
  <tr>
    <td>w_burrow_test</td>
    <td>Test module for the burrow1~14 and burrow16~18 parameter presets (no burrow15), toggle once per attempt. burrow16~18 horizontal lagback tested on 2b2t.xin 2026-12-20: no correction triggered, player stands on top; vertical y+12 (burrow12~14) remains the working method.（測試用模塊，burrow1~14 與 burrow16~18 參數組（無 burrow15），選好 preset 後 toggle 一次執行。burrow16~18 橫向拉回 2026-12-20 在 2b2t.xin 實測不觸發 correction、人站上面；垂直 y+12（burrow12~14）仍是有效方法）</td>
    <td>NyaNRC4/AlienClient1.21.11（同 w_Burrow，測試用）</td>
  </tr>
  <tr>
    <td>w_PacketMine+</td>
    <td>Packet mining with double break, instant mine and auto switch.（數據包挖掘，雙挖、秒挖、自動切鎬）</td>
    <td>MrBZBZ/LeavesHack</td>
  </tr>
  <tr>
    <td>w_CevBreaker</td>
    <td>Places obsidian and a crystal above the target, mines the obsidian and detonates the crystal.（自動炸頭，在敵人頭上放黑曜石與水晶，挖掉黑曜石後引爆）</td>
    <td>NyaNRC4/AlienClient1.21.11</td>
  </tr>
  <tr>
    <td>w_SpearKill</td>
    <td>Passive spear charge helper with Lunge, Blink and Poke movement modes, only while holding right click to charge.（被動矛蓄力輔助，只在按住右鍵蓄力時生效，模塊加工移動，不模擬攻擊）</td>
    <td>etianl/Trouser-Streak, ahigherdesire/dih-client</td>
  </tr>
  <tr>
    <td>w_MaceKill</td>
    <td>Passive mace smash helper that fakes a fall before your own mace hit, with totem bypass on Paper and optional AutoStrike.（被動重錘砸擊輔助，揮錘前偽造下落，Paper 可破圖騰，可選接近自動打擊）</td>
    <td>etianl/Trouser-Streak, ahigherdesire/dih-client</td>
  </tr>
  <tr>
    <td>w_scaffold</td>
    <td>Scaffold verified on 2b2t.xin (scaffold1 + scaffold5 from w_scaffold_test): Alien feet-down placement with neighbour fallback, snap rotation and tower, plus slab-aware placement. Tower Mode Normal is the verified Alien tower; Fast (Meteor fast-tower), Motion and Pulldown (LiquidBounce) are opt-in fast-rise modes unverified on 2b2t.xin.（已在 2b2t.xin 驗證的 scaffold（w_scaffold_test 的 scaffold1＋scaffold5）：Alien 腳下放置＋鄰格 fallback＋snap 轉頭＋tower，加上半磚感知放置。Tower Mode Normal 是已驗證的 Alien tower；Fast（Meteor fast-tower）、Motion、Pulldown（LiquidBounce）是可選快速上升模式，尚未在 2b2t.xin 驗證）</td>
    <td>NyaNRC4/AlienClient1.21.11, MrBZBZ/LeavesHack（半磚感知概念）, MeteorDevelopment/meteor-client（Fast）, CCBlueX/LiquidBounce（Motion/Pulldown）</td>
  </tr>
  <tr>
    <td>w_scaffold_test</td>
    <td>Test module comparing scaffold1~5 scaffold implementations from other clients, stays on until toggled off: scaffold1 Alien feet-down + neighbour fallback + snap rotation + tower, scaffold2 ThunderHack Grim Full-packet rotation, scaffold3 Wurst ScaffoldWalk radius search + 4 tick delay, scaffold4 Southside Telly auto-jump airborne placement, scaffold5 LeavesHack slab-aware concept. scaffold1 and scaffold5 verified on 2b2t.xin 2026-12-20 and merged into w_scaffold.（測試用模塊，比較 scaffold1~5 五種 scaffold 實作，開啟後持續運作：scaffold1 Alien 腳下放置＋鄰格 fallback＋snap 轉頭＋tower、scaffold2 ThunderHack Grim Full 包轉頭、scaffold3 Wurst ScaffoldWalk 半徑搜尋＋4 tick 延遲、scaffold4 Southside Telly 自動跳躍空中放置、scaffold5 LeavesHack 半磚感知概念）</td>
    <td>NyaNRC4/AlienClient1.21.11（scaffold1）, Pan4ur/ThunderHack-Recode（scaffold2）, Wurst-Imperium/Wurst7（scaffold3）, BanCN-Re/Southside-3.0.0-ShiftRecode（scaffold4）, MrBZBZ/LeavesHack（scaffold5，概念）</td>
  </tr>
</table>

w_CevBreaker 的水晶邏輯可透過 API 自訂：實作 `org.wwss.addon.api.CevCrystalLogic`，用 `CevBreaker.registerCustomCrystalLogic(...)` 註冊，再把模塊的 CrystalLogic 選擇框切到 Custom；預設 Meteor 使用 Meteor 自帶 API 的實作。

## License（授權）

This project is licensed under the GNU General Public License v3.0 (GPL-3.0). See the [LICENSE](LICENSE) file for details.（本專案採用 GNU 通用公共授權 v3.0，詳見 LICENSE 檔案）

The built jar also declares `GPL-3.0` in its `fabric.mod.json` license field.（建置出的 jar 也會在 fabric.mod.json 的 license 欄位標示 GPL-3.0）
