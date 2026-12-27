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
    <td>Scaffold verified on 2b2t.xin (scaffold1 + scaffold5 from w_scaffold_test): Alien feet-down placement with neighbour fallback, snap rotation and tower, plus slab-aware placement and Sneak Down (sneak to extend the bridge one block lower). Tower Mode (in the General group) Normal is the verified Alien tower; Fast (Meteor fast-tower), Motion and Pulldown (LiquidBounce) are opt-in fast-rise modes unverified on 2b2t.xin.（已在 2b2t.xin 驗證的 scaffold（w_scaffold_test 的 scaffold1＋scaffold5）：Alien 腳下放置＋鄰格 fallback＋snap 轉頭＋tower，加上半磚感知放置與 Sneak Down（蹲下時橋面往下一格延伸）。Tower Mode Normal 是已驗證的 Alien tower；Fast（Meteor fast-tower）、Motion、Pulldown（LiquidBounce）是可選快速上升模式，尚未在 2b2t.xin 驗證）</td>
    <td>NyaNRC4/AlienClient1.21.11, MrBZBZ/LeavesHack（半磚感知概念）, MeteorDevelopment/meteor-client（Fast）, CCBlueX/LiquidBounce（Motion/Pulldown）</td>
  </tr>
</table>

w_CevBreaker 的水晶邏輯可透過 API 自訂：實作 `org.wwss.addon.api.CevCrystalLogic`，用 `CevBreaker.registerCustomCrystalLogic(...)` 註冊，再把模塊的 CrystalLogic 選擇框切到 Custom；預設 Meteor 使用 Meteor 自帶 API 的實作。

## Meteor 翻譯（資源包介面）

Meteor 模塊與設定的顯示文字（title / description）可以像原版一樣用語言檔翻譯，
跟隨遊戲語言；切換語言或加載/卸載資源包後自動套用，未翻譯的條目保持英文。
內建繁體中文譯文在 jar 的 `assets/wwss-addon/lang/zh_tw.json`（涵蓋 Meteor Combat 分類
30 個模塊的 title 與 description，以及 wwss-addon 自己的 8 個模塊與其全部設定的
title 與 description），資源包放同路徑檔案即可覆寫或擴充。
wwss-addon 模塊與設定的初始值（code 寫死的 title / description）為全英文，
中文一律由 `zh_tw.json` 的翻譯 key 提供：遊戲語言切繁體中文顯示中文，
切英文顯示純英文。

Key 格式（`<module-name>` / `<setting-name>` 是模塊/設定的英文 name，例如 `crystal-aura`）：

- `meteor.module.<module-name>.title`
- `meteor.module.<module-name>.description`
- `meteor.setting.<module-name>.<setting-name>.title`
- `meteor.setting.<module-name>.<setting-name>.description`

資源包結構範例（Minecraft 1.21.11，pack_format 75）：

```
my-translation.zip
├── pack.mcmeta
└── assets/
    └── wwss-addon/
        └── lang/
            └── zh_tw.json
```

`pack.mcmeta`：

```json
{
  "pack": {
    "pack_format": 75,
    "min_format": [75, 0],
    "max_format": [75, 0],
    "description": "Meteor 繁體中文翻譯"
  }
}
```

`zh_tw.json` 範例（同 key 會覆寫內建譯文，新 key 則是擴充）：

```json
{
  "meteor.module.crystal-aura.title": "Crystal Aura（水晶光環）",
  "meteor.module.crystal-aura.description": "自動放置並攻擊終界水晶。",
  "meteor.setting.crystal-aura.place.title": "Place（放置）"
}
```

注意事項：

- 譯文只改顯示文字，不動模塊/設定的 name，設定檔與指令不受影響；設定分區名（SettingGroup）目前不翻。
- 同一模塊不同分區有同名設定時，共用同一個翻譯 key。
- 模塊列表維持英文 title 排序，翻譯在排序後套用。
- 其他語言同理：遊戲語言切到哪種，就讀 `lang/<語言>.json`（例如 `ja_jp.json`）。

## License（授權）

This project is licensed under the GNU General Public License v3.0 (GPL-3.0). See the [LICENSE](LICENSE) file for details.（本專案採用 GNU 通用公共授權 v3.0，詳見 LICENSE 檔案）

The built jar also declares `GPL-3.0` in its `fabric.mod.json` license field.（建置出的 jar 也會在 fabric.mod.json 的 license 欄位標示 GPL-3.0）
