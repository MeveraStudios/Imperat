package studio.mevera.imperat.command.arguments.type;

import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.ImperatConfig;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.NamedArgumentInput;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.util.priority.Priority;

import java.util.List;

/**
 * String argument that adapts at runtime to its declaring {@link Argument}:
 * an argument annotated {@code @Greedy} is the rest of the line as it was
 * typed; otherwise it consumes a single token. Cannot extend
 * {@link SimpleArgumentType} or {@link GreedyArgumentType} because the choice
 * is per-argument-instance, not per-type.
 */
public final class StringArgument<S extends CommandSource> extends ArgumentType<S, String> {
    StringArgument() {
        super();
    }

    @Override
    public String parse(@NotNull CommandContext<S> context, @NotNull Argument<S> argument, @NotNull Cursor<S> cursor) throws CommandException {
        String input = isGreedy(argument) ? cursor.collectRemainingAsTyped() : cursor.nextOrNull();
        // An empty named value was supplied on purpose, unlike an empty token in a typed line.
        if (input == null || input.isEmpty() && !(context.arguments() instanceof NamedArgumentInput)) {
            throw new IllegalArgumentException("Input is empty");
        }
        return input;
    }

    @Override
    public boolean isGreedy(Argument<S> parameter) {
        return parameter.isGreedyString();
    }

    @Override
    public int getNumberOfParametersToConsume(Argument<S> argument) {
        return isGreedy(argument) ? -1 : 1;
    }

    @Override
    public boolean readsTextAsTyped(@NotNull Argument<S> argument) {
        return isGreedy(argument);
    }

    /** A string is the text itself, unchanged. */
    @Override
    public @NotNull List<String> tokenizeValue(@NotNull Argument<S> argument, @NotNull String value) {
        return List.of(value);
    }

    @Override
    public boolean hasVariableTokenCount(@NotNull Argument<S> argument, @NotNull ImperatConfig<S> config) {
        return isGreedy(argument);
    }

    @Override
    public @NotNull Priority getPriority() {
        return Priority.LOW;
    }
}
