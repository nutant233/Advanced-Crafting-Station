# Advanced Crafting Station

[简体中文](README.zh-CN.md)

Craft directly from nearby storage. Save patterns for intermediate items and let the station craft them as needed. For example, save the recipe for planks, set up the stick recipe, and select **Chain** to make sticks from logs.

Minecraft 1.21.1, NeoForge 21.1.234, JDK 21. Build with `./gradlew --max-workers=2 build`. Run `./gradlew --max-workers=2 -PgameTests runGameTestServer` separately for GameTests. Add `-PcoreOnly` to omit all viewer integrations.

## Features

- **Nearby storage.** Draw materials from the station’s 36-slot buffer, nearby containers, and your inventory. Adjust the search radius from 1 to 16 blocks.
- **Reusable patterns.** Left-click a grid slot with an item to set a pattern without consuming it. Right-click to clear it. You can also import crafting recipes from JEI, EMI, or REI.
- **Batch crafting.** Craft once, set a quantity of up to 4,096 crafts, or use all available materials. Hover over the shortage message to see what’s missing.
- **Chain crafting.** Choose favorites, history, or both as the source of intermediate recipes. Left-click to load a pattern or right-click to remove it.
- **Fluid substitution.** Draw fluid directly from nearby tanks when the emptied container matches the recipe remainder.

## Pattern library

Favorites are unlimited by default. History keeps the 256 most recent patterns. Search by output name or `@modid` and filter by workstation type. Shift-click a favorite to pin or unpin it. Pinned patterns survive clearing and must be unpinned before removal.

Set `maxFavorites` and `maxHistory` in `advancedcraftingstation-server.toml` on the server. Zero means unlimited. Lowering the favorites limit keeps existing patterns and blocks new entries while full. History drops the oldest entries first.

## Station upgrades

The crafting table is always available. Use the four `+` slots to install a stonecutter, smithing table, and other upgrades together. Select the pattern type above the grid. Chain crafting can combine all unlocked types without manual switching.

When multiple crafting or stonecutting recipes match the same inputs, use the arrows or scroll over the result to choose an output. You can save each recipe separately. For smithing, place the template, equipment, and addition in that order.

Removing an upgrade locks its saved patterns without deleting them. Chain crafting uses only currently unlocked types. Other mods can [register instant crafting types and upgrade items](docs/station-types.md).

## Recommended mod

[Fast Recipe Search](https://www.curseforge.com/minecraft/mc-mods/fast-recipe-search) is optional. In one [server benchmark](docs/benchmark.md) with 10,906 crafting recipes and no external storage, the median time to refresh a changed pattern went from 0.668 ms to 0.069 ms with FRS 26.8.4. Results vary by hardware and modpack.
