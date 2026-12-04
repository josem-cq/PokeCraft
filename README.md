# PokeCraft

**PokeCraft** is a Minecraft mod for **NeoForge 1.21.1** (Java 21). Capture mobs in Pokeballs, keep them as allies, give them orders with the Training Staff, level them up, equip them at the Training Table, display them in Mob Jars, and track every creature you have met in the PokeDex.

It works with any living entity that can be captured, including mobs added by other mods.

---

## Features

### Capturing
- **Five ball tiers**: Pokeball, Greatball, Superball, Ultraball and Masterball. Balls are thrown projectiles.
- Capture chance depends on the kind of mob and the ball tier:
  - **Passive** mobs are always captured.
  - **Neutral** and **hostile** mobs use a formula based on their health, multiplied by the tier bonus (1.0x, 1.3x, 1.8x, 2.5x).
  - The **Masterball** captures any mob instantly.
- A captured mob keeps its full state (equipment, level, name, effects) inside the ball.
- Renaming a filled ball in an anvil renames the mob it contains.
- Shift + right click on one of your allies recovers it into a ball.

### Allies and orders
Allies follow one of five modes: **follow**, **stay**, **protect**, **attack** or **roam free**. Each ally can also be set to **PVP** or **PVE**.

The **Training Staff** is the order tool:

| Action | Effect |
|---|---|
| Right click an ally | Cycle its mode |
| Left click one of your allies | Toggle PVP / PVE |
| Left click any other entity | Direct attack by all your allies (up to 80 blocks) |
| Shift + left click | Cancel the direct attack |
| Shift + right click | Every ally stays put |
| Look at an ally | Shows its mode and PVP / PVE state |
| Middle click on an ally | Apply the effect of its potion slot (up to 80 blocks) |

An ally that its owner keeps hitting while it is set to *stay* can randomly enter **Vengeance** mode, which makes it immune to capture. The **Bond Inhibitor** releases an ally back to the wild while keeping its level, gear and stats.

### Levels and the Training Table
- Allies have **levels 0 to 8**. Each level costs more experience than the last (Fibonacci milestones), scaled by the mob's strength.
- Allies gain experience when mobs die near their owner. The **Experience Treat** feeds an ally directly.
- Every level grants **one slot unlock**, chosen at the **Training Table**. There are eight slots: helmet, chestplate, leggings, boots, main hand, off hand, a permanent **potion** slot and a **reserve ball** slot.

### PokeDex
- Every mob type you capture is unlocked in your PokeDex, with where and when you found it.
- The catalog lists all entity types, vanilla and modded, with kind (passive / neutral / hostile), strength tier (very weak to legendary), health, armor and damage. It can be sorted and filtered.
- Operators can choose which entity types are capturable.

### Other items and blocks
- **Mob Jar**: a decorative block that displays a captured mob alive inside it.
- **Quiver**: a five-slot arrow container.
- **Pocket Integrated Microcircuit**: crafting component.

All items and blocks are in the **PokeCraft** creative tab.

---

## Crafting

| Item | Recipe |
|---|---|
| Pocket Integrated Microcircuit | Button, redstone, lapis, quartz, redstone torch, amethyst shard and three stone slabs |
| Pokeball | Microcircuit, 2 copper ingots, 2 iron ingots, ender pearl |
| Greatball | Pokeball surrounded by 4 gold ingots |
| Superball | Greatball surrounded by 4 diamonds |
| Ultraball | Smithing table: netherite upgrade template + Superball + netherite ingot |
| Masterball | Ultraball, 3 nether stars, enchanted golden apple |
| Training Staff | Stick, microcircuit and Pokeball, placed diagonally |
| Training Table | 2 Pokeballs + 4 planks |
| Mob Jar | 7 glass + 1 wooden slab |
| Quiver | 2 string, 3 leather, 1 iron ingot |
| Experience Treat | 8 golden carrots around an experience bottle |
| Bond Inhibitor | 3 rotten flesh + microcircuit (shapeless) |

Exact shapes are in `src/main/resources/data/pokecraft/recipe/`.

---

## Requirements

- Minecraft **1.21.1**
- NeoForge **21.1.262** or newer
- Java **21**

## Building

```
./gradlew build
```

The mod jar is created in `build/libs/`. To run a development client use `./gradlew runClient`.

## Project layout

Source code lives under `src/main/java/com/jose/pokecraft/`:

| Package | Contents |
|---|---|
| `item`, `block`, `entity` | Registered items, blocks, block entities and the Pokeball projectile |
| `ai`, `ai/goal` | Ally orders, direct attack, vengeance and the custom AI goals |
| `level`, `menu` | Ally levels, slots and the Training Table menu |
| `pokedex`, `client/pokedex` | PokeDex data, capture rules, strength classification and its screen |
| `network` | Client/server payloads |
| `event` | Event handlers (common and client) |
| `client` | Screens, renderers, HUD and the Training Staff rendering |

A full file tree is in `estructura/ProjectStructure.txt`.

## Localization

Language files are in `src/main/resources/assets/pokecraft/lang/`: `en_us.json` and `es_es.json`. Every text the player sees uses translation keys.

## Credits and license

Created by **Jose** ([josem-cq](https://github.com/josem-cq)). All rights reserved.

Built from the NeoForged MDK template (see the [NeoForged docs](https://docs.neoforged.net/)). The template's own license is kept in `TEMPLATE_LICENSE.txt`. Minecraft names and mappings are covered by the [Mojang mappings license](https://github.com/NeoForged/NeoForm/blob/main/Mojang.md).
