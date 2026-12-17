# Crafting recipe search benchmark

Use JDK 21. The benchmark uses a separate `run/benchmark` directory. The second command adds [Fast Recipe Search 26.8.4 for NeoForge 1.21.1](https://www.curseforge.com/minecraft/mc-mods/fast-recipe-search/files/8737018).

```powershell
.\gradlew.bat --max-workers=2 -PgameTests -Pbenchmark runGameTestServer
.\gradlew.bat --max-workers=2 -PgameTests -Pbenchmark -PwithFrs runGameTestServer
```

Use `-PrecipeCount=0` for the normal test dataset or set the same number from 0 through 50000 in both runs. The default is 10000 additional shaped 2×2 recipes. The workload uses four ordered inputs chosen from 16 ordinary items. None is a match for the benchmark grid. The two matching recipes are shapeless dirt + feather recipes from the functional tests. For a miss, the input is bedrock and a feather. The menu alternates the two matching inputs between slots for the changed-grid case.

Search the console output for `ACS_BENCH`. The first line reports the active recipe manager and dataset size. The test rejects an unexpected manager and checks the number of results. Each operation warms up for 100 invocations and measures 21 batches of 25 calls on the server thread. `median_us` and `p95_batch_us` are percentiles of **batch means**, in microseconds per operation, not individual request latency percentiles.

- `first_hit`, `miss`: `RecipeManager.getRecipeFor`.
- `all_matches`: `RecipeManager.getRecipesFor` with two matches.
- `station_choices`: rebuild the station's selectable recipe IDs, including result validation and ordering.
- `menu_cached`: refresh an unchanged pattern, reusing the menu's candidate list. The preview and stock scan still run.
- `menu_changed`: swap input positions and refresh, invalidating the candidate list.

## Local results

Minecraft 1.21.1, NeoForge 21.1.234, Java 21. One baseline run followed by one FRS run, 10,906 crafting recipes including 10,000 generated recipes. Both passed all 16 tests. Values are median microseconds per operation.

| Operation | NeoForge alone | With FRS 26.8.4 |
|---|---:|---:|
| First hit | 299.736 | 14.840 |
| Miss | 479.084 | 12.956 |
| All matches | 286.952 | 25.932 |
| Station choices | 410.564 | 36.264 |
| Cached menu | 246.252 | 61.804 |
| Changed menu | 668.120 | 68.988 |

The measurements cover warmed-up server calls only. The same input is repeated and the station has no external storage. Repeat in separate JVMs and alternate launch order. Never use the test flags to build a release.
