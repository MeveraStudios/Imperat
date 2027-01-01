package studio.mevera.imperat.command.arguments.type;

import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.ImperatConfig;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.DefaultValueProvider;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.exception.ResponseException;
import studio.mevera.imperat.providers.SuggestionProvider;
import studio.mevera.imperat.util.TypeWrap;

import java.util.List;
import java.util.Optional;
import java.util.SortedSet;

public final class OptionalArgument<S extends CommandSource, T> extends ArgumentType<S, Optional<T>> {

    private final ArgumentType<S, T> typeResolver;

    public OptionalArgument(TypeWrap<Optional<T>> typeWrap, ArgumentType<S, T> typeResolver) {
        super(typeWrap.getType());
        this.typeResolver = typeResolver;
    }

    /** The type of the value inside the {@link Optional}. */
    public ArgumentType<S, T> getValueType() {
        return typeResolver;
    }

    @Override
    public SuggestionProvider<S> getSuggestionProvider() {
        return typeResolver.getSuggestionProvider();
    }

    @Override
    public DefaultValueProvider getDefaultValueProvider() {
        return typeResolver.getDefaultValueProvider();
    }

    @Override
    public boolean isGreedy(Argument<S> parameter) {
        return typeResolver.isGreedy(parameter);
    }

    @Override
    public int getNumberOfParametersToConsume(Argument<S> argument) {
        return typeResolver.getNumberOfParametersToConsume(argument);
    }

    @Override
    public @NotNull SortedSet<Integer> getTokenCounts(@NotNull Argument<S> argument, @NotNull ImperatConfig<S> config) {
        return typeResolver.getTokenCounts(argument, config);
    }

    @Override
    public boolean hasVariableTokenCount(@NotNull Argument<S> argument, @NotNull ImperatConfig<S> config) {
        return typeResolver.hasVariableTokenCount(argument, config);
    }

    @Override
    public boolean readsTextAsTyped(@NotNull Argument<S> argument) {
        return typeResolver.readsTextAsTyped(argument);
    }

    @Override
    public @NotNull List<String> tokenizeValue(@NotNull Argument<S> argument, @NotNull String value) {
        return typeResolver.tokenizeValue(argument, value);
    }

    @Override
    public Optional<T> parse(@NotNull CommandContext<S> context, @NotNull Argument<S> argument, @NotNull Cursor<S> cursor)
            throws CommandException, ResponseException {
        T value = typeResolver.parse(context, argument, cursor);
        return Optional.ofNullable(value);
    }
}
