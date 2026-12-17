package io.github.nutant;

import io.github.nutant.api.StationTypes;

import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.Containers;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.neoforge.items.ItemStackHandler;

import java.util.ArrayList;
import java.util.List;

record Pattern(List<ItemStack> grid, ItemStack result, Identifier type, Identifier recipeId) {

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

    Identifier type = StationTypes.CRAFTING;
    Identifier recipeId;
    static final int UPGRADE_COUNT = 4;
    final ItemStackHandler upgrade = new ItemStackHandler(UPGRADE_COUNT) {

        @Override
        public void setSize(int ignored) {
            super.setSize(UPGRADE_COUNT);
        }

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

    boolean unlocked(Identifier id) {
        if (StationTypes.CRAFTING.equals(id)) return true;
        for (int i = 0; i < UPGRADE_COUNT; i++) {
            var stack = upgrade.getStackInSlot(i);
            if (!stack.isEmpty() && StationTypes.unlocked(id, stack)) return true;
        }
        return false;
    }

    List<Identifier> unlockedTypes() {
        var types = new ArrayList<Identifier>();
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
        public void setSize(int ignored) {
            super.setSize(36);
        }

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
        Identifier selected = recipeId;
        if (selected == null) {
            var choices = Engine.choices(this);
            if (choices.isEmpty()) return;
            selected = choices.get(0);
        }
        Identifier id = selected;
        list.removeIf(pattern -> type.equals(pattern.type()) && java.util.Objects.equals(id, pattern.recipeId()) && pattern.matches(grid));
        list.add(0, new Pattern(grid, output, type, id));
        if (list.size() > 64) list.remove(64);
        setChanged();
    }

    private static void saveSelection(ValueOutput out, Identifier type, Identifier recipe) {
        out.store("Type", Identifier.CODEC, type);
        if (recipe != null) out.store("Recipe", Identifier.CODEC, recipe);
    }

    private static void encode(ValueOutput.ValueOutputList list, List<Pattern> library) {
        for (Pattern pattern : library) {
            var entry = list.addChild();
            NonNullList<ItemStack> stacks = NonNullList.create();
            stacks.addAll(pattern.grid());
            ContainerHelper.saveAllItems(entry, stacks);
            entry.store("Result", ItemStack.CODEC, pattern.result());
            saveSelection(entry, pattern.type(), pattern.recipeId());
        }
    }

    private static void decode(ValueInput.ValueInputList list, List<Pattern> library) {
        library.clear();
        for (var entry : list) {
            if (library.size() >= 64) break;
            var result = entry.read("Result", ItemStack.CODEC).orElse(ItemStack.EMPTY);
            if (result.isEmpty()) continue;
            var stacks = NonNullList.withSize(9, ItemStack.EMPTY);
            ContainerHelper.loadAllItems(entry, stacks);
            library.add(new Pattern(stacks, result, entry.read("Type", Identifier.CODEC).orElse(StationTypes.CRAFTING), entry.read("Recipe", Identifier.CODEC).orElse(null)));
        }
    }

    @Override
    protected void saveAdditional(ValueOutput out) {
        super.saveAdditional(out);
        ContainerHelper.saveAllItems(out, grid);
        saveSelection(out, type, recipeId);
        upgrade.serialize(out.child("Upgrades"));
        buffer.serialize(out.child("Buffer"));
        encode(out.childrenList("History"), history);
        encode(out.childrenList("Favorites"), favorites);
        out.putInt("Range", range);
        out.putInt("Amount", amount);
        out.putInt("Source", source);
        out.putBoolean("Fluid", fluid);
    }

    @Override
    protected void loadAdditional(ValueInput in) {
        super.loadAdditional(in);
        upgrade.deserialize(in.childOrEmpty("Upgrades"));
        buffer.deserialize(in.childOrEmpty("Buffer"));
        grid.clear();
        ContainerHelper.loadAllItems(in, grid);
        type = in.read("Type", Identifier.CODEC).orElse(StationTypes.CRAFTING);
        recipeId = in.read("Recipe", Identifier.CODEC).orElse(null);
        validateType();
        decode(in.childrenListOrEmpty("History"), history);
        decode(in.childrenListOrEmpty("Favorites"), favorites);
        range = Mth.clamp(in.getIntOr("Range", 2), 1, 16);
        amount = Mth.clamp(in.getIntOr("Amount", 1), 1, 4096);
        source = Mth.clamp(in.getIntOr("Source", 0), 0, 2);
        fluid = in.getBooleanOr("Fluid", false);
    }

    @Override
    public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        super.preRemoveSideEffects(pos, state);
        if (level == null || level.isClientSide()) return;
        drop(pos, upgrade);
        drop(pos, buffer);
    }

    private void drop(BlockPos pos, ItemStackHandler handler) {
        for (int i = 0; i < handler.getSlots(); i++) Containers.dropItemStack(level, pos.getX(), pos.getY(), pos.getZ(), handler.extractItem(i, Integer.MAX_VALUE, false));
    }
}
