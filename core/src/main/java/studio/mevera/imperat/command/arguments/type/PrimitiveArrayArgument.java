package studio.mevera.imperat.command.arguments.type;

import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.context.ArgumentInput;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.exception.CommandException;

import java.lang.reflect.Array;
import java.util.List;

/**
 * The {@link ArrayArgument} counterpart for arrays such as {@code int[]}, which are not an
 * {@code Object[]} and therefore need their own value type.
 */
public final class PrimitiveArrayArgument<S extends CommandSource, E> extends GreedyArgumentType<S, Object> {

    private final Class<?> primitiveType;
    private final ArgumentType<S, E> componentType;

    public PrimitiveArrayArgument(Class<?> primitiveType, ArgumentType<S, E> componentType) {
        super(primitiveType.arrayType());
        if (!primitiveType.isPrimitive()) {
            throw new IllegalArgumentException("Not a primitive type: " + primitiveType.getTypeName());
        }
        this.primitiveType = primitiveType;
        this.componentType = componentType;
    }

    @Override
    public Object parse(@NotNull CommandContext<S> context, @NotNull Argument<S> argument, @NotNull String joinedInput) throws CommandException {
        String[] raws = joinedInput.isBlank() ? new String[0] : joinedInput.split(" ");
        Object array = Array.newInstance(primitiveType, raws.length);
        for (int i = 0; i < raws.length; i++) {
            Array.set(array, i, componentType.parse(context, argument, Cursor.single(context, raws[i])));
        }
        return array;
    }

    /** One token per element. */
    @Override
    public @NotNull List<String> tokenizeValue(@NotNull Argument<S> argument, @NotNull String value) {
        return ArgumentInput.parse(value);
    }
}
