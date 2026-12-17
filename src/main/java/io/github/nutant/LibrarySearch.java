package io.github.nutant;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.BitSet;
import java.util.Locale;

// Only matching registry IDs travel to the server. The server filters its own patterns.
final class LibrarySearch {

    static final int WORDS = 2048;
    private String query = "";
    private BitSet matches = new BitSet();

    static long[] localNames(String raw) {
        String query = raw.strip().toLowerCase(Locale.ROOT);
        if (query.isEmpty() || query.startsWith("@")) return new long[0];
        BitSet found = new BitSet();
        var language = net.minecraft.locale.Language.getInstance();
        for (Item item : net.minecraft.core.registries.BuiltInRegistries.ITEM) {
            int id = Item.getId(item);
            if (id >= 0 && id < WORDS * 64 && language.getOrDefault(item.getDescriptionId()).toLowerCase(Locale.ROOT).contains(query)) found.set(id);
        }
        return found.toLongArray();
    }

    void update(String text, long[] ids) {
        query = text.strip().toLowerCase(Locale.ROOT);
        matches = BitSet.valueOf(ids);
    }

    boolean matches(ItemStack result, String term) {
        if (term.isEmpty()) return true;
        var key = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(result.getItem());
        if (term.startsWith("@")) return key != null && key.getNamespace().contains(term.substring(1));
        int id = Item.getId(result.getItem());
        return id >= 0 && term.equals(query) && matches.get(id) || key != null && key.toString().contains(term) || result.getHoverName().getString().toLowerCase(Locale.ROOT).contains(term);
    }
}
