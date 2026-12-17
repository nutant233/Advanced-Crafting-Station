package io.github.nutant;

import net.neoforged.neoforge.common.ModConfigSpec;

final class LibraryConfig {

    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();
    private static final ModConfigSpec.IntValue FAVORITES = BUILDER.comment("Maximum favorites per station. Zero means unlimited. Existing favorites are never evicted.").defineInRange("maxFavorites", 0, 0, Integer.MAX_VALUE);
    private static final ModConfigSpec.IntValue HISTORY = BUILDER.comment("Maximum recent recipes per station. Zero means unlimited. The oldest entries expire first.").defineInRange("maxHistory", 256, 0, Integer.MAX_VALUE);
    static final ModConfigSpec SPEC = BUILDER.build();

    static int favorites() {
        return FAVORITES.get();
    }

    static int history() {
        return HISTORY.get();
    }
}
