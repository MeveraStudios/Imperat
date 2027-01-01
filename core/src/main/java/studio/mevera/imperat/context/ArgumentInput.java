package studio.mevera.imperat.context;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.annotations.types.Context;
import studio.mevera.imperat.util.StringUtils;

import java.util.Iterator;
import java.util.List;

/**
 * Represents a custom data structure made specifically
 * for handling the arguments entered by the {@link CommandSource}
 */
@ApiStatus.AvailableSince("1.0.0")
@Context
public interface ArgumentInput extends List<String>, Cloneable {

    static ArgumentInput parse(String[] rawArguments) {
        return StringUtils.parseToQueue(String.join(" ", rawArguments), false);
    }

    static ArgumentInput parse(String string) {
        return StringUtils.parseToQueue(string, false);
    }

    static ArgumentInput parseAutoCompletion(String[] argumentsOnly, boolean extraLastSpace) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < argumentsOnly.length; i++) {
            var arg = argumentsOnly[i];
            builder.append(arg);
            if (!extraLastSpace) {
                if (i != argumentsOnly.length - 1) {
                    builder.append(" ");
                }
            } else {
                builder.append(" ");
            }
        }
        return parseAutoCompletion(builder.toString(), extraLastSpace);
    }

    static ArgumentInput parseAutoCompletion(String string, boolean extraLastSpace) {
        if (string.isEmpty()) {
            return StringUtils.parseToQueue("", true);
        }
        return StringUtils.parseToQueue(string, true, extraLastSpace);
    }

    /**
     * @return a new, empty {@link ArgumentInput}.
     */
    static ArgumentInput of(String originalLine) {
        return new ArgumentInputImpl(originalLine);
    }

    /**
     * @param originalLine the line as it was typed
     * @param tokens       the tokens of that line, in order
     * @return a new {@link ArgumentInput} of these tokens that knows how they were typed
     * @since 4.5.0
     */
    @ApiStatus.Internal
    static ArgumentInput of(@NotNull String originalLine, @NotNull List<TypedToken> tokens) {
        return new ArgumentInputImpl(originalLine, tokens.stream().map(TypedToken::value).toList(), tokens);
    }

    /**
     * Creates an input queue whose original line and first raw token are the same value.
     * This is used when a parameter type needs cursor-based parsing over a single already-resolved token.
     *
     * @param rawArgument the raw token to expose through the queue
     * @return a new {@link ArgumentInput} containing exactly one raw token
     */
    static ArgumentInput single(String rawArgument) {
        return new ArgumentInputImpl(rawArgument, rawArgument);
    }

    /**
     * @return a new, empty {@link ArgumentInput}.
     */
    static ArgumentInput empty() {
        return new ArgumentInputImpl();
    }

    String getOriginalRaw();

    /**
     * Fetches the element at the specified index
     *
     * @param index the index
     * @param def   the default element
     * @return the element at the specified index.
     */
    default @Nullable String getOr(int index, @Nullable String def) {
        if (index < 0 || index >= size()) {
            return def;
        }
        return get(index);
    }

    /**
     * Joins all present arguments in this stack
     *
     * @param delimiter Delimiter between these arguments.
     * @return The combined string
     */
    @NotNull
    String join(String delimiter);

    /**
     * Joins all present arguments in this stack, starting from
     * the specified index
     *
     * @param delimiter  Delimiter between these arguments
     * @param startIndex The start index to combine from
     * @return The combined string
     */
    @NotNull
    String join(@NotNull String delimiter, int startIndex);

    /**
     * The part of the typed line that the arguments in the half-open range {@code [from, to)} come from,
     * with the quotes, backslashes and spaces the source typed. The spaces around that part are left out.
     *
     * <p>If that is unknown, because this input was not made from a line or was changed since,
     * the arguments are joined with a single space, like {@link #join(String)} does.</p>
     *
     * @param from the index of the first argument
     * @param to   the index after the last argument
     * @return the text, empty if the range is
     * @throws IndexOutOfBoundsException if the range is not within this input
     * @since 4.5.0
     */
    default @NotNull String textAsTyped(int from, int to) {
        return String.join(" ", subList(from, to));
    }

    /**
     * How the argument at {@code index} was quoted, {@link QuoteStyle#UNKNOWN} if this input was not made from a line
     * or was changed since.
     *
     * @since 4.6.0
     */
    @ApiStatus.Internal
    default @NotNull QuoteStyle quoteStyleAt(int index) {
        return QuoteStyle.UNKNOWN;
    }

    /**
     * Returns an independent copy of this argument stack.
     *
     * @return A copy of this argument stack
     */
    @NotNull
    ArgumentInput copy();

    String pollFirst();

    String pollLast();

    @Override String getFirst();

    @Override String getLast();

    String peekFirst();

    String peekLast();

    boolean removeFirstOccurrence(Object o);

    boolean removeLastOccurrence(Object o);

    boolean offer(String s);

    String remove();

    String poll();

    String element();

    String peek();

    void push(String s);

    String pop();

    Iterator<String> descendingIterator();
}
