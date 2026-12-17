package io.github.nutant;

import io.github.nutant.api.StationTypes;

import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.ItemStackHandler;

import java.util.ArrayList;
import java.util.List;

record Pattern(List<ItemStack> grid, ItemStack result, ResourceLocation type, ResourceLocation recipeId, boolean pinned) {

    Pattern {
        grid = grid.stream().map(ItemStack::copy).toList();
        result = result.copy();
    }

    boolean matches(List<ItemStack> other) {
        for (int i = 0; i < 9; i++) if (!ItemStack.matches(grid.get(i), other.get(i))) return false;
        return true;
    }
}

public final class StationEntity extends BlockEntity implements MenuProvider {

    ResourceLocation type = StationTypes.CRAFTING;
    ResourceLocation recipeId;
    static final int UPGRADE_COUNT = 4;
    final ItemStackHandler upgrade = new ItemStackHandler(UPGRADE_COUNT) {

        @Override
        public int getSlotLimit(int slot) {
            return 1;
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return !stack.isEmpty() && StationTypes.unlocked(stack).size() > 1;
        }

        @Override
        protected void onContentsChanged(int slot) {
            validateType();
            setChanged();
        }
    };

    boolean unlocked(ResourceLocation id) {
        if (StationTypes.CRAFTING.equals(id)) return true;
        for (int i = 0; i < UPGRADE_COUNT; i++) {
            var stack = upgrade.getStackInSlot(i);
            if (!stack.isEmpty() && StationTypes.unlocked(id, stack)) return true;
        }
        return false;
    }

    List<ResourceLocation> unlockedTypes() {
        var types = new ArrayList<ResourceLocation>();
        types.add(StationTypes.CRAFTING);
        for (var id : StationTypes.ids()) if (!id.equals(StationTypes.CRAFTING) && unlocked(id)) types.add(id);
        return types;
    }

    private void validateType() {
        if (!unlocked(type)) {
            type = StationTypes.CRAFTING;
            recipeId = null;
            grid.clear();
        }
    }

    final NonNullList<ItemStack> grid = NonNullList.withSize(9, ItemStack.EMPTY);
    final ItemStackHandler buffer = new ItemStackHandler(36) {

        @Override
        protected void onContentsChanged(int slot) {
            setChanged();
        }
    };
    final PatternLibrary history = new PatternLibrary(), favorites = new PatternLibrary();
    int range = 2, amount = 1, source;
    boolean fluid;

    StationEntity(BlockPos pos, BlockState state) {
        super(StationMod.ENTITY.get(), pos, state);
    }

    @Override
    public Component getDisplayName() {
        return getBlockState().getBlock().getName();
    }

    @Override
    public StationMenu createMenu(int id, Inventory inv, Player player) {
        return new StationMenu(id, inv, this);
    }

    boolean favorite() {
        return favorite(LibraryConfig.favorites());
    }

    boolean favorite(int limit) {
        return remember(favorites, Engine.result(this), limit);
    }

    void togglePin(int index) {
        if (index < 0 || index >= favorites.size()) return;
        var pattern = favorites.remove(index);
        boolean pin = !pattern.pinned();
        favorites.add(pin ? 0 : firstUnpinned(), new Pattern(pattern.grid(), pattern.result(), pattern.type(), pattern.recipeId(), pin));
        setChanged();
    }

    private int firstUnpinned() {
        int low = 0, high = favorites.size();
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (favorites.get(mid).pinned()) low = mid + 1;
            else high = mid;
        }
        return low;
    }

    void craft(Player player, int times, boolean chain) {
        ItemStack output = Engine.result(this);
        if (!output.isEmpty() && Engine.craft(this, player, times, chain) > 0) remember(history, output, LibraryConfig.history());
    }

    // A full favorites library must never evict a player's saved recipe.
    private boolean remember(PatternLibrary list, ItemStack output, int limit) {
        if (output.isEmpty()) return true;
        var selected = recipeId;
        if (selected == null) {
            var choices = Engine.choices(this);
            if (choices.isEmpty()) return true;
            selected = choices.get(0);
        }
        boolean favorite = list == favorites;

        Pattern next = new Pattern(grid, output, type, selected, false);
        int existing = list.indexOfPattern(next);
        if (existing >= 0) {
            if (list.get(existing).pinned()) {
                list.set(existing, new Pattern(grid, output, type, selected, true));
                setChanged();
                return true;
            }
            list.remove(existing);
        } else if (favorite && limit > 0 && list.size() >= limit) return false;
        list.add(favorite ? firstUnpinned() : 0, next);
        if (!favorite && limit > 0) while (list.size() > limit) list.remove(list.size() - 1);
        setChanged();
        return true;
    }

    private static void saveSelection(CompoundTag tag, ResourceLocation type, ResourceLocation id) {
        tag.putString("Type", type.toString());
        if (id != null) tag.putString("Recipe", id.toString());
    }

    private static ResourceLocation readType(CompoundTag tag) {
        var id = ResourceLocation.tryParse(tag.getString("Type"));
        return id == null ? StationTypes.CRAFTING : id;
    }

    private static ResourceLocation readRecipe(CompoundTag tag) {
        return tag.contains("Recipe") ? ResourceLocation.tryParse(tag.getString("Recipe")) : null;
    }

    private static ListTag encode(List<Pattern> library) {
        ListTag list = new ListTag();
        for (Pattern pattern : library) {
            CompoundTag entry = new CompoundTag();
            NonNullList<ItemStack> stacks = NonNullList.create();
            stacks.addAll(pattern.grid());
            ContainerHelper.saveAllItems(entry, stacks);
            entry.put("Result", pattern.result().save(new CompoundTag()));
            saveSelection(entry, pattern.type(), pattern.recipeId());
            if (pattern.pinned()) entry.putBoolean("Pinned", true);
            list.add(entry);
        }
        return list;
    }

    private void decode(ListTag list, List<Pattern> library) {
        library.clear();
        for (int i = 0; i < list.size(); i++) {
            if (library == history && LibraryConfig.history() > 0 && library.size() >= LibraryConfig.history()) break;
            CompoundTag entry = list.getCompound(i);
            NonNullList<ItemStack> stacks = NonNullList.withSize(9, ItemStack.EMPTY);
            ContainerHelper.loadAllItems(entry, stacks);
            ItemStack output = ItemStack.of(entry.getCompound("Result"));
            if (!output.isEmpty()) library.add(new Pattern(stacks, output, readType(entry), readRecipe(entry), library == favorites && entry.getBoolean("Pinned")));
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        ContainerHelper.saveAllItems(tag, grid);
        saveSelection(tag, type, recipeId);
        tag.put("Upgrades", upgrade.serializeNBT());
        tag.put("Buffer", buffer.serializeNBT());
        tag.put("History", encode(history));
        tag.put("Favorites", encode(favorites));
        tag.putInt("Range", range);
        tag.putInt("Amount", amount);
        tag.putInt("Source", source);
        tag.putBoolean("Fluid", fluid);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        CompoundTag upgrades = tag.getCompound("Upgrades");
        upgrades.putInt("Size", UPGRADE_COUNT);
        upgrade.deserializeNBT(upgrades);
        grid.clear();
        ContainerHelper.loadAllItems(tag, grid);
        type = readType(tag);
        recipeId = readRecipe(tag);
        validateType();
        CompoundTag stored = tag.getCompound("Buffer");
        stored.putInt("Size", 36);
        buffer.deserializeNBT(stored);
        decode(tag.getList("History", Tag.TAG_COMPOUND), history);
        decode(tag.getList("Favorites", Tag.TAG_COMPOUND), favorites);
        range = Mth.clamp(tag.getInt("Range"), 1, 16);
        amount = Mth.clamp(tag.getInt("Amount"), 1, 4096);
        source = Mth.clamp(tag.getInt("Source"), 0, 2);
        fluid = tag.getBoolean("Fluid");
    }
}
