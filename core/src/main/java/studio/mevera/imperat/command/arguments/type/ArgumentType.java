package studio.mevera.imperat.command.arguments.type;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.ImperatConfig;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.DefaultValueProvider;
import studio.mevera.imperat.context.ArgumentInput;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.providers.SuggestionProvider;
import studio.mevera.imperat.util.TypeCapturer;
import studio.mevera.imperat.util.TypeUtility;
import studio.mevera.imperat.util.TypeWrap;
import studio.mevera.imperat.util.priority.Prioritizable;
import studio.mevera.imperat.util.priority.Priority;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.function.Function;

/**
 * Base class for defining parameter types in a command processing framework.
 *
 * <p>Argument types parse raw input tokens into typed values. The parse
 * contract is a single method, {@link #parse(CommandContext, Argument, Cursor)},
 * which receives a transactional {@link Cursor} over the input tokens the
 * command tree has allocated to this argument. The cursor is detached: the
 * tree commits a successful parse's advancement back to the underlying input
 * stream and silently rolls back on a thrown {@link CommandException}.</p>
 *
 * <p>For the common single-token case, prefer extending
 * {@link SimpleArgumentType} — it handles the cursor and exposes a String
 * input. For greedy types that consume all remaining tokens (with optional
 * limit and downstream-aware reservation), extend {@link GreedyArgumentType}.
 * Extend this class directly only when you need full cursor control: peek,
 * consume a variable number of tokens based on input shape, etc.</p>
 *
 * @param <S> The type of the source from which the command originates.
 * @param <T> The type of the parameter being handled.
 */
public abstract class ArgumentType<S extends CommandSource, T>
        extends TypeCapturer implements Prioritizable {

    /**
     * Encapsulates type information for the parameter being handled.
     * This instance is used to collect and manage type-related information
     * and operations specific to the parameter type.
     */
    protected final Type type;
    /**
     * A list storing suggestions for parameter types
     * in a command processing framework.
     */
    protected final List<String> suggestions = new ArrayList<>();
    private SuggestionProvider<S> cachedSuggestionProvider;

    /**
     * Constructs a new BaseArgumentType with an automated {@link TypeWrap}
     */
    public ArgumentType() {
        this.type = this.extractType(ArgumentType.class, 1);
    }

    /**
     * Constructs a new BaseArgumentType with the given TypeWrap.
     *
     * @param type The type of the parameter.
     */
    public ArgumentType(final Class<T> type) {
        this.type = type;
    }

    /**
     * Constructs a new BaseArgumentType with the given TypeWrap.
     *
     * @param type The type of the parameter.
     */
    public ArgumentType(final Type type) {
        this.type = type;
    }

    /**
     * Retrieves the Type associated with this BaseArgumentType.
     *
     * @return the Type associated with this parameter type.
     */
    public Type type() {
        return type;
    }


    /**
     * Parses the argument value by reading from {@code cursor}.
     *
     * <p>The cursor is a detached snapshot; the tree commits the cursor's
     * final position back to the underlying input stream only on a successful
     * return. Throwing any {@link CommandException} signals a parse failure
     * and rolls back any tokens this type consumed from the cursor.</p>
     *
     * <p>Implementations should consume the tokens that comprise this
     * argument's value and return the parsed result. Tokens not consumed
     * within this argument's budget are returned to the input stream for
     * subsequent arguments.</p>
     *
     * @param context  the execution / command context.
     * @param argument the argument descriptor (name, position, modifiers).
     * @param cursor   a transactional cursor over the input tokens allocated
     *                 to this argument.
     * @return the resolved value of type T.
     * @throws CommandException if parsing fails.
     */
    public abstract T parse(@NotNull CommandContext<S> context, @NotNull Argument<S> argument, @NotNull Cursor<S> cursor) throws CommandException;

    /**
     * Returns the suggestion resolver associated with this parameter type.
     *
     * @return the suggestion resolver for generating suggestions based on the parameter type.
     */
    public SuggestionProvider<S> getSuggestionProvider() {
        if (suggestions.isEmpty()) {
            return null;
        }
        if (cachedSuggestionProvider == null) {
            cachedSuggestionProvider = SuggestionProvider.staticSuggestions(suggestions);
        }
        return cachedSuggestionProvider;
    }

    /**
     * Returns the default value supplier for the given source and command parameter.
     * By default, this returns an empty supplier, indicating no default value.
     *
     * @return an {@link DefaultValueProvider} providing the default value, or empty if none.
     */
    @ApiStatus.AvailableSince("1.9.1")
    public DefaultValueProvider getDefaultValueProvider() {
        return DefaultValueProvider.empty();
    }

    /**
     * Checks if the given type is related to this parameter type.
     *
     * @param type the type to check.
     * @return {@code true} if the types are related, {@code false} otherwise.
     */
    public final boolean isRelatedToType(Type type) {
        return TypeUtility.areRelatedTypes(type, this.type());
    }

    /**
     * Checks if the given type exactly matches this parameter type.
     *
     * @param type the type to check.
     * @return {@code true} if the types match exactly, {@code false} otherwise.
     */
    public final boolean equalsExactly(Type type) {
        return TypeUtility.matches(type, type());
    }


    /**
     * Gets a {@link TypeWrap} for the handled type.
     *
     * @return the wrapped type.
     */
    @SuppressWarnings("unchecked")
    public TypeWrap<T> wrappedType() {
        return (TypeWrap<T>) TypeWrap.of(type());
    }

    /**
     * Determines if this parameter type is greedy, meaning it consumes multiple arguments.
     * By default, returns {@code false}.
     *
     * @param parameter the command parameter.
     * @return {@code true} if greedy, {@code false} otherwise.
     */
    @ApiStatus.AvailableSince("2.1.0")
    public boolean isGreedy(Argument<S> parameter) {
        return false;
    }

    /**
     * Returns the number of arguments consumed by this parameter type.
     * By default, returns {@code 1}.
     *
     * @return the number of consumed arguments.
     */
    @ApiStatus.AvailableSince("2.1.0")
    public int getNumberOfParametersToConsume(Argument<S> argument) {
        return 1;
    }

    /**
     * Every number of tokens one value of this type can span, for platforms that have to lay
     * out their input tree before anything is typed. A type that reads alternative shapes
     * returns one entry per shape.
     *
     * @param argument the argument using this type
     * @param config the configuration that resolves any type this one delegates to
     * @return the possible token counts, never empty and all positive
     */
    public @NotNull SortedSet<Integer> getTokenCounts(@NotNull Argument<S> argument, @NotNull ImperatConfig<S> config) {
        return new TreeSet<>(Set.of(Math.max(1, getNumberOfParametersToConsume(argument))));
    }

    /**
     * Whether only parsing tells how many tokens a value of this type spans, so that
     * {@link #getTokenCounts} does not name every count. A flag value of such a type is then
     * parsed with different numbers of tokens to find the one that fits the command line. Tab
     * completion also parses the typed tokens followed by copies of the last one, to see whether
     * the value can go on.
     *
     * <p>By default this holds for greedy types, and for types that leave
     * {@link #getNumberOfParametersToConsume} at 1 and may read more from the {@link Cursor}
     * nevertheless. Override it to return {@code false} if parsing is expensive or has side
     * effects.</p>
     *
     * @param argument the argument using this type
     * @param config the configuration that resolves any type this one delegates to
     * @return whether the type may span a number of tokens it does not declare
     * @since 4.5.0
     */
    public boolean hasVariableTokenCount(@NotNull Argument<S> argument, @NotNull ImperatConfig<S> config) {
        return isGreedy(argument) || getNumberOfParametersToConsume(argument) == 1;
    }

    /**
     * Whether this type reads its value with {@link Cursor#collectRemainingAsTyped()}. The raw input of the
     * argument, which validators and error messages show, is then the text as it was typed too, instead of
     * the tokens joined with spaces.
     *
     * @param argument the argument using this type
     * @return whether the value is made of the typed text
     * @since 4.5.0
     */
    public boolean readsTextAsTyped(@NotNull Argument<S> argument) {
        return false;
    }

    /**
     * Cuts the complete text of one value into the tokens {@link #parse} reads, for platforms that hand over
     * each argument's value on its own, such as the options of a Discord slash command.
     *
     * <p>By default the text is split like a typed line; text that is only one token keeps its quotes and
     * loses the spaces around it. If several tokens are not accepted and the type has read one of them at most,
     * it is asked once more with the whole text as that token. A type that always wants the whole text, or
     * that reads "the rest of the line", should return the text unchanged as the only token.</p>
     *
     * @param argument the argument the value was supplied for
     * @param value the unchanged text of the value, possibly empty
     * @return the tokens to parse
     * @since 4.5.0
     */
    @ApiStatus.Experimental
    public @NotNull List<String> tokenizeValue(@NotNull Argument<S> argument, @NotNull String value) {
        List<String> tokens = ArgumentInput.parse(value);
        return tokens.size() > 1 ? tokens : List.of(withoutSpaceAround(value));
    }

    /** A typed token never has spaces around it. A value of nothing but spaces is kept, it can be a character. */
    static String withoutSpaceAround(String value) {
        return value.isBlank() ? value : value.strip();
    }

    /**
     * Adds the provided suggestions to the current list of suggestions for this parameter type.
     *
     * @param suggestions The array of suggestions to be added.
     */
    public void addStaticSuggestions(String... suggestions) {
        this.suggestions.addAll(List.of(suggestions));
        this.cachedSuggestionProvider = null;
    }

    @ApiStatus.AvailableSince("3.0.0")
    @Override
    public @NotNull Priority getPriority() {
        return Priority.NORMAL;
    }

    /**
     * Derives a type that reads its input exactly like this one and turns the parsed value into another one.
     * Everything but the value stays the same: suggestions, number of tokens, greediness, default value and priority.
     *
     * <pre>{@code
     * ArgumentType<BukkitCommandSource, Arena> arenaType = ArgumentTypes.<BukkitCommandSource>string()
     *         .map(Arena.class, (context, name) -> arenas.find(name))
     *         .withSuggestions((context, argument) -> arenas.names());
     *
     * BukkitImperat.builder(plugin).argType(Arena.class, arenaType).build();
     * }</pre>
     *
     * <p>A {@code null} from the mapper means that there is no such value: the input is refused with
     * {@link studio.mevera.imperat.responses.ResponseKey#UNKNOWN_VALUE}. To refuse it with another message, the mapper throws a
     * {@link CommandException}, for example an {@link studio.mevera.imperat.exception.ArgumentParseException}.</p>
     *
     * <p>A {@code @Range} on the argument checks the resulting value, not the parsed one.</p>
     *
     * @param type   the class of the resulting value
     * @param mapper turns the value this type has parsed into the resulting one
     * @param <R>    the type of the resulting value
     * @return the derived type, which can be mapped again
     * @since 4.5.0
     */
    public <R> @NotNull MappedArgument<S, T, R> map(@NotNull Class<R> type, @NotNull ArgumentMapper<S, ? super T, ? extends R> mapper) {
        return new MappedArgument<>(type, this, mapper);
    }

    /**
     * Same as {@link #map(Class, ArgumentMapper)}, for a resulting value with type parameters.
     *
     * <pre>{@code
     * type.map(new TypeWrap<Set<Arena>>() {}, (context, world) -> arenas.in(world))
     * }</pre>
     *
     * @since 4.5.0
     */
    public <R> @NotNull MappedArgument<S, T, R> map(@NotNull TypeWrap<R> type, @NotNull ArgumentMapper<S, ? super T, ? extends R> mapper) {
        return new MappedArgument<>(type.getType(), this, mapper);
    }

    /**
     * Same as {@link #map(Class, ArgumentMapper)}, for a mapper that does not need the context.
     *
     * <pre>{@code
     * type.map(Arena.class, arenas::find)
     * }</pre>
     *
     * @since 4.5.0
     */
    public <R> @NotNull MappedArgument<S, T, R> map(@NotNull Class<R> type, @NotNull Function<? super T, ? extends R> mapper) {
        Objects.requireNonNull(mapper, "mapper");
        return map(type, (context, value) -> mapper.apply(value));
    }

    /**
     * Same as {@link #map(TypeWrap, ArgumentMapper)}, for a mapper that does not need the context.
     *
     * @since 4.5.0
     */
    public <R> @NotNull MappedArgument<S, T, R> map(@NotNull TypeWrap<R> type, @NotNull Function<? super T, ? extends R> mapper) {
        Objects.requireNonNull(mapper, "mapper");
        return map(type, (context, value) -> mapper.apply(value));
    }

    /**
     * The type that reads the input: this one, unless it was derived with {@code map}. Then it is the type that the
     * first {@code map} was called on.
     *
     * <p>Whoever has to know what an argument's input looks like, such as a platform that picks a client-side
     * parser for it, has to look at this type. {@link #type()} only tells what the input is turned into.</p>
     *
     * @since 4.5.0
     */
    public @NotNull ArgumentType<S, ?> unmapped() {
        return this;
    }
}
