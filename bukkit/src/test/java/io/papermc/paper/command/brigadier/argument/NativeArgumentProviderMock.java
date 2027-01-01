package io.papermc.paper.command.brigadier.argument;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import io.papermc.paper.command.brigadier.argument.resolvers.BlockPositionResolver;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.inventory.ItemStack;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * Adds argument types to MockBukkit that it does not implement. Paper finds this class as a service, which is why it is
 * in Paper's package.
 */
public final class NativeArgumentProviderMock extends VanillaArgumentProviderMock {

    /** True while a bootstrapper runs: there are no registries yet, so Paper cannot build some of the types. */
    public static boolean withoutRegistries;

    @Override
    public ArgumentType<GameMode> gameMode() {
        List<GameMode> modes = Arrays.asList(GameMode.values());
        return new NativeType<>(
                name -> modes.stream().filter(mode -> nameOf(mode).equals(name)).findFirst().orElse(null),
                modes.stream().map(NativeArgumentProviderMock::nameOf).toList()
        );
    }

    @Override
    public ArgumentType<World> world() {
        return new NativeType<>(key -> Bukkit.getWorld(NamespacedKey.fromString(key)), List.of("minecraft:overworld"));
    }

    @Override
    public ArgumentType<ItemStack> itemStack() {
        if (withoutRegistries) {
            throw new IllegalStateException("the build context hasn't been set yet");
        }
        return new NativeType<>(key -> new ItemStack(Material.matchMaterial(key)), List.of("minecraft:stone"));
    }

    @Override
    public ArgumentType<NamespacedKey> namespacedKey() {
        return new NativeType<>(NamespacedKey::fromString, List.of());
    }

    @Override
    public ArgumentType<BlockPositionResolver> blockPosition() {
        return new BlockPositionType();
    }

    private static String nameOf(GameMode mode) {
        return mode.name().toLowerCase(Locale.ROOT);
    }

    /**
     * @param parser      returns {@code null} for a word that is not a value
     * @param completions offered to a source of the server, like Minecraft does
     */
    private record NativeType<T>(Function<String, T> parser, List<String> completions) implements ArgumentType<T> {

        @Override
        public T parse(StringReader reader) throws CommandSyntaxException {
            int start = reader.getCursor();
            while (reader.canRead() && reader.peek() != ' ') {
                reader.skip();
            }
            T value = parser.apply(reader.getString().substring(start, reader.getCursor()));
            if (value == null) {
                throw CommandSyntaxException.BUILT_IN_EXCEPTIONS.dispatcherUnknownArgument().createWithContext(reader);
            }
            return value;
        }

        @Override
        public <S> CompletableFuture<Suggestions> listSuggestions(CommandContext<S> context, SuggestionsBuilder builder) {
            if (context.getSource() != null) {
                completions.stream().filter(word -> word.startsWith(builder.getRemaining())).forEach(builder::suggest);
            }
            return builder.buildFuture();
        }
    }

    /** Reads three words, and suggests the position of the player, like Minecraft does. */
    private static final class BlockPositionType implements ArgumentType<BlockPositionResolver> {

        @Override
        public BlockPositionResolver parse(StringReader reader) throws CommandSyntaxException {
            int start = reader.getCursor();
            for (int coordinate = 1; coordinate <= 3; coordinate++) {
                reader.readInt();
                if (coordinate < 3 && !(reader.canRead() && reader.peek() == ' ')) {
                    reader.setCursor(start);
                    throw CommandSyntaxException.BUILT_IN_EXCEPTIONS.dispatcherUnknownArgument().createWithContext(reader);
                }
                if (coordinate < 3) {
                    reader.skip();
                }
            }
            return source -> null;
        }

        @Override
        public <S> CompletableFuture<Suggestions> listSuggestions(CommandContext<S> context, SuggestionsBuilder builder) {
            return builder.suggest("~ ~ ~").buildFuture();
        }
    }
}
