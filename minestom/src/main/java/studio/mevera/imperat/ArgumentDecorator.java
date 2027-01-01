package studio.mevera.imperat;

import net.kyori.adventure.key.InvalidKeyException;
import net.minestom.server.command.ArgumentParserType;
import net.minestom.server.command.CommandSender;
import net.minestom.server.command.builder.arguments.Argument;
import net.minestom.server.command.builder.arguments.minecraft.SuggestionType;
import net.minestom.server.command.builder.exception.ArgumentSyntaxException;
import net.minestom.server.command.builder.suggestion.SuggestionCallback;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Set;

/**
 * A native argument that Imperat completes, but for which the client only asks the server after {@link #askServer()}.
 * In Minestom's own arguments the two always go together. The client asks for one argument at a position at most, and
 * does not show its own list for that one, such as the items.
 *
 * <p>Everything else comes from the wrapped argument, except for its default value: Imperat fills in missing arguments
 * itself. {@code ArgumentDecoratorTest} fails if a Minestom version adds a method that is not passed on here.</p>
 */
final class ArgumentDecorator<T> extends Argument<T> {

    private static final int INVALID_INPUT = 1;

    /**
     * The parsers that the client has no completions for. They are names because Minestom has replaced {@code STRING}
     * by the other three strings.
     */
    private static final Set<String> PARSERS_WITHOUT_COMPLETIONS = Set.of(
            "STRING", "WORD", "QUOTED_STRING", "GREEDY_STRING", "INTEGER", "LONG", "FLOAT", "DOUBLE", "UUID", "RESOURCE_LOCATION");

    /** Newer Minestom versions ask the argument how much of the input belongs to it. */
    private static final @Nullable Method INPUT_LENGTH = findInputLength();

    private final Argument<T> argument;

    ArgumentDecorator(Argument<T> argument, SuggestionCallback completions) {
        super(argument.getId(), argument.allowSpace(), argument.useRemaining());
        this.argument = argument;
        setCallback(argument.getCallback());
        setSuggestionCallback(completions);
        suggestionType = argument.suggestionType() == SuggestionType.ASK_SERVER ? null : argument.suggestionType();
    }

    private static @Nullable Method findInputLength() {
        try {
            return Argument.class.getMethod("inputLength", String.class);
        } catch (NoSuchMethodException olderVersion) {
            return null;
        }
    }

    /** Whether the client has no completions of its own for {@code argument}. */
    static boolean needsServer(Argument<?> argument) {
        SuggestionType type = argument.suggestionType();
        return type == null ? PARSERS_WITHOUT_COMPLETIONS.contains(argument.parser().name()) : type == SuggestionType.ASK_SERVER;
    }

    void askServer() {
        suggestionType = SuggestionType.ASK_SERVER;
    }

    @Override
    public @NotNull T parse(@NotNull CommandSender sender, @NotNull String input) throws ArgumentSyntaxException {
        return parse(argument, sender, input);
    }

    /** Minestom only expects syntax exceptions from a parser, but some of its own let others through. */
    static <T> T parse(Argument<T> argument, CommandSender sender, String input) throws ArgumentSyntaxException {
        try {
            return argument.parse(sender, input);
        } catch (InvalidKeyException notAKey) {
            // from items, particles and entity types, such as "a:b:c"
            throw new ArgumentSyntaxException("Invalid resource location", input, INVALID_INPUT);
        } catch (StringIndexOutOfBoundsException endsTooEarly) {
            // from NBT and the components of items, such as "{a:"
            throw new ArgumentSyntaxException("Unexpected end of input", input, INVALID_INPUT);
        }
    }

    @Override
    public @NotNull ArgumentParserType parser() {
        return argument.parser();
    }

    /** What the parser needs to know. The client cannot read the commands at all if it is missing. */
    @Override
    public byte @Nullable [] nodeProperties() {
        return argument.nodeProperties();
    }

    // Overrides the method of newer versions.
    public int inputLength(String input) {
        if (INPUT_LENGTH == null) {
            return -1;
        }
        try {
            return (int) INPUT_LENGTH.invoke(argument, input);
        } catch (InvocationTargetException | IllegalAccessException ex) {
            throw new IllegalStateException(ex);
        }
    }

    @Override
    public String toString() {
        return argument.toString();
    }
}
