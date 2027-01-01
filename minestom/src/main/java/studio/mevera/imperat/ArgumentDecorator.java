package studio.mevera.imperat;

import net.kyori.adventure.key.InvalidKeyException;
import net.minestom.server.command.ArgumentParserType;
import net.minestom.server.command.CommandSender;
import net.minestom.server.command.builder.arguments.Argument;
import net.minestom.server.command.builder.exception.ArgumentSyntaxException;
import org.jetbrains.annotations.NotNull;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Set;

final class ArgumentDecorator<T> extends Argument<T> {

    private static final int INVALID_INPUT = 1;

    /**
     * The parsers that the client has no completions for. For the others it lists the items, blocks, selectors or
     * coordinates itself. They are names because Minestom has replaced {@code STRING} by the other three strings.
     */
    private static final Set<String> PARSERS_WITHOUT_COMPLETIONS = Set.of(
            "STRING", "WORD", "QUOTED_STRING", "GREEDY_STRING", "INTEGER", "LONG", "FLOAT", "DOUBLE", "UUID", "RESOURCE_LOCATION");

    private final studio.mevera.imperat.command.arguments.Argument<MinestomCommandSource> imperatArg;
    private final Argument<T> argument;

    ArgumentDecorator(studio.mevera.imperat.command.arguments.Argument<MinestomCommandSource> imperatArg, Argument<T> minestomArg) {
        super(minestomArg.getId(), minestomArg.allowSpace(), minestomArg.useRemaining());
        this.imperatArg = imperatArg;
        this.argument = minestomArg;
        // Older Minestom versions complete a missing or incomplete argument with the callback of the one before it,
        // so every argument needs one. Only the suggestion type is sent to the client.
        setSuggestionCallback(minestomArg.getSuggestionCallback());
        if (!isCompletedByTheServer()) {
            suggestionType = null;
        }
    }

    /** An argument with a suggestion type makes the client ask the server and ignore its own completions. */
    private boolean isCompletedByTheServer() {
        if (imperatArg.getSuggestionResolver() != null || imperatArg.type().getSuggestionProvider() != null) {
            return true;
        }
        ArgumentParserType parser = argument.parser();
        return parser == null || PARSERS_WITHOUT_COMPLETIONS.contains(parser.name());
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
    public @NonNull ArgumentParserType parser() {
        return argument.parser();
    }

    /** What the parser needs to know. The client cannot read the command tree if it is missing. */
    @Override
    public byte @Nullable [] nodeProperties() {
        return argument.nodeProperties();
    }

    @Override
    public boolean isOptional() {
        return imperatArg.isOptional() && super.isOptional();
    }

}
