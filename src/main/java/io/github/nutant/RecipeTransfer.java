package io.github.nutant;

import io.github.nutant.api.StationTypes;

import net.minecraft.core.NonNullList;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.TransientCraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import io.netty.buffer.Unpooled;

public final class RecipeTransfer {

    private record Request(int menu, ResourceLocation recipe) implements CustomPacketPayload {

        static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(StationMod.ID, "transfer"));
        static final StreamCodec<FriendlyByteBuf, Request> CODEC = StreamCodec.of(
                (buf, msg) -> buf.writeVarInt(msg.menu).writeResourceLocation(msg.recipe),
                buf -> new Request(buf.readVarInt(), buf.readResourceLocation()));

        @Override
        public Type<Request> type() {
            return TYPE;
        }
    }

    private record Search(int menu, String query, long[] names) implements CustomPacketPayload {

        static Search read(FriendlyByteBuf buf) {
            int menu = buf.readVarInt();
            String query = buf.readUtf(64);
            int size = buf.readVarInt();
            if (size < 0 || size > LibrarySearch.WORDS) throw new IllegalArgumentException("Invalid search mask length");
            long[] names = new long[size];
            for (int i = 0; i < size; i++) names[i] = buf.readLong();
            return new Search(menu, query, names);
        }

        void write(FriendlyByteBuf buf) {
            buf.writeVarInt(menu).writeUtf(query, 64).writeLongArray(names);
        }

        void apply(net.minecraft.world.entity.player.Player player) {
            if (player == null || player.isSpectator() || !(player.containerMenu instanceof StationMenu current) || current.containerId != menu || !current.stillValid(player)) return;
            current.librarySearch.update(query, names);
            current.search(player, query);
        }

        static final Type<Search> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(StationMod.ID, "search"));
        static final StreamCodec<FriendlyByteBuf, Search> CODEC = StreamCodec.of((buf, msg) -> msg.write(buf), Search::read);

        @Override
        public Type<Search> type() {
            return TYPE;
        }
    }

    public static void search(StationMenu menu, String query) {
        if (query.length() <= 64) PacketDistributor.sendToServer(new Search(menu.containerId, query, LibrarySearch.localNames(query)));
    }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(Search.TYPE, Search.CODEC, (msg, context) -> msg.apply(context.player()));
        event.registrar("1").playToServer(Request.TYPE, Request.CODEC, (msg, context) -> {
            var player = context.player();
            if (!player.isSpectator() && player.containerMenu instanceof StationMenu menu && menu.containerId == msg.menu && menu.stillValid(player)) apply(menu, msg.recipe);
        });
    }

    public static void send(StationMenu menu, ResourceLocation recipeId) {
        if (recipeId != null) PacketDistributor.sendToServer(new Request(menu.containerId, recipeId));
    }

    public static ResourceLocation typeOf(Recipe<?> recipe) {
        if (recipe instanceof CraftingRecipe && !recipe.isSpecial() && recipe.canCraftInDimensions(3, 3)) return StationTypes.CRAFTING;
        if (recipe instanceof StonecutterRecipe) return StationTypes.STONECUTTING;
        if (recipe instanceof SmithingRecipe && (recipe.getSerializer() == RecipeSerializer.SMITHING_TRANSFORM || recipe.getSerializer() == RecipeSerializer.SMITHING_TRIM)) return StationTypes.SMITHING;
        return null;
    }

    // Vanilla smithing recipes expose predicates, not their three ingredient lists.
    // Both vanilla codecs write template, base and addition first, in that order.
    private static NonNullList<Ingredient> ingredients(Recipe<?> recipe, net.minecraft.core.RegistryAccess access) {
        if (recipe instanceof SmithingTransformRecipe transform) return smithingInputs(RecipeSerializer.SMITHING_TRANSFORM, transform, access);
        if (recipe instanceof SmithingTrimRecipe trim) return smithingInputs(RecipeSerializer.SMITHING_TRIM, trim, access);
        return recipe.getIngredients();
    }

    private static <T extends Recipe<?>> NonNullList<Ingredient> smithingInputs(RecipeSerializer<T> serializer, T recipe, net.minecraft.core.RegistryAccess access) {
        var buf = new net.minecraft.network.RegistryFriendlyByteBuf(Unpooled.buffer(), access);
        try {
            serializer.streamCodec().encode(buf, recipe);
            var result = NonNullList.<Ingredient>create();
            for (int i = 0; i < 3; i++) result.add(Ingredient.CONTENTS_STREAM_CODEC.decode(buf));
            return result;
        } finally {
            buf.release();
        }
    }

    static boolean apply(StationMenu menu, ResourceLocation id) {
        var station = menu.station();
        var level = station.getLevel();
        if (level == null || level.isClientSide) return false;
        var recipe = level.getRecipeManager().byKey(id).map(RecipeHolder::value).orElse(null);
        if (recipe == null) return false;
        ResourceLocation type = typeOf(recipe);
        if (type == null || !station.unlocked(type)) return false;
        var ingredients = ingredients(recipe, level.registryAccess());
        int width = recipe instanceof ShapedRecipe shaped ? shaped.getWidth() : 3;
        if (width < 1 || width > 3 || ingredients.isEmpty() || ingredients.size() > width * 3) return false;
        var items = NonNullList.withSize(9, ItemStack.EMPTY);
        for (int i = 0; i < ingredients.size(); i++) {
            var ingredient = ingredients.get(i);
            if (ingredient.isEmpty()) continue;
            var options = ingredient.getItems();
            if (options.length == 0) return false;
            items.set(i / width * 3 + i % width, options[0].copyWithCount(1));
        }
        var test = new TransientCraftingContainer(menu, 3, 3, items);
        var matches = StationTypes.find(type, level, test, id);
        if (matches.isEmpty() || !matches.get(0).matches(level, test) || matches.get(0).assemble(level, test).isEmpty()) return false;
        station.type = type;
        station.recipeId = id;
        for (int i = 0; i < 9; i++) station.grid.set(i, items.get(i));
        station.setChanged();
        menu.refresh();
        menu.broadcastChanges();
        return true;
    }
}
