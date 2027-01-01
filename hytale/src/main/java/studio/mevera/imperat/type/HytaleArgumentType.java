package studio.mevera.imperat.type;

import com.hypixel.hytale.server.core.command.system.ParseResult;
import com.hypixel.hytale.server.core.command.system.suggestion.SuggestionResult;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.HytaleCommandSource;
import studio.mevera.imperat.ImperatConfig;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.arguments.type.Cursor;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.exception.ArgumentParseException;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.providers.SuggestionProvider;
import studio.mevera.imperat.responses.ResponseKey;

public class HytaleArgumentType<T> extends ArgumentType<HytaleCommandSource, T> {

    private final com.hypixel.hytale.server.core.command.system.arguments.types.ArgumentType<T> hytaleArgType;
    private final ExceptionProvider exceptionProvider;
    private final SuggestionProvider<HytaleCommandSource> suggestionProvider;

    public HytaleArgumentType(Class<T> type, com.hypixel.hytale.server.core.command.system.arguments.types.ArgumentType<T> hytaleArgType, ExceptionProvider provider) {
        super(type);
        this.hytaleArgType = hytaleArgType;
        this.exceptionProvider = provider;
        this.suggestionProvider = (ctx, Argument) -> {
            SuggestionResult result = new SuggestionResult();
            hytaleArgType.suggest(ctx.source().origin(), ctx.getArgToComplete().value(), ctx.arguments().size(), result);
            return result.getSuggestions();
        };
    }

    public HytaleArgumentType(Data<T> data) {
        this(data.type, data.argumentType, data.provider);
    }


    @Override
    public @Nullable T parse(@NotNull CommandContext<HytaleCommandSource> context, @NotNull Argument<HytaleCommandSource> argument,
            @NotNull Cursor<HytaleCommandSource> cursor) throws CommandException {
        // The cursor may go on behind this argument, so a type with a fixed number of tokens takes no more than those.
        boolean open = argument.isGreedy() || isGreedy(argument);
        int wanted = hytaleArgType.getNumberOfParameters();
        String[] tokens = new String[open ? cursor.remaining() : Math.min(wanted, cursor.remaining())];
        for (int i = 0; i < tokens.length; i++) {
            tokens[i] = cursor.next();
        }
        String input = String.join(" ", tokens);
        if (wanted > 1 && tokens.length == 1) {
            // A default value comes as one text.
            tokens = input.split(" ");
        }
        if (!open && tokens.length < wanted) {
            throw exceptionProvider.fetch(input);
        }
        final ParseResult parseResult = new ParseResult();
        T parsedArg = hytaleArgType.parse(tokens, parseResult);
        if (parseResult.failed()) {
            throw exceptionProvider.fetch(input);
        }
        return parsedArg;
    }

    @Override
    public int getNumberOfParametersToConsume(Argument<HytaleCommandSource> argument) {
        return hytaleArgType.getNumberOfParameters();
    }

    @Override
    public SuggestionProvider<HytaleCommandSource> getSuggestionProvider() {
        return suggestionProvider;
    }

    public com.hypixel.hytale.server.core.command.system.arguments.types.ArgumentType<T> getHytaleArgType() {
        return hytaleArgType;
    }

    @Override
    public boolean isGreedy(Argument<HytaleCommandSource> parameter) {
        return hytaleArgType.isListArgument();
    }

    /** Hytale declares the number of tokens, so only list arguments leave it open. */
    @Override
    public boolean hasVariableTokenCount(
            @NotNull Argument<HytaleCommandSource> argument, @NotNull ImperatConfig<HytaleCommandSource> config
    ) {
        return isGreedy(argument);
    }

    @FunctionalInterface
    public interface ExceptionProvider {

        ExceptionProvider DEFAULT = (in) -> new ArgumentParseException(ResponseKey.INVALID_UUID, in);

        CommandException fetch(String input);
    }

    /**
     * Wrapper for ExceptionProvider that uses a ResponseKey.
     * This allows centralized error message management through the response system.
     */
    public static class ResponseKeyExceptionProvider implements ExceptionProvider {

        private final ResponseKey responseKey;

        public ResponseKeyExceptionProvider(ResponseKey responseKey) {
            this.responseKey = responseKey;
        }

        @Override
        public CommandException fetch(String input) {
            return new ArgumentParseException(responseKey, input);
        }
    }

    public record Data<T>(Class<T> type, com.hypixel.hytale.server.core.command.system.arguments.types.ArgumentType<T> argumentType, ExceptionProvider provider) {

    }
}
