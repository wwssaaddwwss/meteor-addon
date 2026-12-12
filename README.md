# wwss-Addon

made by wwssaaddwwss

## Modules

| 模塊 | 說明 | 來源 |
| --- | ---------------------- | --- |
| w_BetterElytraFly | 適用於xin服的無鞘翅飛行 | WaveXinAddon |
| w_NoCrash | 手搓的，有點耗能，可以攔截到原版，但部分無法攔截 | - |
| w_Burrow | 卡黑曜石，把自己封進腳下的黑曜石方塊裡擋近戰攻擊 | NyaNRC4/AlienClient1.21.11 |
| w_PacketMine+ | 數據包挖掘，雙挖、秒挖、自動切鎬 | MrBZBZ/LeavesHack |
| w_CevBreaker | 自動炸頭，在敵人頭上放黑曜石與水晶，挖掉黑曜石後引爆 | NyaNRC4/AlienClient1.21.11 |

w_CevBreaker 的水晶邏輯可透過 API 自訂：實作 `org.wwss.addon.api.CevCrystalLogic`，用 `CevBreaker.registerCustomCrystalLogic(...)` 註冊，再把模塊的 CrystalLogic 選擇框切到 Custom；預設 Meteor 使用 Meteor 自帶 API 的實作。
