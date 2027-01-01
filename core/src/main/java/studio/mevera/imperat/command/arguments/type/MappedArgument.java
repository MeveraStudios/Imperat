package studio.mevera.imperat.command.arguments.type;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.ImperatConfig;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.DefaultValueProvider;
import studio.mevera.imperat.command.suggestions.Suggestion;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.SuggestionContext;
import studio.mevera.imperat.exception.ArgumentParseException;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.providers.DelegatingSuggestionProvider;
import studio.mevera.imperat.providers.SuggestionProvider;
import studio.mevera.imperat.responses.ResponseKey;
import studio.mevera.imperat.util.TypeUtility;
import studio.mevera.imperat.util.priority.Priority;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.SortedSet;
import java.util.concurrent.CompletableFuture;

/**
 * A type that was derived from another one with {@link ArgumentType#map(Class, ArgumentMapper)}. It reads its input
 * exactly as the original type does and only turns the parsed value into another one.
 *
 * <p>Suggestions come from the original type as well, unless {@link #withSuggestions} sets others.</p>
 *
 * @param <S> the command source type
 * @param <T> the type of the value that the original type parses
 * @param <R> the type of the value that the argument receives
 * @since 4.5.0
 */
public final class MappedArgument<S extends CommandSource, T, R> extends ArgumentType<S, R> {

    private final ArgumentType<S, T> original;
    private final ArgumentMapper<S, ? super T, ? extends R> mapper;
    private final @Nullable SuggestionProvider<S> replacedSuggestions;

    MappedArgument(Type type, ArgumentType<S, T> original, ArgumentMapper<S, ? super T, ? extends R> mapper) {
        this(TypeUtility.primitiveToBoxed(type), original, Objects.requireNonNull(mapper, "mapper"), null);
    }

    private MappedArgument(
            Type type,
            ArgumentType<S, T> original,
            ArgumentMapper<S, ? super T, ? extends R> mapper,
            @Nullable SuggestionProvider<S> replacedSuggestions
    ) {
        super(type);
        this.original = original;
        this.mapper = mapper;
        this.replacedSuggestions = replacedSuggestions;
    }

    /**
     * Creates the same type with other suggestions. They have to be texts that the original type can parse.
     * They also replace what {@link #addStaticSuggestions} has added to this type, but not what it adds to the new one.
     *
     * <pre>{@code
     * ArgumentTypes.<BukkitCommandSource>string()
     *         .map(Arena.class, arenas::find)
     *         .withSuggestions((context, argument) -> arenas.names());
     * }</pre>
     *
     * @param suggestions the provider to use instead of the one of the original type
     * @return a new type, this one stays as it is
     */
    public @NotNull MappedArgument<S, T, R> withSuggestions(@NotNull SuggestionProvider<S> suggestions) {
        return new MappedArgument<>(type, original, mapper, Objects.requireNonNull(suggestions, "suggestions"));
    }

    /** @return whether this type suggests anything that the type which {@linkplain #unmapped() reads the input} does not */
    public boolean hasOwnSuggestions() {
        return replacedSuggestions != null
                       || !suggestions.isEmpty()
                       || original instanceof MappedArgument<?, ?, ?> mapped && mapped.hasOwnSuggestions();
    }

    /**
     * The type that this one was derived from. That may be a derived type too, unlike {@link #unmapped()}.
     *
     * @since 4.5.0
     */
    public @NotNull ArgumentType<S, T> getOriginalType() {
        return original;
    }

    /** A {@code null} from the original type is not mapped, it stays {@code null}. */
    @Override
    public R parse(@NotNull CommandContext<S> context, @NotNull Argument<S> argument, @NotNull Cursor<S> cursor) throws CommandException {
        int start = cursor.position();
        T value = original.parse(context, argument, cursor);
        if (value == null) {
            return null;
        }
        R mapped = mapper.map(context, value);
        if (mapped == null) {
            String input = readsTextAsTyped(argument)
                                   ? cursor.textAsTyped(start, cursor.position())
                                   : cursor.slice(start, cursor.position());
            throw new ArgumentParseException(ResponseKey.UNKNOWN_VALUE, input)
                          .withPlaceholder("value_type", wrappedType().getRawType().getSimpleName());
        }
        return mapped;
    }

    @Override
    public @NotNull ArgumentType<S, ?> unmapped() {
        return original.unmapped();
    }

    @Override
    public @Nullable SuggestionProvider<S> getSuggestionProvider() {
        SuggestionProvider<S> inherited = replacedSuggestions != null ? replacedSuggestions : original.getSuggestionProvider();
        SuggestionProvider<S> added = super.getSuggestionProvider();
        if (inherited == null || added == null) {
            return added == null ? inherited : added;
        }
        return new JoinedSuggestions<>(inherited, added);
    }

    @Override
    public DefaultValueProvider getDefaultValueProvider() {
        return original.getDefaultValueProvider();
    }

    @Override
    public boolean isGreedy(Argument<S> parameter) {
        return original.isGreedy(parameter);
    }

    @Override
    public int getNumberOfParametersToConsume(Argument<S> argument) {
        return original.getNumberOfParametersToConsume(argument);
    }

    @Override
    public @NotNull SortedSet<Integer> getTokenCounts(@NotNull Argument<S> argument, @NotNull ImperatConfig<S> config) {
        return original.getTokenCounts(argument, config);
    }

    @Override
    public boolean hasVariableTokenCount(@NotNull Argument<S> argument, @NotNull ImperatConfig<S> config) {
        return original.hasVariableTokenCount(argument, config);
    }

    @Override
    public boolean readsTextAsTyped(@NotNull Argument<S> argument) {
        return original.readsTextAsTyped(argument);
    }

    @Override
    public @NotNull List<String> tokenizeValue(@NotNull Argument<S> argument, @NotNull String value) {
        return original.tokenizeValue(argument, value);
    }

    @Override
    public @NotNull Priority getPriority() {
        return original.getPriority();
    }

    /** What the original type suggests, followed by what {@link #addStaticSuggestions} added to the derived one. */
    private record JoinedSuggestions<S extends CommandSource>(
            SuggestionProvider<S> inherited,
            SuggestionProvider<S> added
    ) implements DelegatingSuggestionProvider<S> {

        @Override
        public List<Suggestion> provideSuggestions(SuggestionContext<S> context, Argument<S> argument) {
            return join(inherited.provideSuggestions(context, argument), added.provideSuggestions(context, argument));
        }

        @Override
        public @NotNull CompletableFuture<List<Suggestion>> provideWith(
                Query<S> query, SuggestionContext<S> context, Argument<S> argument
        ) {
            return query.ask(inherited, context, argument)
                           .thenCombine(query.ask(added, context, argument), JoinedSuggestions::join);
        }

        private static List<Suggestion> join(@Nullable List<Suggestion> inherited, List<Suggestion> added) {
            List<Suggestion> joined = new ArrayList<>(inherited == null ? List.of() : inherited);
            joined.addAll(added);
            return joined;
        }
    }
}
