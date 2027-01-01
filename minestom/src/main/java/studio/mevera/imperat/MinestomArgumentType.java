package studio.mevera.imperat;

import net.kyori.adventure.key.InvalidKeyException;
import net.minestom.server.command.builder.exception.ArgumentSyntaxException;
import org.jetbrains.annotations.NotNull;
import org.jspecify.annotations.NonNull;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.arguments.type.Cursor;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.exception.ArgumentParseException;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.responses.ResponseKey;

import java.lang.reflect.Type;
import java.util.function.BiFunction;

public final class MinestomArgumentType<T> extends ArgumentType<MinestomCommandSource, T> {

    private final BiFunction<Type, String, net.minestom.server.command.builder.arguments.Argument<?>> minestomType;
    private final int numberOfParametersToConsume;
    public MinestomArgumentType(
            Type type,
            BiFunction<Type, String, net.minestom.server.command.builder.arguments.Argument<?>> minestomType,
            int numberOfParametersToConsume
    ) {
        super(type);
        this.minestomType = minestomType;
        this.numberOfParametersToConsume = numberOfParametersToConsume;
    }

    //for greedy arguments.
    public MinestomArgumentType(
            Type type,
            BiFunction<Type, String, net.minestom.server.command.builder.arguments.Argument<?>> minestomType    ) {
        super(type);
        this.minestomType = minestomType;
        this.numberOfParametersToConsume = -1;
    }

    @Override
    @SuppressWarnings("unchecked")
    public T parse(@NotNull CommandContext<MinestomCommandSource> context, @NonNull Argument<MinestomCommandSource> argument,
            @NotNull Cursor<MinestomCommandSource> cursor)
            throws CommandException {
        // The cursor may go on behind this argument, so a type with a fixed number of tokens takes no more than those.
        // If there are fewer, Minestom's parser says what is missing.
        String input;
        if (readsTextAsTyped(argument)) {
            input = cursor.collectRemainingAsTyped();
        } else if (argument.isGreedy() || isGreedy(argument)) {
            input = cursor.collectRemaining();
        } else {
            input = cursor.collect(Math.min(numberOfParametersToConsume, cursor.remaining()));
        }
        if (type == String.class) {
            // Imperat has already read the quotes, or kept them in greedy text. Minestom's parser refuses text with spaces.
            return (T) input;
        }
        try {
            return (T) getMinestomType(argument.getName()).parse(context.source().origin(), input);
        } catch (ArgumentSyntaxException exception) {
            throw new ArgumentParseException(ResponseKey.INVALID_INPUT_NATIVE, input)
                    .withPlaceholder("message", exception.getMessage() == null ? "" : exception.getMessage());
        } catch (InvalidKeyException notAKey) {
            // Minestom's item and particle arguments let this one through.
            throw new ArgumentParseException(ResponseKey.INVALID_INPUT_NATIVE, input)
                    .withPlaceholder("message", "Invalid resource location");
        }
    }

    @Override
    public int getNumberOfParametersToConsume(Argument<MinestomCommandSource> argument) {
        return isGreedy(argument) ? -1 : numberOfParametersToConsume;
    }

    @Override
    public boolean isGreedy(Argument<MinestomCommandSource> parameter) {
        return numberOfParametersToConsume == -1 || readsTextAsTyped(parameter);
    }

    /** This type replaces the String type of the core, so greedy text has to arrive the same way. */
    @Override
    public boolean readsTextAsTyped(@NotNull Argument<MinestomCommandSource> argument) {
        return type == String.class && argument.isGreedyString();
    }

    /** The constructor declares the number of tokens, so only greedy types and greedy text leave it open. */
    @Override
    public boolean hasVariableTokenCount(
            @NotNull Argument<MinestomCommandSource> argument, @NotNull ImperatConfig<MinestomCommandSource> config
    ) {
        return isGreedy(argument);
    }

    public net.minestom.server.command.builder.arguments.Argument<?> getMinestomType(String name) {
        return minestomType.apply(type, name);
    }
}
