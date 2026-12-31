package studio.mevera.imperat.command.arguments.type;

import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.context.ArgumentInput;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.exception.ArgumentParseException;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.responses.ResponseKey;
import studio.mevera.imperat.util.TypeWrap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

public class MapArgument<S extends CommandSource, K, V, M extends Map<K, V>> extends GreedyArgumentType<S, M> {
    private final static String ENTRY_SEPARATOR = ",";
    private final Supplier<M> mapInitializer;
    private final ArgumentType<S, K> keyResolver;
    private final ArgumentType<S, V> valueResolver;

    public MapArgument(
            TypeWrap<M> type,
            Supplier<M> mapInitializer,
            ArgumentType<S, K> keyResolver,
            ArgumentType<S, V> valueResolver
    ) {
        super(type.getType());
        this.mapInitializer = mapInitializer;
        this.keyResolver = keyResolver;
        this.valueResolver = valueResolver;
    }

    @Override
    public M parse(@NotNull CommandContext<S> context, @NotNull Argument<S> argument, @NotNull String joinedInput) throws CommandException {
        M newMap = mapInitializer.get();
        if (joinedInput.isEmpty()) {
            return newMap;
        }
        for (String raw : joinedInput.split(" ")) {
            parseAndAddEntry(context, argument, raw, newMap);
        }
        return newMap;
    }

    private void parseAndAddEntry(CommandContext<S> context, Argument<S> argument, String raw, M map) throws CommandException {
        if (!raw.contains(ENTRY_SEPARATOR)) {
            throw new ArgumentParseException(ResponseKey.INVALID_MAP_ENTRY_FORMAT, raw)
                          .withPlaceholder("extra_msg", ", entry doesn't contain '" + ENTRY_SEPARATOR + "'");
        }

        String[] split = raw.split(ENTRY_SEPARATOR, 2);
        if (split.length != 2) {
            throw new ArgumentParseException(ResponseKey.INVALID_MAP_ENTRY_FORMAT, raw)
                          .withPlaceholder("extra_msg", ", entry is not made of 2 elements");
        }

        String keyRaw = split[0];
        String valueRaw = split[1];

        K key = keyResolver.parse(context, argument, Cursor.single(context, keyRaw));
        V value = valueResolver.parse(context, argument, Cursor.single(context, valueRaw));
        map.put(key, value);
    }

    /** One token per entry. */
    @Override
    public @NotNull List<String> tokenizeValue(@NotNull Argument<S> argument, @NotNull String value) {
        return ArgumentInput.parse(value);
    }
}
