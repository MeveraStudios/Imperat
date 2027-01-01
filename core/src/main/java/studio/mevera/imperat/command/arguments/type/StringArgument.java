package studio.mevera.imperat.command.arguments.type;

import org.jetbrains.annotations.ApiStatus;
import studio.mevera.imperat.responses.ResponseKey;
import studio.mevera.imperat.exception.ArgumentParseException;
import studio.mevera.imperat.context.QuoteStyle;
import studio.mevera.imperat.command.arguments.StringMode;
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
        boolean greedy = isGreedy(argument);
        if (!greedy) {
            checkQuotes(context, argument, cursor);
        }
        String input = greedy ? cursor.collectRemainingAsTyped() : cursor.nextOrNull();
        // An empty named value was supplied on purpose, unlike an empty token in a typed line.
        if (input == null || input.isEmpty() && !(context.arguments() instanceof NamedArgumentInput)) {
            throw new IllegalArgumentException("Input is empty");
        }
        return input;
    }

    /**
     * Rejects the next token if it was typed in quotes that the mode of the argument does not allow. A platform with a
     * String type of its own has to call this, too.
     *
     * @since 4.6.0
     */
    @ApiStatus.Internal
    public static <S extends CommandSource> void checkQuotes(
            @NotNull CommandContext<S> context, @NotNull Argument<S> argument, @NotNull Cursor<S> cursor
    ) throws ArgumentParseException {
        StringMode mode = argument.stringMode() != null ? argument.stringMode() : context.imperatConfig().getStringMode();
        QuoteStyle typed = cursor.peekQuoteStyle();
        if (mode == StringMode.DOUBLE_QUOTED_ONLY && typed == QuoteStyle.SINGLE) {
            throw wrongQuote(cursor, "double");
        }
        if (mode == StringMode.SINGLE_QUOTED_ONLY && typed == QuoteStyle.DOUBLE) {
            throw wrongQuote(cursor, "single");
        }
    }

    private static <S extends CommandSource> ArgumentParseException wrongQuote(Cursor<S> cursor, String allowed) {
        var error = new ArgumentParseException(ResponseKey.WRONG_QUOTE, cursor.peek());
        error.withPlaceholder("quote", allowed);
        return error;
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
