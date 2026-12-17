# Registering instant crafting types

Call `io.github.nutant.api.StationTypes.register` once on **both logical sides**, for example from `FMLCommonSetupEvent.enqueueWork`. Use a unique ID in your mod's namespace. No recipe viewer or station UI implementation is required. Do not register a new type for every data pack recipe.

```java
StationTypes.register(
    ResourceLocation.fromNamespaceAndPath("example", "press"),
    Component.translatable("station.example.press"),
    upgrade -> upgrade.is(Items.PISTON),
    (level, grid) -> List.of(new StationTypes.Match() {
        public ResourceLocation id() {
            return ResourceLocation.fromNamespaceAndPath("example", "press_coal");
        }
        public boolean matches(Level world, CraftingContainer input) {
            for (int slot = 0; slot < 9; slot++) {
                if (!input.getItem(slot).is(Items.COAL)) return false;
            }
            return true;
        }
        public ItemStack assemble(Level world, CraftingContainer input) {
            return new ItemStack(Items.COAL_BLOCK);
        }
    })
);
```

The example unlocks a press with a piston. A real integration can instead use `level.getRecipeManager()` inside the finder to adapt existing recipes. Return candidates in deterministic order, each with a stable recipe ID. The first matching candidate is the default; players can cycle through the others. Pattern libraries save both the type and recipe IDs.

- The 3×3 grid is row-major, with one item per occupied slot. Reject unexpected occupied slots in `matches`. Every occupied slot is consumed once. The upgrade is separate and is not consumed.
- The grid and upgrade are borrowed. Never mutate or retain them. Matching and assembly may run repeatedly for previews, substitutions and failed plans. Do not change the world, inventories or player state.
- Override `remaining` to return a nine-entry list of remainders, indexed by input slot. Override `isSpecial` for recipes that should not substitute tank fluids.
- Only instantaneous, deterministic recipes are supported. Machines with energy, timers, experience costs or other side effects need their own processing logic.
- The API covers station crafting and pattern selection. Viewer-specific synthetic displays are not automatically imported.

See [StationTypes](../src/main/java/io/github/nutant/api/StationTypes.java) and the [cross-type GameTest](../src/gametest/java/io/github/nutant/UpgradeTests.java).
