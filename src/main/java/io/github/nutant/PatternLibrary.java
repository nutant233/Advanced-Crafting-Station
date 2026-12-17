package io.github.nutant;

import net.minecraft.world.item.ItemStack;

import it.unimi.dsi.fastutil.Hash;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenCustomHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

import java.util.AbstractList;
import java.util.Objects;
import java.util.RandomAccess;

/** Station-owned snapshots. Neither index keeps resolved recipes or a level reference. */
final class PatternLibrary extends AbstractList<Pattern> implements RandomAccess {

    private static final Hash.Strategy<Pattern> INPUT = new Hash.Strategy<>() {

        @Override
        public int hashCode(Pattern pattern) {
            if (pattern == null) return 0;
            int hash = 31 * pattern.type().hashCode() + Objects.hashCode(pattern.recipeId());
            for (ItemStack stack : pattern.grid()) hash = 31 * hash + (stack.isEmpty() ? 0 : Stock.SAME.hashCode(stack));
            return hash;
        }

        @Override
        public boolean equals(Pattern a, Pattern b) {
            return a == b || a != null && b != null && a.type().equals(b.type()) && Objects.equals(a.recipeId(), b.recipeId()) && a.matches(b.grid());
        }
    };

    private static final class Entry {

        final Pattern pattern;
        int position;

        Entry(Pattern pattern, int position) {
            this.pattern = pattern;
            this.position = position;
        }
    }

    /** Keep the same priority order as the display list, including moved and pinned patterns. */
    static final class Bucket {

        private final ObjectArrayList<Entry> entries = new ObjectArrayList<>(1);

        int size() {
            return entries.size();
        }

        Pattern get(int i) {
            return entries.get(i).pattern;
        }

        private int lowerBound(int index, int base) {
            int low = 0, high = size();
            while (low < high) {
                int middle = (low + high) >>> 1;
                if (entries.get(middle).position - base < index) low = middle + 1;
                else high = middle;
            }
            return low;
        }
    }

    private final ObjectArrayList<Entry> ordered = new ObjectArrayList<>();
    private final Object2ObjectOpenCustomHashMap<ItemStack, Bucket> outputs = new Object2ObjectOpenCustomHashMap<>(Stock.SAME);
    private final Object2ObjectOpenCustomHashMap<Pattern, Bucket> inputs = new Object2ObjectOpenCustomHashMap<>(INPUT);
    private int base;
    private int revision;

    int revision() {
        return revision;
    }

    int indexOfPattern(Pattern pattern) {
        Bucket bucket = inputs.get(pattern);
        return bucket == null ? -1 : bucket.entries.get(0).position - base;
    }

    Bucket producers(ItemStack desired) {
        return outputs.get(desired);
    }

    @Override
    public int size() {
        return ordered.size();
    }

    @Override
    public Pattern get(int index) {
        return ordered.get(index).pattern;
    }

    private void index(Entry entry) {
        int index = entry.position - base;
        Bucket in = inputs.computeIfAbsent(entry.pattern, ignored -> new Bucket());
        Bucket out = outputs.computeIfAbsent(entry.pattern.result(), ignored -> new Bucket());
        in.entries.add(in.lowerBound(index, base), entry);
        out.entries.add(out.lowerBound(index, base), entry);
    }

    private void unindex(Entry entry) {
        int index = entry.position - base;
        Bucket in = inputs.get(entry.pattern);
        Bucket out = outputs.get(entry.pattern.result());
        in.entries.remove(in.lowerBound(index, base));
        out.entries.remove(out.lowerBound(index, base));
        if (in.size() == 0) inputs.remove(entry.pattern);
        if (out.size() == 0) outputs.remove(entry.pattern.result());
    }

    @Override
    public void add(int index, Pattern pattern) {
        Objects.requireNonNull(pattern);
        int size = size();
        if (index < 0 || index > size) throw new IndexOutOfBoundsException(index);
        // A moving origin avoids rewriting every position when a new history item goes first.
        if (index < size - index) {
            base--;
            for (int i = 0; i < index; i++) ordered.get(i).position--;
        } else {
            for (int i = index; i < size; i++) ordered.get(i).position++;
        }
        Entry entry = new Entry(pattern, base + index);
        ordered.add(index, entry);
        index(entry);
        modCount++;
        revision++;
    }

    @Override
    public Pattern set(int index, Pattern pattern) {
        Objects.requireNonNull(pattern);
        Entry replacement = new Entry(pattern, base + index);
        Entry old = ordered.set(index, replacement);
        unindex(old);
        index(replacement);
        revision++;
        return old.pattern;
    }

    @Override
    public Pattern remove(int index) {
        Entry old = ordered.remove(index);
        unindex(old);
        if (index < size() - index) {
            base++;
            for (int i = 0; i < index; i++) ordered.get(i).position++;
        } else {
            for (int i = index; i < size(); i++) ordered.get(i).position--;
        }
        modCount++;
        revision++;
        return old.pattern;
    }

    @Override
    public void clear() {
        if (isEmpty()) return;
        ordered.clear();
        inputs.clear();
        outputs.clear();
        base = 0;
        modCount++;
        revision++;
    }
}
