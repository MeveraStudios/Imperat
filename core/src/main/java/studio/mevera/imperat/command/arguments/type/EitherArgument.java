package studio.mevera.imperat.command.arguments.type;

import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.ImperatConfig;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.Either;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.util.TypeWrap;

import java.util.List;
import java.util.SortedSet;
import java.util.TreeSet;

public class EitherArgument<S extends CommandSource, A, B> extends ArgumentType<S, Either<A, B>> {
    private final TypeWrap<A> primaryType;
    private final TypeWrap<B> fallbackType;

    EitherArgument(
            TypeWrap<Either<A, B>> type,
            TypeWrap<A> primaryType,
            TypeWrap<B> fallbackType
    ) {
        super(type.getType());
        this.primaryType = primaryType;
        this.fallbackType = fallbackType;
    }

    /**
     * Tries the primary type, then the fallback type. Each one reads from its own snapshot,
     * so it takes as many tokens as it needs and a failed attempt consumes nothing.
     */
    @Override
    @SuppressWarnings("unchecked")
    public Either<A, B> parse(@NotNull CommandContext<S> context, @NotNull Argument<S> argument, @NotNull Cursor<S> cursor)
            throws CommandException {
        var cfg = context.imperatConfig();
        ArgumentType<S, A> primaryArgType = (ArgumentType<S, A>) cfg.getArgumentType(primaryType.getType());
        ArgumentType<S, B> fallbackArgType = (ArgumentType<S, B>) cfg.getArgumentType(fallbackType.getType());
        if (primaryArgType == null || fallbackArgType == null) {
            throw new CommandException("Neither primary nor fallback argument type is registered for '%s' or '%s'"
                                               .formatted(primaryType.getType().getTypeName(), fallbackType.getType().getTypeName()));
        }
        try {
            Cursor<S> attempt = cursor.snapshot();
            A primaryValue = primaryArgType.parse(context, argument, attempt);
            if (primaryValue != null) {
                cursor.commitFrom(attempt);
                return Either.ofPrimary(primaryValue);
            }
        } catch (Exception ignored) {
            // Try fallback
        }
        Cursor<S> attempt = cursor.snapshot();
        B fallbackValue = fallbackArgType.parse(context, argument, attempt);
        cursor.commitFrom(attempt);
        return Either.ofFallback(fallbackValue);
    }

    /** The token counts of both alternatives. */
    @Override
    @SuppressWarnings("unchecked")
    public @NotNull SortedSet<Integer> getTokenCounts(@NotNull Argument<S> argument, @NotNull ImperatConfig<S> config) {
        SortedSet<Integer> counts = new TreeSet<>();
        for (TypeWrap<?> alternative : List.of(primaryType, fallbackType)) {
            var type = (ArgumentType<S, ?>) config.getArgumentType(alternative.getType());
            if (type != null) {
                counts.addAll(type.getTokenCounts(argument, config));
            }
        }
        return counts.isEmpty() ? super.getTokenCounts(argument, config) : counts;
    }

    /** Whether one of the alternatives reads a number of tokens it does not declare. */
    @Override
    @SuppressWarnings("unchecked")
    public boolean hasVariableTokenCount(@NotNull Argument<S> argument, @NotNull ImperatConfig<S> config) {
        for (TypeWrap<?> alternative : List.of(primaryType, fallbackType)) {
            var type = (ArgumentType<S, ?>) config.getArgumentType(alternative.getType());
            if (type != null && type.hasVariableTokenCount(argument, config)) {
                return true;
            }
        }
        return false;
    }

}
