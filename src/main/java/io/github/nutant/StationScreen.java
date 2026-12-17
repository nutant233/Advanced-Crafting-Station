package io.github.nutant;

import io.github.nutant.api.StationTypes;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;

import com.mojang.blaze3d.vertex.PoseStack;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static io.github.nutant.StationMenu.*;

public final class StationScreen extends AbstractContainerScreen<StationMenu> {

    private static final String[] TABS = { "buffer", "materials", "history", "favorites" };
    private static final String[] ACTIONS = { "once", "batch", "all", "chain", "clear", "save" };
    private static final String[] SOURCES = { "both", "favorites", "history" };
    private final Button[] tabs = new Button[4], actions = new Button[6];
    private static final int GRID_X = 178, GRID_Y = 23, RESULT_X = 266, RESULT_Y = 40;
    private Button typeButton, previousOutput, nextOutput;
    private Button browse, prev, next, reset, fluid, source;
    private EditBox range, amount, search;
    private Button filter;
    private String sentQuery = "", query = "";
    private int debounce, confirmTicks, lastTab = -1;

    private void sendSearch() {
        debounce = 0;
        if (!query.equals(sentQuery)) {
            RecipeTransfer.search(menu, query);
            sentQuery = query;
        }
    }

    private boolean searchPending() {
        return !query.equals(sentQuery) || menu.wide(QUERY_HASH) != query.strip().toLowerCase(Locale.ROOT).hashCode();
    }

    private void resetLibrary() {
        if (confirmTicks > 0) {
            send(RESET);
            confirmTicks = 0;
        } else confirmTicks = 60;
    }

    private int hoveredIcon;

    public StationScreen(StationMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 314;
        imageHeight = 220;
    }

    private static Component text(String key, Object... args) {
        return new net.minecraft.network.chat.TranslatableComponent("gui.advancedcraftingstation." + key, args);
    }

    private void send(int action) {
        minecraft.gameMode.handleInventoryButtonClick(menu.containerId, action);
    }

    private Button button(int x, int y, int w, Component label, Runnable press) {
        return addRenderableWidget(new Button(leftPos + x, topPos + y, w, 16, label, b -> press.run()));
    }

    private EditBox number(int y, String key, int field) {
        EditBox box = addRenderableWidget(new EditBox(font, leftPos + 239, topPos + y + 1, 48, 14, text(key)));
        box.setMaxLength(12);
        box.setFilter(s -> s.matches("[0-9.kK*]*"));

        box.setValue(Integer.toString(menu.value(field)));
        button(219, y, 17, new net.minecraft.network.chat.TextComponent("-"), () -> setNumber(field, menu.value(field) - 1));
        button(290, y, 17, new net.minecraft.network.chat.TextComponent("+"), () -> setNumber(field, menu.value(field) + 1));
        return box;
    }

    private void setNumber(int field, int number) {
        int n = Mth.clamp(number, 1, field == RANGE ? 16 : 4096);
        if (n == menu.value(field)) return;
        if (field == RANGE) send(RANGE_BASE + n);
        else {
            send(HIGH + (n - 1) / 64);
            send(LOW + (n - 1) % 64);
        }
    }

    private void commit(EditBox box, int field) {
        if (!box.isFocused()) return;
        try {
            double n = 1;
            for (String part : box.getValue().toLowerCase(Locale.ROOT).split("\\*", -1)) {
                n *= part.endsWith("k") ? Double.parseDouble(part.substring(0, part.length() - 1)) * 1000 : Double.parseDouble(part);
            }
            setNumber(field, (int) n);
        } catch (NumberFormatException ignored) {
            box.setValue(Integer.toString(menu.value(field)));
        }
        box.setFocus(false);
    }

    @Override
    protected void init() {
        super.init();
        for (int i = 0; i < tabs.length; i++) {
            int tab = i;
            tabs[i] = button(8 + i * 41, 23, 40, text(TABS[i]), () -> send(tab));
        }
        typeButton = button(252, 5, 56, new net.minecraft.network.chat.TextComponent(""), () -> send(CYCLE_TYPE));
        previousOutput = button(246, 41, 17, new net.minecraft.network.chat.TextComponent("<"), () -> send(PREVIOUS_RECIPE));
        nextOutput = button(287, 41, 17, new net.minecraft.network.chat.TextComponent(">"), () -> send(CYCLE_RECIPE));

        prev = button(8, 119, 18, new net.minecraft.network.chat.TextComponent("<"), () -> send(PREV));
        next = button(77, 119, 18, new net.minecraft.network.chat.TextComponent(">"), () -> send(NEXT));
        browse = button(99, 119, 71, text("browse"), () -> send(BROWSE));
        search = addRenderableWidget(new EditBox(font, leftPos + 8, topPos + 6, 99, 14, text("search")));
        search.setMaxLength(64);
        search.setValue(query);
        search.setSuggestion(query.isEmpty() ? text("search").getString() : null);
        search.setResponder(value -> {
            query = value;
            search.setSuggestion(value.isEmpty() ? text("search").getString() : null);
            debounce = 5;
            confirmTicks = 0;
        });
        filter = button(99, 119, 52, text("all_types"), () -> {
            confirmTicks = 0;
            send(FILTER);
        });
        reset = button(153, 119, 17, new net.minecraft.network.chat.TextComponent("×"), this::resetLibrary);
        for (int i = 0; i < actions.length; i++) {
            int action = ONCE + i;
            actions[i] = button(178 + i % 3 * 44, 77 + i / 3 * 18, 42, text(ACTIONS[i]), () -> send(action));
        }
        range = number(115, "range", RANGE);
        amount = number(134, "amount", AMOUNT);
        fluid = button(178, 154, 130, new net.minecraft.network.chat.TextComponent(""), () -> send(FLUID));

        source = button(178, 173, 130, new net.minecraft.network.chat.TextComponent(""), () -> send(SOURCE));
        updateControls();
    }

    private Component filterLabel() {
        return menu.value(FILTER_TYPE) == 0 ? text("all_types") : StationTypes.name(menu.type(FILTER_TYPE));
    }

    private void updateControls() {
        int tab = menu.value(TAB);
        typeButton.setMessage(StationTypes.name(menu.type(TYPE)));
        boolean canSwitch = menu.value(TYPE_COUNT) > 1;
        if (typeButton.active != canSwitch) {
            typeButton.active = canSwitch;

        }
        previousOutput.visible = nextOutput.visible = menu.value(OUTPUT_COUNT) > 1;
        for (int i = 0; i < tabs.length; i++) tabs[i].active = i != tab;
        for (int i = 0; i < actions.length; i++) actions[i].active = i == CLEAR - ONCE || !menu.icon(RESULT).isEmpty();
        prev.visible = next.visible = tab != BUFFER;
        prev.active = menu.page() > 0;
        next.active = menu.page() + 1 < menu.pages();
        if (lastTab != tab) {
            confirmTicks = 0;
            lastTab = tab;
        }
        boolean library = tab >= HISTORY;
        search.setVisible(library);
        if (!library && search.isFocused()) search.setFocus(false);
        reset.visible = filter.visible = library;
        if (library) {
            filter.setMessage(new net.minecraft.network.chat.TextComponent(font.plainSubstrByWidth(filterLabel().getString(), 46)));
            reset.active = query.isBlank() && menu.value(FILTER_TYPE) == 0 && !searchPending() && menu.wide(USED) > 0;
            reset.setMessage(new net.minecraft.network.chat.TextComponent(confirmTicks > 0 ? "!" : "×"));
        }
        browse.visible = tab == MATERIALS;
        browse.setMessage(text(switch (menu.value(MODE)) {
            case DIRECTORY -> "aggregate";
            case DETAIL -> "back";
            default -> "browse";
        }));
        if (menu.value(MODE) != AGGREGATE) tabs[MATERIALS].active = true;
        fluid.setMessage(text("fluid", new net.minecraft.network.chat.TranslatableComponent(menu.value(LIQUID) == 1 ? "options.on" : "options.off")));
        source.setMessage(text("source", text(SOURCES[menu.value(LIBRARY)])));
        if (!range.isFocused()) range.setValue(Integer.toString(menu.value(RANGE)));
        if (!amount.isFocused()) amount.setValue(Integer.toString(menu.value(AMOUNT)));
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        search.tick();
        if (confirmTicks > 0) confirmTicks--;
        if (menu.value(TAB) >= HISTORY && debounce > 0 && --debounce == 0) sendSearch();
        range.tick();
        amount.tick();
        updateControls();
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (search.isFocused()) {
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER || key == GLFW.GLFW_KEY_ESCAPE) {
                sendSearch();
                search.setFocus(false);
            } else search.keyPressed(key, scanCode, modifiers);
            return true;
        }
        if (range.isFocused() || amount.isFocused()) {
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                commit(range, RANGE);
                commit(amount, AMOUNT);
                return true;
            }
            if (key != GLFW.GLFW_KEY_ESCAPE) {
                (range.isFocused() ? range : amount).keyPressed(key, scanCode, modifiers);
                return true;
            }
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    private String capacity() {
        int limit = menu.wide(CAPACITY);
        return menu.wide(USED) + "/" + (limit == 0 ? "∞" : limit);
    }

    private String pageLabel() {
        return (menu.page() + 1) + "/" + menu.pages();
    }

    private int iconAt(int x, int y) {
        if (x >= GRID_X && x < GRID_X + 54 && y >= GRID_Y && y < GRID_Y + 54) {
            int i = (y - GRID_Y) / 18 * 3 + (x - GRID_X) / 18;
            return i < inputs(menu.type(TYPE)) ? i : -1;
        }
        if (x >= RESULT_X && x < RESULT_X + 18 && y >= RESULT_Y && y < RESULT_Y + 18) return RESULT;
        if (menu.value(TAB) != BUFFER && x >= 8 && x < 170 && y >= 45 && y < 117)
            return VIEW + (y - 45) / 18 * 9 + (x - 8) / 18;
        return -1;
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (!reset.visible || !reset.isMouseOver(x, y)) confirmTicks = 0;
        if (menu.value(TAB) >= HISTORY && search.isMouseOver(x, y) && button == 1) {
            search.setValue("");
            sendSearch();
            return true;
        }
        if (!search.isMouseOver(x, y) && search.isFocused()) {
            sendSearch();
            search.setFocus(false);
        }
        if (!range.isMouseOver(x, y)) commit(range, RANGE);
        if (!amount.isMouseOver(x, y)) commit(amount, AMOUNT);
        int i = iconAt((int) x - leftPos, (int) y - topPos);
        if (i == RESULT && menu.value(OUTPUT_COUNT) > 1 && button <= 1) {
            send(button == 0 ? CYCLE_RECIPE : PREVIOUS_RECIPE);
            return true;
        }
        if (i >= VIEW && menu.value(TAB) >= HISTORY) {
            if (searchPending() || menu.icon(i).isEmpty()) return true;
            if (menu.value(TAB) == FAVORITES && button == 0 && hasShiftDown()) {
                send(PIN_BASE + i - VIEW);
                return true;
            }
        }
        if (i >= 0) {
            if (button <= 1 && (i < 9 || i >= VIEW && (menu.value(TAB) >= HISTORY || menu.value(MODE) == DIRECTORY))) {
                minecraft.gameMode.handleInventoryMouseClick(menu.containerId, SIZE * 2 + i, button, ClickType.PICKUP, minecraft.player);
            }
            return true;
        }
        return super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double delta) {
        if (menu.value(OUTPUT_COUNT) > 1 && isHovering(RESULT_X, RESULT_Y, 18, 18, x, y)) {
            send(delta > 0 ? PREVIOUS_RECIPE : CYCLE_RECIPE);
            return true;
        }
        if (menu.value(TAB) != BUFFER && isHovering(8, 45, 162, 72, x, y)) {
            if ((delta > 0 && prev.active) || (delta < 0 && next.active)) send(delta > 0 ? PREV : NEXT);
            return true;
        }
        return super.mouseScrolled(x, y, delta);
    }

    private void cell(PoseStack g, int x, int y, int i) {
        fill(g, x, y, x + 18, y + 18, 0xffededed);
        fill(g, x, y, x + 17, y + 17, 0xff404040);
        fill(g, x + 1, y + 1, x + 17, y + 17, 0xff898989);
        if (i < 0) return;
        var stack = menu.icon(i);
        if (!stack.isEmpty()) {
            itemRenderer.renderAndDecorateItem(stack, leftPos + x + 1, topPos + y + 1);
            int count = menu.count(i);
            String label = count >= 1000000 ? count / 1000000 + "M" : count >= 1000 ? count / 1000 + "k" : Integer.toString(count);
            itemRenderer.renderGuiItemDecorations(font, stack, leftPos + x + 1, topPos + y + 1, count > 1 ? label : null);
        }
        if (i >= VIEW && menu.value(TAB) >= HISTORY && menu.value(PATTERN_TYPES + i - VIEW) < 0) {
            fill(g, x + 1, y + 1, x + 17, y + 17, 0x805c2020);
            font.draw(g, "!", x + 2, y + 2, 0xff9999);
        }
        if (i >= VIEW && menu.value(TAB) == FAVORITES && menu.pinned(i - VIEW)) {
            fill(g, x + 11, y + 1, x + 17, y + 6, 0xff664000);
            fill(g, x + 12, y + 2, x + 16, y + 5, 0xffffce3a);
            fill(g, x + 13, y + 5, x + 15, y + 8, 0xffffce3a);
        }
        if (hoveredIcon == i) fill(g, x + 1, y + 1, x + 17, y + 17, 0x60ffffff);
    }

    @Override
    protected void renderBg(PoseStack g, float partialTick, int mouseX, int mouseY) {
        hoveredIcon = iconAt(mouseX - leftPos, mouseY - topPos);
        g.pushPose();
        g.translate(leftPos, topPos, 0);
        fill(g, 0, 0, imageWidth, imageHeight, 0xff171717);
        fill(g, 1, 1, imageWidth - 1, imageHeight - 1, 0xff555555);
        fill(g, 1, 1, imageWidth - 3, imageHeight - 3, 0xffffffff);
        fill(g, 3, 3, imageWidth - 3, imageHeight - 3, 0xffc6c6c6);
        fill(g, 173, 6, 174, 214, 0xff888888);
        for (int i = 0; i < SIZE; i++) {
            cell(g, 8 + i % 9 * 18, 45 + i / 9 * 18, menu.value(TAB) == BUFFER ? -1 : VIEW + i);
            cell(g, 8 + i % 9 * 18, 137 + i / 9 * 18 + (i >= 27 ? 4 : 0), -1);
        }
        for (int i = 0; i < StationEntity.UPGRADE_COUNT; i++) {
            int x = UPGRADE_X + 18 * i;
            cell(g, x, UPGRADE_Y, -1);
            if (!menu.getSlot(UPGRADE + i).hasItem()) drawCenteredString(g, font, "+", x + 9, UPGRADE_Y + 5, 0xffffff);
        }
        int inputs = inputs(menu.type(TYPE));
        for (int i = 0; i < inputs; i++) cell(g, GRID_X + i % 3 * 18, GRID_Y + i / 3 * 18, i);
        cell(g, RESULT_X, RESULT_Y, RESULT);
        g.popPose();
    }

    @Override
    protected void renderLabels(PoseStack g, int mouseX, int mouseY) {
        Component heading = switch (menu.value(MODE)) {
            case DIRECTORY -> text("containers", menu.wide(CONTAINERS));
            case DETAIL -> menu.icon(HEADER).getHoverName();
            default -> title;
        };
        if (menu.value(TAB) >= HISTORY) {
            int limit = menu.wide(CAPACITY), used = menu.wide(USED);
            String value = capacity();
            font.draw(g, font.plainSubstrByWidth(value, 61), 110, 9, limit > 0 && used >= limit ? 0x922421 : 0x343434);
            if (menu.icon(VIEW).isEmpty()) drawCenteredString(g, font, text("no_matches"), 89, 76, 0xffffff);
        } else font.draw(g, font.plainSubstrByWidth(heading.getString(), 162), 8, 9, 0x343434);
        if (menu.value(MODE) != AGGREGATE && menu.icon(VIEW).isEmpty()) drawCenteredString(g, font, text("empty"), 89, 76, 0xffffff);
        if (menu.value(OUTPUT_COUNT) > 1) {
            drawCenteredString(g, font, (menu.value(OUTPUT) + 1) + "/" + menu.value(OUTPUT_COUNT), RESULT_X + 9, 62, 0xffffff);
        } else font.draw(g, "→", 245, 45, 0x343434);
        font.draw(g, text("range"), 179, 119, 0x343434);
        font.draw(g, text("amount"), 179, 138, 0x343434);
        if (menu.value(TAB) == BUFFER) font.draw(g, playerInventoryTitle, 8, 124, 0x343434);
        else drawCenteredString(g, font, font.plainSubstrByWidth(pageLabel(), 49), 51, 123, 0xffffff);
        font.draw(g, text("containers", menu.wide(CONTAINERS)), 179, 193, 0x343434);
        var missing = menu.icon(MISSING);
        Component status = menu.icon(RESULT).isEmpty() ? text("no_recipe") : missing.isEmpty() ? text("ready") : text("missing", missing.getHoverName());
        font.draw(g, font.plainSubstrByWidth(status.getString(), 128), 179, 204, missing.isEmpty() ? 0x343434 : 0x922421);
    }

    @Override
    public void render(PoseStack g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g);
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
        List<Component> lines = new ArrayList<>();
        if (hoveredIcon >= 0) {
            var stack = menu.icon(hoveredIcon);
            if (!stack.isEmpty()) {
                lines.addAll(getTooltipFromItem(stack));
                if (menu.count(hoveredIcon) > 1) lines.add(text("count", menu.count(hoveredIcon)));
            }
            if (hoveredIcon >= VIEW && menu.value(MODE) == DIRECTORY && !stack.isEmpty()) lines.add(text("inspect"));
            if (hoveredIcon < 9) {
                if (StationTypes.SMITHING.equals(menu.type(TYPE))) lines.add(text("smithing_" + hoveredIcon));
                lines.add(text("grid_tip"));
            }
            if (hoveredIcon == RESULT && menu.value(OUTPUT_COUNT) > 1) lines.add(text("cycle_output"));
            if (hoveredIcon >= VIEW && menu.value(TAB) >= HISTORY && !stack.isEmpty()) {
                int field = PATTERN_TYPES + hoveredIcon - VIEW;
                var name = StationTypes.name(menu.type(field));
                if (menu.value(field) == Short.MIN_VALUE) lines.add(text("unknown_type").copy().withStyle(net.minecraft.ChatFormatting.RED));
                else if (menu.value(field) < 0) lines.add(text("locked", name).copy().withStyle(net.minecraft.ChatFormatting.RED));
                else lines.add(text("pattern_type", name));
                boolean pinned = menu.pinned(hoveredIcon - VIEW);
                if (!pinned) lines.add(text(menu.value(field) < 0 ? "delete_tip" : "list_tip"));
                if (menu.value(TAB) == FAVORITES) {
                    lines.add(text(pinned ? "unpin" : "pin").copy().withStyle(net.minecraft.ChatFormatting.GOLD));
                    if (pinned) lines.add(text("protected"));
                }
            }
        } else if (menu.value(TAB) >= HISTORY && isHovering(8, 6, 99, 14, mouseX, mouseY)) {
            lines.add(text("search_tip"));
        } else if (menu.value(TAB) >= HISTORY && isHovering(109, 6, 61, 14, mouseX, mouseY)) {
            lines.add(text("capacity", capacity()));
        } else if (filter.visible && filter.isMouseOver(mouseX, mouseY)) {
            lines.add(text("filter_tip", filterLabel()));
        } else if (reset.visible && reset.isMouseOver(mouseX, mouseY)) {
            lines.add(text(!reset.active ? "reset_blocked" : confirmTicks > 0 ? "confirm" : "reset_tip"));
        } else if (menu.value(TAB) != BUFFER && isHovering(27, 119, 49, 16, mouseX, mouseY)) {
            lines.add(new net.minecraft.network.chat.TextComponent(pageLabel()));
        } else if (hoveredSlot != null && hoveredSlot.index >= UPGRADE && hoveredSlot.index < UPGRADE_END && !hoveredSlot.hasItem()) {
            lines.add(text("upgrade_tip"));
        } else if (menu.value(MODE) == DETAIL && isHovering(8, 6, 162, 15, mouseX, mouseY)) {
            lines.add(menu.icon(HEADER).getHoverName());
        } else if (isHovering(178, 201, 130, 12, mouseX, mouseY)) {
            for (int i = MISSING; i < VIEW && !menu.icon(i).isEmpty(); i++) {
                lines.add(text("missing", menu.icon(i).getHoverName()).copy().append(" × " + menu.count(i)));
            }
        }
        if (typeButton.isMouseOver(mouseX, mouseY)) lines.add(text(typeButton.active ? "switch_type" : "upgrade_tip"));
        if (range.isMouseOver(mouseX, mouseY) || amount.isMouseOver(mouseX, mouseY)) lines.add(text("number_tip"));
        if (fluid.isMouseOver(mouseX, mouseY)) lines.add(text("fluid_tip"));
        if (!lines.isEmpty()) renderComponentTooltip(g, lines, mouseX, mouseY);
    }
}
