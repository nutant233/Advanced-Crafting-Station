# Crafting recipe search benchmark

Run these commands from the project directory with Java 17 available to Gradle. The benchmark uses a separate `run/benchmark` game directory. The first run is the baseline. The second adds [Fast Recipe Search 26.8.4 for Forge 1.18.2](https://www.curseforge.com/minecraft/mc-mods/fast-recipe-search/files/9368056) via `curse.maven:fast-recipe-search-1406509:9368056`.

```powershell
.\gradlew.bat -PgameTests -Pbenchmark runGameTestServer -x downloadAssets
.\gradlew.bat -PgameTests -Pbenchmark -PwithFrs runGameTestServer -x downloadAssets
```

Use `-PrecipeCount=0` for the normal test dataset or set the same number from 0 through 50000 in both runs. The default is 10000 additional shaped 2×2 recipes. The workload uses four ordered inputs chosen from 16 ordinary items. None is a match for the benchmark grid. The two matching recipes are shapeless dirt + feather recipes from the functional tests. For a miss, the input is bedrock and a feather. The menu alternates the two matching inputs between slots for the changed-grid case.

Search the console output for `ACS_BENCH`. The first line reports the active recipe manager and dataset size. The test rejects an unexpected manager and checks the number of results. Each operation warms up for 100 invocations and measures 21 batches of 25 calls on the server thread. `median_us` and `p95_batch_us` are percentiles of **batch means**, in microseconds per operation, not individual request latency percentiles.

- `first_hit`, `miss`: `RecipeManager.getRecipeFor`.
- `all_matches`: `RecipeManager.getRecipesFor` with two matches.
- `station_choices`: rebuild the station's selectable recipe IDs, including result validation and ordering.
- `menu_cached`: refresh an unchanged pattern, reusing the menu's candidate list. The preview and stock scan still run.
- `menu_changed`: swap input positions and refresh, invalidating the candidate list.

## Historical results (Forge 1.20.1 only)

Forge 47.4.21, Java 17, 10,840 crafting recipes including 10,000 generated recipes. Each cell gives the median in microseconds per operation for run 1 and run 2. The first pair ran FRS first, the second ran Forge alone first. All four runs passed 16 tests.

| Operation | Forge alone | With FRS 26.8.4 |
|---|---:|---:|
| First hit | 818.004 / 1310.476 | 22.368 / 27.856 |
| Miss | 2907.544 / 5475.376 | 24.656 / 18.928 |
| All matches | 2610.784 / 7181.172 | 37.524 / 42.644 |
| Station choices | 3738.744 / 9248.212 | 74.320 / 57.696 |
| Cached menu | 1472.072 / 1286.756 | 135.084 / 75.380 |
| Changed menu | 5824.408 / 8366.488 | 105.712 / 106.312 |

The measurements cover warmed-up server calls only. The same input is repeated and the station has no external storage. Repeat in separate JVMs and alternate launch order. Never use the test flags to build a release.
