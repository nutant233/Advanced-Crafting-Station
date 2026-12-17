package io.github.nutant;

import io.github.nutant.api.StationTypes;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.items.SlotItemHandler;

import java.util.List;

public final class StationMenu extends AbstractContainerMenu {

    static final int BUFFER = 0, MATERIALS = 1, HISTORY = 2, FAVORITES = 3;
    static final int ONCE = 4, BATCH = 5, ALL = 6, CHAIN = 7, CLEAR = 8, SAVE = 9,
            FLUID = 10, SOURCE = 11, PREV = 12, NEXT = 13, RESET = 14;
    // The vanilla button packet carries one signed byte. Encode a batch size in two base-64 digits.
    static final int RANGE_BASE = 15, HIGH = 32, LOW = 96;
    static final int RANGE = 0, AMOUNT = 1, LIQUID = 2, LIBRARY = 3, TAB = 4, PAGE = 5,
            PAGES = 6, CONTAINERS = 7, MODE = 9, TYPE = 10, TYPE_COUNT = 11, OUTPUT = 12, OUTPUT_COUNT = 13, PATTERN_TYPES = 14;
    static final int GRID = 0, RESULT = 9, MISSING = 10, VIEW = 19, SIZE = 36;
    static final int BROWSE = 160, CYCLE_TYPE = 161, CYCLE_RECIPE = 162, PREVIOUS_RECIPE = 163;
    static final int AGGREGATE = 0, DIRECTORY = 1, DETAIL = 2, HEADER = VIEW + SIZE;
    static final int FILTER = 164, PIN_BASE = 165;
    static final int PINS = PATTERN_TYPES + SIZE, USED = PINS + 3, CAPACITY = USED + 2,
            FILTER_TYPE = CAPACITY + 2, PAGE_HIGH = FILTER_TYPE + 1, PAGES_HIGH = PAGE_HIGH + 1;
    static final int QUERY_HASH = PAGES_HIGH + 1, COUNTS = QUERY_HASH + 2, UPGRADE = SIZE * 2 + HEADER + 1;
    static final int UPGRADE_END = UPGRADE + StationEntity.UPGRADE_COUNT;
    static final int UPGRADE_X = 178, UPGRADE_Y = 5;
    private final SimpleContainer icons = new SimpleContainer(HEADER + 1);
    private StorageView storage;
    private net.minecraft.core.BlockPos selected;
    private int directoryPage;
    private final ContainerData data = new SimpleContainerData(COUNTS + icons.getContainerSize() * 2);
    private final StationEntity station;
    private final Player owner;
    private int highDigit;
    private long nextPreview;
    private Engine.Preview preview;

    public StationMenu(int id, Inventory inventory, FriendlyByteBuf buf) {
        this(id, inventory, (StationEntity) inventory.player.level.getBlockEntity(buf.readBlockPos()));
    }

    public StationMenu(int id, Inventory inventory, StationEntity station) {
        super(StationMod.MENU.get(), id);
        owner = inventory.player;
        this.station = station;
        var buffer = owner.level.isClientSide ? new ItemStackHandler(SIZE) : station.buffer;
        for (int i = 0; i < SIZE; i++) {
            addSlot(new SlotItemHandler(buffer, i, 9 + i % 9 * 18, 46 + i / 9 * 18) {

                @Override
                public boolean isActive() {
                    return value(TAB) == BUFFER;
                }

                @Override
                public boolean mayPickup(Player player) {
                    return isActive() && super.mayPickup(player);
                }

                @Override
                public boolean mayPlace(ItemStack stack) {
                    return isActive() && super.mayPlace(stack);
                }
            });
        }
        for (int i = 0; i < SIZE; i++) {
            addSlot(new Slot(inventory, (i + 9) % SIZE, 9 + i % 9 * 18, 138 + i / 9 * 18 + (i >= 27 ? 4 : 0)));
        }
        // Inactive slots carry snapshots only. Never expose them to vanilla pickup, drag or quick-move.
        for (int i = 0; i < icons.getContainerSize(); i++) {
            addSlot(new Slot(icons, i, -1000, -1000) {

                @Override
                public boolean isActive() {
                    return false;
                }

                @Override
                public boolean mayPickup(Player player) {
                    return false;
                }

                @Override
                public boolean mayPlace(ItemStack stack) {
                    return false;
                }
            });
        }
        // Keep the original ghost indices stable; upgrade slots follow all ghost slots.
        var upgrade = owner.level.isClientSide ? new ItemStackHandler(StationEntity.UPGRADE_COUNT) : station.upgrade;
        for (int i = 0; i < StationEntity.UPGRADE_COUNT; i++) addSlot(new SlotItemHandler(upgrade, i, UPGRADE_X + 18 * i + 1, UPGRADE_Y + 1) {

            @Override
            public boolean mayPlace(ItemStack stack) {
                return StationTypes.unlocked(stack).size() > 1 && super.mayPlace(stack);
            }

            @Override
            public int getMaxStackSize() {
                return 1;
            }

            @Override
            public int getMaxStackSize(ItemStack stack) {
                return 1;
            }
        });
        addDataSlots(data);
        if (!owner.level.isClientSide) refresh();
    }

    public StationEntity station() {
        return station;
    }

    int value(int index) {
        return data.get(index);
    }

    ItemStack icon(int index) {
        return icons.getItem(index);
    }

    int count(int index) {
        return wide(COUNTS + index * 2);
    }

    int wide(int index) {
        return (value(index) & 0xffff) | (value(index + 1) << 16);
    }

    private void putWide(int index, int number) {
        data.set(index, number & 0xffff);
        data.set(index + 1, number >>> 16);
    }

    private void show(int index, ItemStack stack) {
        putWide(COUNTS + index * 2, stack.getCount());
        icons.setItem(index, stack.isEmpty() ? ItemStack.EMPTY : Legacy.copy(stack, 1));
    }

    final LibrarySearch librarySearch = new LibrarySearch();
    private String query = "";
    private final it.unimi.dsi.fastutil.ints.IntArrayList filtered = new it.unimi.dsi.fastutil.ints.IntArrayList();
    private int indexedTab = -1, indexedRevision;
    private boolean filtering;

    int page() {
        return (value(PAGE) & 0xffff) | (value(PAGE_HIGH) << 16);
    }

    int pages() {
        return (value(PAGES) & 0xffff) | (value(PAGES_HIGH) << 16);
    }

    boolean pinned(int cell) {
        return cell >= 0 && cell < SIZE && (value(PINS + cell / 16) & (1 << (cell % 16))) != 0;
    }

    public void search(Player player, String text) {
        if (player != owner || player.level.isClientSide || !stillValid(player) || text.length() > 64 || value(TAB) < HISTORY) return;
        query = text.strip().toLowerCase(java.util.Locale.ROOT);
        putWide(QUERY_HASH, query.hashCode());
        indexedTab = -1;
        data.set(PAGE, 0);
        updatePage();
    }

    // Only the server holds the search index. An unfiltered library can be paged directly.
    private int librarySize() {
        var library = patterns();
        putWide(USED, library.size());
        putWide(CAPACITY, value(TAB) == FAVORITES ? LibraryConfig.favorites() : LibraryConfig.history());
        if (indexedTab != value(TAB) || indexedRevision != library.revision()) {
            indexedTab = value(TAB);
            indexedRevision = library.revision();
            filtered.clear();
            var filter = value(FILTER_TYPE) == 0 ? null : type(FILTER_TYPE);
            filtering = filter != null || !query.isEmpty();
            if (filtering) {
                for (int i = 0; i < library.size(); i++) {
                    var pattern = library.get(i);
                    if (filter != null && !filter.equals(pattern.type())) continue;
                    if (query.isEmpty() || librarySearch.matches(pattern.result(), query)) filtered.add(i);
                }
            }
        }
        return filtering ? filtered.size() : library.size();
    }

    private int visibleIndex(int cell) {
        if (indexedTab != value(TAB) || indexedRevision != patterns().revision()) {
            // A different viewer modified the library since this page was displayed.
            updatePage();
            return -1;
        }
        int n = value(PAGE) * SIZE + cell;
        if (n < 0 || n >= (filtering ? filtered.size() : patterns().size())) return -1;
        return filtering ? filtered.getInt(n) : n;
    }

    private PatternLibrary patterns() {
        return value(TAB) == FAVORITES ? station.favorites : station.history;
    }

    // Signed one-based type indices: a negative value marks a locked pattern.
    private static int encodeType(ResourceLocation type) {
        return StationTypes.ids().indexOf(type) + 1;
    }

    ResourceLocation type(int field) {
        int index = Math.abs(value(field)) - 1;
        var types = StationTypes.ids();
        return index >= 0 && index < types.size() ? types.get(index) : StationTypes.CRAFTING;
    }

    static int inputs(ResourceLocation type) {
        if (StationTypes.STONECUTTING.equals(type)) return 1;
        if (StationTypes.SMITHING.equals(type)) return 2;
        return 9;
    }

    private List<ResourceLocation> unlocked = List.of(StationTypes.CRAFTING);

    private List<ResourceLocation> workbenchChoices = List.of();
    private long recheckChoices;

    // Inventory refreshes do not normally change the matching workbench recipes.
    // Reuse the previous ghost grid and periodically recheck for data pack changes.
    private List<ResourceLocation> displayedChoices() {
        if (!StationTypes.CRAFTING.equals(station.type)) {
            recheckChoices = 0;
            return Engine.choices(station);
        }
        long now = owner.level.getGameTime();
        boolean changed = now >= recheckChoices;
        for (int i = 0; !changed && i < 9; i++) changed = !ItemStack.matches(icon(GRID + i), station.grid.get(i));
        if (changed) {
            workbenchChoices = Engine.choices(station);
            recheckChoices = now + 100;
        }
        return workbenchChoices;
    }

    public void refresh() {
        if (owner.level.isClientSide || !stillValid(owner)) return;
        storage = value(MODE) == AGGREGATE ? null : new StorageView(selected);
        preview = Engine.preview(station, owner, storage);
        if (storage != null) {
            storage.links.sort(java.util.Comparator.comparing(StorageView.Link::pos));
            if (selected != null && storage.title.isEmpty()) {
                selected = null;
                data.set(MODE, DIRECTORY);
                data.set(PAGE, directoryPage);
            }
        }
        show(HEADER, storage == null ? ItemStack.EMPTY : storage.title);
        nextPreview = owner.level.getGameTime() + 10;
        data.set(RANGE, station.range);
        data.set(AMOUNT, station.amount);
        data.set(LIQUID, station.fluid ? 1 : 0);
        data.set(LIBRARY, station.source);
        unlocked = station.unlockedTypes();
        data.set(TYPE, encodeType(station.type));
        data.set(TYPE_COUNT, unlocked.size());
        var choices = displayedChoices();
        data.set(OUTPUT_COUNT, choices.size());
        data.set(OUTPUT, station.recipeId == null ? 0 : Math.max(0, choices.indexOf(station.recipeId)));
        putWide(CONTAINERS, preview.containers());
        show(RESULT, preview.result());
        for (int i = 0; i < 9; i++) {
            show(GRID + i, station.grid.get(i));
            show(MISSING + i, i < preview.missing().size() ? preview.missing().get(i) : ItemStack.EMPTY);
        }
        updatePage();
    }

    private void updatePage() {
        int tab = value(TAB);
        boolean directory = value(MODE) == DIRECTORY;
        var materials = value(MODE) == DETAIL ? storage.contents : preview.materials();
        int size = directory ? storage.links.size() : tab == BUFFER ? 0 : tab == MATERIALS ? materials.size() : librarySize();
        int pages = 1 + Math.max(0, size - 1) / SIZE;
        data.set(PAGES, pages);
        data.set(PAGES_HIGH, pages >>> 16);
        data.set(PAGE, Mth.clamp(value(PAGE), 0, pages - 1));
        data.set(PAGE_HIGH, value(PAGE) >>> 16);
        long pins = 0;
        for (int i = 0; i < SIZE; i++) {
            int n = value(PAGE) * SIZE + i;
            int patternType = 0;
            ItemStack display = ItemStack.EMPTY;
            if (n >= 0 && n < size) {
                if (tab >= HISTORY) {
                    var pattern = patterns().get(filtering ? filtered.getInt(n) : n);
                    var type = pattern.type();
                    patternType = encodeType(type);
                    if (!unlocked.contains(type)) patternType = patternType == 0 ? Short.MIN_VALUE : -patternType;
                    if (pattern.pinned()) pins |= 1L << i;
                    display = pattern.result();
                } else display = directory ? storage.links.get(n).icon() : materials.get(n);
            }
            data.set(PATTERN_TYPES + i, patternType);
            show(VIEW + i, display);
        }
        for (int part = 0; part < 3; part++) data.set(PINS + part, (int) (pins >>> (part * 16)) & 0xffff);
    }

    @Override
    public void broadcastChanges() {
        if (!owner.level.isClientSide && owner.level.getGameTime() >= nextPreview) refresh();
        super.broadcastChanges();
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (player != owner || player.level.isClientSide || !stillValid(player)) return false;
        id &= 255;
        if (id == FILTER && value(TAB) >= HISTORY) {
            data.set(FILTER_TYPE, (value(FILTER_TYPE) + 1) % (StationTypes.ids().size() + 1));
            indexedTab = -1;
            data.set(PAGE, 0);
            updatePage();
            return true;
        }
        if (id >= PIN_BASE && id < PIN_BASE + SIZE && value(TAB) == FAVORITES) {
            int index = visibleIndex(id - PIN_BASE);
            if (index < 0) return false;
            boolean pin = !patterns().get(index).pinned();
            station.togglePin(index);
            if (pin) data.set(PAGE, 0);
            updatePage();
            return true;
        }
        if (id == BROWSE && value(TAB) == MATERIALS) {
            int mode = value(MODE);
            selected = null;
            data.set(MODE, mode == DIRECTORY ? AGGREGATE : DIRECTORY);
            data.set(PAGE, mode == DETAIL ? directoryPage : 0);
            refresh();
            return true;
        }
        if (id <= FAVORITES || id == NEXT || id == PREV) {
            if (id <= FAVORITES) {
                selected = null;
                data.set(MODE, AGGREGATE);
                data.set(TAB, id);
                data.set(PAGE, 0);
            } else data.set(PAGE, value(PAGE) + (id == NEXT ? 1 : -1));
            updatePage();
            return true;
        }
        if (id >= HIGH && id < LOW) {
            highDigit = id - HIGH;
            return true;
        }
        if (id >= LOW && id < LOW + 64) station.amount = highDigit * 64 + id - LOW + 1;
        else if (id > RANGE_BASE && id <= RANGE_BASE + 16) station.range = id - RANGE_BASE;
        else switch (id) {
            case ONCE -> station.craft(player, 1, false);
            case BATCH -> station.craft(player, station.amount, false);
            case ALL -> station.craft(player, -1, false);
            case CHAIN -> station.craft(player, station.amount, true);
            case CLEAR -> {
                station.grid.clear();
                station.recipeId = null;
            }
            case CYCLE_TYPE -> {
                var types = station.unlockedTypes();
                if (types.size() < 2) return false;
                station.type = types.get((types.indexOf(station.type) + 1) % types.size());
                station.recipeId = null;
                for (int i = inputs(station.type); i < station.grid.size(); i++) station.grid.set(i, ItemStack.EMPTY);
            }
            case CYCLE_RECIPE, PREVIOUS_RECIPE -> {
                if (!station.unlocked(station.type)) return false;
                var options = Engine.choices(station);
                if (options.size() < 2) return false;
                int current = station.recipeId == null ? 0 : Math.max(0, options.indexOf(station.recipeId));
                station.recipeId = options.get(Math.floorMod(current + (id == CYCLE_RECIPE ? 1 : -1), options.size()));
            }
            case SAVE -> {
                if (!station.favorite()) player.displayClientMessage(new net.minecraft.network.chat.TranslatableComponent("gui.advancedcraftingstation.full"), true);
            }
            case FLUID -> station.fluid = !station.fluid;
            case SOURCE -> station.source = (station.source + 1) % 3;
            case RESET -> {
                if (value(TAB) < HISTORY || filtering || indexedRevision != patterns().revision()) return false;
                var library = patterns();
                if (!library.isEmpty() && library.get(0).pinned()) {
                    while (!library.get(library.size() - 1).pinned()) library.remove(library.size() - 1);
                } else library.clear();
            }
            default -> {
                return false;
            }
        }
        station.setChanged();
        refresh();
        return true;
    }

    @Override
    public void clicked(int slot, int button, ClickType type, Player player) {
        if (slot < SIZE * 2 || slot >= UPGRADE && slot < UPGRADE_END) {
            if (slot < 0 || slot >= SIZE || value(TAB) == BUFFER) super.clicked(slot, button, type, player);
            if (!player.level.isClientSide && (slot >= UPGRADE && slot < UPGRADE_END || type == ClickType.QUICK_MOVE || type == ClickType.QUICK_CRAFT)) refresh();
            return;
        }
        if (player != owner || player.level.isClientSide || !stillValid(player) || type != ClickType.PICKUP || button < 0 || button > 1)
            return;
        int i = slot - SIZE * 2;
        if (i < 9) {
            if (i >= inputs(station.type)) return;
            station.recipeId = null;
            station.grid.set(i, button == 1 || getCarried().isEmpty() ? ItemStack.EMPTY : Legacy.copy(getCarried(), 1));
        } else if (i >= VIEW && i < VIEW + SIZE && value(MODE) == DIRECTORY) {
            int n = value(PAGE) * SIZE + i - VIEW;
            if (button != 0 || n >= storage.links.size()) return;
            selected = storage.links.get(n).pos();
            directoryPage = value(PAGE);
            data.set(PAGE, 0);
            data.set(MODE, DETAIL);
            refresh();
            return;
        } else if (i >= VIEW && i < VIEW + SIZE && value(TAB) >= HISTORY) {
            int n = visibleIndex(i - VIEW);
            if (n < 0) return;
            var pattern = patterns().get(n);
            if (button == 1) {
                if (pattern.pinned()) {
                    player.displayClientMessage(new net.minecraft.network.chat.TranslatableComponent("gui.advancedcraftingstation.protected"), true);
                    return;
                }
                patterns().remove(n);
            } else {
                if (!station.unlocked(pattern.type())) {
                    player.displayClientMessage(new net.minecraft.network.chat.TranslatableComponent("gui.advancedcraftingstation.locked", StationTypes.name(pattern.type())), true);
                    refresh();
                    return;
                }
                station.type = pattern.type();
                station.recipeId = pattern.recipeId();
                for (int cell = 0; cell < 9; cell++) station.grid.set(cell, pattern.grid().get(cell).copy());
            }
        } else return;
        station.setChanged();
        refresh();
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= SIZE * 2 && (index < UPGRADE || index >= UPGRADE_END)) return ItemStack.EMPTY;
        Slot slot = getSlot(index);
        if (!slot.mayPickup(player) || !slot.hasItem()) return ItemStack.EMPTY;
        var stack = slot.getItem();
        var before = stack.copy();
        boolean moved;
        int target = -1;
        if (index >= SIZE && index < SIZE * 2) {
            for (int i = UPGRADE; i < UPGRADE_END; i++) {
                if (!getSlot(i).hasItem() && getSlot(i).mayPlace(stack)) {
                    target = i;
                    break;
                }
            }
        }
        boolean install = target >= 0;
        if (index < SIZE || index >= UPGRADE) moved = moveItemStackTo(stack, SIZE, SIZE * 2, true);
        else if (install) moved = moveItemStackTo(stack, target, target + 1, false);
        else if (value(TAB) == BUFFER) moved = moveItemStackTo(stack, 0, SIZE, false);
        else if (index < SIZE + 27) moved = moveItemStackTo(stack, SIZE + 27, SIZE * 2, false);
        else moved = moveItemStackTo(stack, SIZE, SIZE + 27, false);
        if (!moved) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.set(ItemStack.EMPTY);
        else slot.setChanged();
        slot.onTake(player, stack);
        if (!player.level.isClientSide) station.setChanged();
        // Stop vanilla's repeat loop from moving the rest of a stack to the buffer.
        return install && !stack.isEmpty() ? ItemStack.EMPTY : before;
    }

    @Override
    public boolean stillValid(Player player) {
        return station != null && !station.isRemoved() && player.level.getBlockEntity(station.getBlockPos()) == station && player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(station.getBlockPos())) <= 64;
    }
}
