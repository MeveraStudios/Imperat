package studio.mevera.imperat.command.arguments.type;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.exception.CommandException;

/**
 * Turns a parsed value into the value of a type derived with {@link ArgumentType#map(Class, ArgumentMapper)}.
 *
 * <p>Like any parsing, it also runs while a command line is being completed, so it should have no side effects.</p>
 *
 * @param <S> the command source type
 * @param <T> the type of the parsed value
 * @param <R> the type of the resulting value
 * @since 4.5.0
 */
@FunctionalInterface
public interface ArgumentMapper<S extends CommandSource, T, R> {

    /**
     * @param context the context of the command that is being parsed
     * @param value   the parsed value
     * @return the resulting value, or {@code null} if there is none for {@code value}
     * @throws CommandException to refuse {@code value} with an error of its own
     */
    @Nullable R map(@NotNull CommandContext<S> context, @NotNull T value) throws CommandException;
}
