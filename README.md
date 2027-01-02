# wwss-Addon

**English** | [繁體中文](README_zh_tw.md)

made by wwssaaddwwss

Snapshot builds are published as the Dev Build prerelease for testing. Meteor translation is temporarily disabled (resources kept, see below); the Sneak Down fix is included.

## Modules

<table>
  <tr>
    <th width="20%">Module</th>
    <th width="55%">Description</th>
    <th width="25%">Source</th>
  </tr>
  <tr>
    <td>w_BetterElytraFly</td>
    <td>Improves elytra flight control and can automatically replace a nearly broken elytra. Elytra flight tuned for the 2b2t.xin server.</td>
    <td>WaveXinAddon</td>
  </tr>
  <tr>
    <td>w_NoCrash</td>
    <td>Stops or slows elytra flight when a block is ahead to avoid crashing. Hand-written; somewhat performance-hungry. It can intercept vanilla flight, but not everything.</td>
    <td>-</td>
  </tr>
  <tr>
    <td>w_Burrow</td>
    <td>Puts an obsidian block at your feet to burrow into it, blocking melee attacks. Default Lag Mode is RealJump (real jump, place at apex, lagback y+12), verified stable on 2b2t.xin, with Hide Jump camera lock and experimental Fall Speed.</td>
    <td>NyaNRC4/AlienClient1.21.11, TheLiuwentao/Mio-26.2 (Detect Mining / Air Place / Head Fill Ender Chest)</td>
  </tr>
  <tr>
    <td>w_PacketMine+</td>
    <td>Packet mining with double break, instant mine and auto switch.</td>
    <td>MrBZBZ/LeavesHack</td>
  </tr>
  <tr>
    <td>w_CevBreaker</td>
    <td>Places obsidian and a crystal above the target, mines the obsidian and detonates the crystal.</td>
    <td>NyaNRC4/AlienClient1.21.11</td>
  </tr>
  <tr>
    <td>w_SpearKill</td>
    <td>Passive spear charge helper with Lunge, Blink and Poke movement modes, only while holding right click to charge. The module only assists movement; it does not simulate attacks.</td>
    <td>etianl/Trouser-Streak, ahigherdesire/dih-client</td>
  </tr>
  <tr>
    <td>w_MaceKill</td>
    <td>Passive mace smash helper that fakes a fall before your own mace hit, with totem bypass on Paper and optional AutoStrike.</td>
    <td>etianl/Trouser-Streak, ahigherdesire/dih-client</td>
  </tr>
  <tr>
    <td>w_scaffold</td>
    <td>Scaffold verified on 2b2t.xin (scaffold1 + scaffold5 from w_scaffold_test): Alien feet-down placement with neighbour fallback, snap rotation and tower, plus slab-aware placement and Sneak Down (hold sneak to extend the bridge one block lower; the sneak key is intercepted while descending so you do not actually sneak and stick on the edge). Tower Mode (in the General group) Normal is the verified Alien tower; Fast (Meteor fast-tower), Motion and Pulldown (LiquidBounce) are opt-in fast-rise modes. Note: Fast/Motion rise quickly and server anti-cheat may lagback (pull you back) - that is expected behaviour, use at your own discretion.</td>
    <td>NyaNRC4/AlienClient1.21.11, MrBZBZ/LeavesHack (slab-aware concept), MeteorDevelopment/meteor-client (Fast), CCBlueX/LiquidBounce (Motion/Pulldown)</td>
  </tr>
  <tr>
    <td>w_ShulkerSpread</td>
    <td>Spreads shulker box contents as panels on the left of container screens (one panel per box, 9 columns, colour strip on top, identical boxes deduplicated with an xN counter, compact mode merges equal items). Hover a spread item to see its full tooltip, click a panel to take that box out into your inventory. Scroll with the mouse wheel over the panels.</td>
    <td>Lotus (xiaohe66) preview tool mechanism, reimplemented from scratch; Lotus is closed source, no code copied</td>
  </tr>
</table>

w_CevBreaker's crystal logic can be customized through an API: implement `org.wwss.addon.api.CevCrystalLogic`, register it with `CevBreaker.registerCustomCrystalLogic(...)`, then switch the module's CrystalLogic selector to Custom. The default Meteor option uses an implementation built on Meteor's own API.

## Meteor Translation (Resource Pack Interface)

> **Temporarily disabled:** some modules still render incorrectly with
> translated text, so translation is currently turned off entirely and the
> GUI shows stock Meteor text. All resources are kept (`zh_tw.json`, the
> translation code and its mixins); to restore, set
> `MeteorTranslations.ENABLED` to `true` and re-add the five translation
> mixins to `wwss-addon.mixins.json`. The description below documents the
> interface as it works when enabled.

Meteor module and setting display text (title / description) can be translated
with language files, just like vanilla, following the game language. Switching
language or loading/unloading a resource pack applies translations
automatically; untranslated entries stay in English.
The built-in Traditional Chinese translations live in the jar at
`assets/wwss-addon/lang/zh_tw.json` (covering the title and description of the
30 modules in Meteor's Combat category, plus wwss-addon's own 9 modules and
all of their settings). A resource pack with a file at the same path can
override or extend them.
wwss-addon module and setting initial values (the title / description
hardcoded in code) are all English; Chinese comes entirely from the
translation keys in `zh_tw.json`: set the game language to Traditional
Chinese to see Chinese (titles in `中文（English）` format), or English
to see plain English.

Key format (`<module-name>` / `<setting-name>` are the English names of the
module/setting, e.g. `crystal-aura`):

- `meteor.module.<module-name>.title`
- `meteor.module.<module-name>.description`
- `meteor.setting.<module-name>.<setting-name>.title`
- `meteor.setting.<module-name>.<setting-name>.description`
- `meteor.setting-group.<module-name>.<group-name>.title`
- `meteor.setting-group.<group-name>.title` (generic fallback, used when no
  module-specific key exists; covers built-in groups such as `General`)

Example resource pack structure (Minecraft 1.21.11, pack_format 75):

```
my-translation.zip
├── pack.mcmeta
└── assets/
    └── wwss-addon/
        └── lang/
            └── zh_tw.json
```

`pack.mcmeta`:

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

`zh_tw.json` example (the same key overrides the built-in translation; a new
key extends it):

```json
{
  "meteor.module.crystal-aura.title": "水晶光環（Crystal Aura）",
  "meteor.module.crystal-aura.description": "自動放置並攻擊終界水晶。",
  "meteor.setting.crystal-aura.place.title": "放置（Place）"
}
```

Notes:

- Translations only change display text; module/setting names are untouched,
  so config files and commands are unaffected. Setting group titles are
  translated at display time only, since a group's name doubles as its
  config key.
- Settings with the same name in different groups of one module share a
  single translation key.
- The module list stays sorted by English title; translations are applied
  after sorting.
- Other languages work the same way: whichever language the game is set to,
  the matching `lang/<language>.json` is read (e.g. `ja_jp.json`).

## License

This project is licensed under the GNU General Public License v3.0 (GPL-3.0). See the [LICENSE](LICENSE) file for details.
