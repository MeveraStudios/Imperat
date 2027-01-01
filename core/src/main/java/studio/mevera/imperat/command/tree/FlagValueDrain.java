package studio.mevera.imperat.command.tree;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.command.arguments.FlagArgument;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.arguments.type.Cursor;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.exception.ResponseException;
import studio.mevera.imperat.responses.ResponseKey;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Predicate;

/**
 * Centralised drain logic for value-flag tokens. The legacy parse path
 * unconditionally consumed exactly one token per value-flag span (via
 * {@code remaining.next()}); that silently broke any value flag whose inner
 * type declares a multi-token arity (e.g. a 3-token coordinate triple bound
 * to a {@code -coords} flag).
 *
 * <p>This helper computes the drain size from
 * {@link ArgumentType#getNumberOfParametersToConsume} across the extracted
 * value-flag set (taking the max so multi-flag spans share a span large
 * enough for any of them) and packages the resulting tokens for handoff to
 * each flag's inner-type parse. For types that read a varying number of tokens,
 * {@link FlagValueSpans} picks the count.</p>
 *
 * <p>Used by all three flag-value entry points: the in-pathway
 * {@link Node#parseOptionalsAndFlags}, the trailing-flag
 * {@code TreeParser.consumeRemainingFlags}, and the completion-path
 * {@code TreeSuggester.parseNodeForCompletion} mirror.</p>
 */
public final class FlagValueDrain {

    private FlagValueDrain() {
    }

    /**
     * Computes the maximum value-token count across the extracted flag set.
     * Returns {@code 0} if no extracted flag accepts a value (everything is
     * a switch).
     */
    public static <S extends CommandSource> int requiredTokenCount(@NotNull Collection<FlagArgument<S>> extracted) {
        int max = 0;
        for (FlagArgument<S> flag : extracted) {
            if (flag.isSwitch()) {
                continue;
            }
            ArgumentType<S, ?> inputType = flag.flagData().inputType();
            if (inputType == null) {
                max = Math.max(max, 1);
                continue;
            }
            max = Math.max(max, Math.max(1, inputType.getNumberOfParametersToConsume(flag)));
        }
        return max;
    }

    /** Drains without looking for flags among the values; used by completion, which tolerates partial input. */
    public static <S extends CommandSource> @NotNull List<String> drain(@NotNull RawInputStream<S> stream, int count) {
        return drain(stream, count, token -> false);
    }

    /**
     * Pulls the value of {@code flags} off {@code stream}, which has just read their token, taking
     * as many tokens as {@link FlagValueSpans} grants them in the current walk.
     *
     * @param position         the last node read before the flags
     * @param isRegisteredFlag tells which tokens cannot be a value; a repeated walk rejects every flag of the command
     * @return the tokens, or an empty list if the value is missing
     * @since 4.5.0
     */
    @ApiStatus.Internal
    public static <S extends CommandSource> @NotNull List<String> drain(
            @NotNull RawInputStream<S> stream,
            @NotNull Collection<FlagArgument<S>> flags,
            @NotNull Node<S> position,
            @NotNull Predicate<String> isRegisteredFlag
    ) {
        FlagValueSpans<S> spans = stream.flagValueSpans();
        return drain(
                stream,
                spans.tokenCount(stream, flags, position),
                token -> isRegisteredFlag.test(token) || spans.isTryingAlternatives() && spans.isFlagOfCommand(token, position)
        );
    }

    /**
     * Pulls {@code count} tokens off {@code stream} (advancing it), returning
     * them as an immutable list. Returns an empty list (no advance) if the
     * stream lacks enough tokens, or if one of them is itself a registered
     * flag — the caller treats that as "value missing" and fails the value flag.
     */
    public static <S extends CommandSource> @NotNull List<String> drain(
            @NotNull RawInputStream<S> stream,
            int count,
            @NotNull Predicate<String> isRegisteredFlag
    ) {
        if (count <= 0 || stream.remaining() < count) {
            return List.of();
        }
        int start = stream.getRawIndex();
        List<String> tokens = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            String token = stream.next();
            if (isRegisteredFlag.test(token)) {
                stream.setRawIndex(start);
                return List.of();
            }
            tokens.add(token);
        }
        return tokens;
    }

    /** The failure for a value flag that was typed without (all of) its value. */
    public static @NotNull ResponseException missingValue(@NotNull FlagArgument<?> flag) {
        return ResponseException.of(ResponseKey.MISSING_FLAG_INPUT).withPlaceholder("flags", flag.getName());
    }

    /**
     * Joined display form of the drained value tokens — used as the
     * {@code rawInput} carried on a {@link ParseResult} so error messages
     * include the full multi-token span the user typed.
     */
    public static @NotNull String join(@Nullable List<String> tokens) {
        if (tokens == null || tokens.isEmpty()) {
            return "";
        }
        return String.join(" ", tokens);
    }

    /**
     * Builds the cursor handed to the value flag's inner type. Always backed
     * by the drained list so the inner type can use multi-token consumption
     * (via {@link Cursor#collect} / repeated {@link Cursor#next}) without
     * leaking into the outer parse stream.
     */
    public static <S extends CommandSource> @NotNull Cursor<S> cursor(@NotNull CommandContext<S> ctx, @NotNull List<String> tokens) {
        return Cursor.of(ctx, tokens);
    }

    /**
     * Like {@link #cursor(CommandContext, List)}, but for a value that was taken out of {@code stream}: the cursor
     * knows how it was typed, which the quoting rules of a value need.
     *
     * @param start the index of the first value token in the stream, or {@code -1} if the value is not a token of
     *              its own, like in {@code --name=value}
     * @since 4.6.0
     */
    public static <S extends CommandSource> @NotNull Cursor<S> cursor(
            @NotNull RawInputStream<S> stream,
            int start,
            @NotNull List<String> tokens
    ) {
        return start < 0 ? cursor(stream.getContext(), tokens) : stream.flagValueCursor(start, start + tokens.size());
    }
}
