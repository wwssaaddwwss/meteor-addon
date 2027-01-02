# wwss-Addon

[English](README.md) | **繁體中文**

made by wwssaaddwwss

## 模塊

<table>
  <tr>
    <th width="20%">模塊</th>
    <th width="55%">說明</th>
    <th width="25%">來源</th>
  </tr>
  <tr>
    <td>w_BetterElytraFly</td>
    <td>改善鞘翅飛行控制，可自動更換快壞掉的鞘翅。適用於 xin 服的無鞘翅飛行。</td>
    <td>WaveXinAddon</td>
  </tr>
  <tr>
    <td>w_NoCrash</td>
    <td>前方有方塊時停止或減速鞘翅飛行，避免撞牆。手搓的，有點耗能，可以攔截到原版，但部分無法攔截。</td>
    <td>-</td>
  </tr>
  <tr>
    <td>w_Burrow</td>
    <td>卡黑曜石，把自己封進腳下的黑曜石方塊裡擋近戰攻擊；預設 Lag Mode 為 RealJump，真實跳躍 apex 放置 lagback y+12，2b2t.xin 實測穩定，含 Hide Jump 相機鎖定與實驗性 Fall Speed。</td>
    <td>NyaNRC4/AlienClient1.21.11, TheLiuwentao/Mio-26.2（Detect Mining / Air Place / Head Fill Ender Chest）</td>
  </tr>
  <tr>
    <td>w_PacketMine+</td>
    <td>數據包挖掘，雙挖、秒挖、自動切鎬。</td>
    <td>MrBZBZ/LeavesHack</td>
  </tr>
  <tr>
    <td>w_CevBreaker</td>
    <td>自動炸頭，在敵人頭上放黑曜石與水晶，挖掉黑曜石後引爆。</td>
    <td>NyaNRC4/AlienClient1.21.11</td>
  </tr>
  <tr>
    <td>w_SpearKill</td>
    <td>被動矛蓄力輔助，含 Lunge、Blink、Poke 移動模式，只在按住右鍵蓄力時生效，模塊加工移動，不模擬攻擊。</td>
    <td>etianl/Trouser-Streak, ahigherdesire/dih-client</td>
  </tr>
  <tr>
    <td>w_MaceKill</td>
    <td>被動重錘砸擊輔助，揮錘前偽造下落，Paper 可破圖騰，可選接近自動打擊（AutoStrike）。</td>
    <td>etianl/Trouser-Streak, ahigherdesire/dih-client</td>
  </tr>
  <tr>
    <td>w_scaffold</td>
    <td>已在 2b2t.xin 驗證的 scaffold（w_scaffold_test 的 scaffold1＋scaffold5）：Alien 腳下放置＋鄰格 fallback＋snap 轉頭＋tower，加上半磚感知放置與 Sneak Down（按住蹲下橋面往下一格延伸；下降時蹲下鍵被攔截，玩家不會真的蹲下卡在邊緣）。Tower Mode（在 General 群組）Normal 是已驗證的 Alien tower；Fast（Meteor fast-tower）、Motion、Pulldown（LiquidBounce）是可選快速上升模式。注意：Fast/Motion 上升過快，伺服器反作弊可能拉回（lagback），屬正常現象，自行斟酌使用。</td>
    <td>NyaNRC4/AlienClient1.21.11, MrBZBZ/LeavesHack（半磚感知概念）, MeteorDevelopment/meteor-client（Fast）, CCBlueX/LiquidBounce（Motion/Pulldown）</td>
  </tr>
  <tr>
    <td>w_ShulkerSpread</td>
    <td>界伏盒平鋪：開容器界面時把所有界伏盒內容一盒一面板平鋪在畫面左邊（9 列、頂部色條標盒色、相同內容去重標 xN、緊湊模式合併同物品）。游標移到平鋪物品上顯示完整 tooltip（物品資訊），點擊面板取出該界伏盒到背包，面板區滾輪捲動。</td>
    <td>Lotus（xiaohe66）預覽工具機制參考，自己重寫；Lotus 為閉源，未抄碼</td>
  </tr>
</table>

w_CevBreaker 的水晶邏輯可透過 API 自訂：實作 `org.wwss.addon.api.CevCrystalLogic`，用 `CevBreaker.registerCustomCrystalLogic(...)` 註冊，再把模塊的 CrystalLogic 選擇框切到 Custom；預設 Meteor 使用 Meteor 自帶 API 的實作。

## Meteor 翻譯（資源包介面）

> **暫時停用：** 部分模塊套用譯文後顯示仍有問題，翻譯目前整個關閉，介面顯示
> 原版 Meteor 文字。資源全部保留（`zh_tw.json`、翻譯程式碼與其 mixin）；
> 恢復方式：把 `MeteorTranslations.ENABLED` 改為 `true`，並把五個翻譯 mixin
> 加回 `wwss-addon.mixins.json`。以下說明為啟用時的介面行為。

Meteor 模塊與設定的顯示文字（title / description）可以像原版一樣用語言檔翻譯，
跟隨遊戲語言；切換語言或加載/卸載資源包後自動套用，未翻譯的條目保持英文。
內建繁體中文譯文在 jar 的 `assets/wwss-addon/lang/zh_tw.json`（涵蓋 Meteor Combat 分類
30 個模塊的 title 與 description，以及 wwss-addon 自己的 9 個模塊與其全部設定的
title 與 description），資源包放同路徑檔案即可覆寫或擴充。
wwss-addon 模塊與設定的初始值（code 寫死的 title / description）為全英文，
中文一律由 `zh_tw.json` 的翻譯 key 提供：遊戲語言切繁體中文顯示中文
（title 為 `中文（English）` 格式），切英文顯示純英文。

Key 格式（`<module-name>` / `<setting-name>` 是模塊/設定的英文 name，例如 `crystal-aura`）：

- `meteor.module.<module-name>.title`
- `meteor.module.<module-name>.description`
- `meteor.setting.<module-name>.<setting-name>.title`
- `meteor.setting.<module-name>.<setting-name>.description`
- `meteor.setting-group.<module-name>.<group-name>.title`
- `meteor.setting-group.<group-name>.title`（通用 fallback，查無模塊專屬
  key 時使用，涵蓋 `General` 這類內建群組）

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
  "meteor.module.crystal-aura.title": "水晶光環（Crystal Aura）",
  "meteor.module.crystal-aura.description": "自動放置並攻擊終界水晶。",
  "meteor.setting.crystal-aura.place.title": "放置（Place）"
}
```

注意事項：

- 譯文只改顯示文字，不動模塊/設定的 name，設定檔與指令不受影響；設定分區名（SettingGroup）只在顯示時翻譯，因為群組 name 同時是設定存檔的 key。
- 同一模塊不同分區有同名設定時，共用同一個翻譯 key。
- 模塊列表維持英文 title 排序，翻譯在排序後套用。
- 其他語言同理：遊戲語言切到哪種，就讀 `lang/<語言>.json`（例如 `ja_jp.json`）。

## License（授權）

本專案採用 GNU 通用公共授權 v3.0（GPL-3.0），詳見 [LICENSE](LICENSE) 檔案。
