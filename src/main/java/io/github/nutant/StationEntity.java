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

record Pattern(List<ItemStack> grid, ItemStack result, ResourceLocation type, ResourceLocation recipeId) {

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
    final List<Pattern> history = new ArrayList<>(), favorites = new ArrayList<>();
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

    void favorite() {
        remember(favorites, Engine.result(this));
    }

    void craft(Player player, int times, boolean chain) {
        ItemStack output = Engine.result(this);
        if (!output.isEmpty() && Engine.craft(this, player, times, chain) > 0) remember(history, output);
    }

    private void remember(List<Pattern> list, ItemStack output) {
        if (output.isEmpty()) return;
        ResourceLocation selected = recipeId;
        if (selected == null) {
            var choices = Engine.choices(this);
            if (choices.isEmpty()) return;
            selected = choices.get(0);
        }
        ResourceLocation id = selected;
        list.removeIf(pattern -> type.equals(pattern.type()) && java.util.Objects.equals(id, pattern.recipeId()) && pattern.matches(grid));
        list.add(0, new Pattern(grid, output, type, id));
        if (list.size() > 64) list.remove(64);
        setChanged();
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
            list.add(entry);
        }
        return list;
    }

    private static void decode(ListTag list, List<Pattern> library) {
        library.clear();
        for (int i = 0; i < Math.min(64, list.size()); i++) {
            CompoundTag entry = list.getCompound(i);
            NonNullList<ItemStack> stacks = NonNullList.withSize(9, ItemStack.EMPTY);
            ContainerHelper.loadAllItems(entry, stacks);
            ItemStack output = ItemStack.of(entry.getCompound("Result"));
            if (!output.isEmpty()) library.add(new Pattern(stacks, output, readType(entry), readRecipe(entry)));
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
