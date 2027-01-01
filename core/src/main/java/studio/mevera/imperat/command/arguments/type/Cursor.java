package studio.mevera.imperat.command.arguments.type;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.context.ArgumentInput;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.QuoteStyle;

import java.util.List;
import java.util.NoSuchElementException;

/**
 * A focused, transactional input cursor handed to {@link ArgumentType#parse}
 * during command tree traversal. The cursor exposes the run of raw input
 * tokens that the tree has allocated to a specific argument and lets the
 * argument type consume them at its own pace.
 *
 * <h2>Design rules</h2>
 * <ol>
 *   <li><b>Token-level only.</b> The cursor never exposes character-level
 *       navigation, parameter-list awareness, or pathway shape. Argument types
 *       that need character-level work (e.g. selector parsing) construct a
 *       {@code CharStream} from {@link #next()} themselves; the tree owns
 *       parameter-list and pathway concerns.</li>
 *   <li><b>Transactional snapshot/commit.</b> Argument types receive a
 *       detached {@link #snapshot}; advancing the snapshot does not affect
 *       the underlying stream. The tree commits the snapshot back via
 *       {@link #commitFrom} only on a successful parse, so a thrown exception
 *       cleanly rolls back partial advancement without any explicit reset.</li>
 * </ol>
 *
 * <h2>The token budget</h2>
 * The cursor's read range is bounded by a per-argument <b>token budget</b>
 * computed by the tree from {@link ArgumentType#getNumberOfParametersToConsume}
 * (or, for greedy types, from reservation/discrimination logic). Reading past
 * the budget yields {@code null} from {@link #peek}/{@link #nextOrNull} and
 * throws from {@link #next}. Argument types are expected to consume between 0
 * and {@code budget} tokens; the tree advances the underlying input by the
 * cursor's actual final position via {@link #commitFrom}.
 *
 * <h2>Snapshot / commit lifecycle</h2>
 * The framework's parse entry point follows this protocol:
 * <pre>{@code
 * Cursor<S> root = Cursor.of(ctx, allocatedTokens); // tree-side
 * Cursor<S> probe = root.snapshot();                // detached copy
 * try {
 *     T value = type.parse(ctx, arg, probe);       // user-side advances probe
 *     root.commitFrom(probe);                      // success → adopt position
 * } catch (CommandException ex) {
 *     // failure → drop probe, root keeps its original position
 * }
 * }</pre>
 * The {@code probe} given to user code shares the same immutable token list
 * as {@code root} but carries an independent mutable position. {@link #commitFrom}
 * verifies the same-source rule and copies the position over. Throwing from
 * {@code parse} cleanly rolls back: the framework simply discards {@code probe}.
 *
 * <h2>Thread-safety contract</h2>
 * Implementations are <b>not thread-safe</b>. A cursor (including any
 * {@link #snapshot}) is bound to the thread that received it from the tree
 * and must not be shared with worker threads. In particular:
 * <ul>
 *   <li><b>Do not hand a cursor or its snapshot to another thread.</b> Even
 *       though {@link #snapshot} produces a detached position, the parent
 *       cursor is also referenced by the tree, which reads {@link #position}
 *       immediately after {@code parse} returns to know how far to advance
 *       the underlying input stream. Worker mutations would race with that
 *       read and silently steal tokens from downstream arguments.</li>
 *   <li><b>For async / off-thread work, {@link #split} off the tokens on the
 *       calling thread first</b>, which gives the worker a cursor of its own:
 *       <pre>{@code
 *       int n = Math.min(cursor.remaining(), innerType.getNumberOfParametersToConsume(arg));
 *       Cursor<S> own = cursor.split(n);
 *       CompletableFuture.supplyAsync(() -> innerType.parse(ctx, arg, own));
 *       }</pre>
 *       This is exactly how {@code CompletableFutureArgument} hands work to
 *       a worker — the calling thread settles the budget commitment, the
 *       worker gets an isolated cursor over a frozen token list.</li>
 *   <li><b>Same applies to default-value resolution and value-flag parsing</b>
 *       — both construct dedicated cursors via {@link #single} / {@link #of}
 *       rather than reusing the parent walk's cursor.</li>
 * </ul>
 *
 * @param <S> the command source type
 * @since 4.1.0
 */
public sealed interface Cursor<S extends CommandSource> permits CursorImpl {

    /**
     * Constructs a cursor over the given token list with the given budget.
     * Both arguments must come from the tree; argument types should not call
     * this directly.
     */
    static <S extends CommandSource> Cursor<S> of(
            @NotNull CommandContext<S> context,
            @NotNull List<String> tokens
    ) {
        return new CursorImpl<>(context, List.copyOf(tokens), null, 0, 0);
    }

    /**
     * Constructs a cursor over the arguments of {@code input} in the half-open range {@code [from, to)}.
     * Unlike a cursor over a list of tokens it also knows how they were typed, see {@link #textAsTyped}.
     * The input must not change as long as the cursor is in use. Argument types should not call this
     * directly.
     *
     * @since 4.5.0
     */
    static <S extends CommandSource> Cursor<S> of(
            @NotNull CommandContext<S> context,
            @NotNull ArgumentInput input,
            int from,
            int to
    ) {
        return new CursorImpl<>(context, List.copyOf(input.subList(from, to)), input, from, 0);
    }

    /**
     * A cursor over the value of a flag, which are the tokens in the range {@code [from, to)} of {@code input}. It knows
     * how they were quoted, and its typed text is the tokens joined, without the quotes.
     *
     * @since 4.5.0
     */
    @ApiStatus.Internal
    static <S extends CommandSource> Cursor<S> flagValue(
            @NotNull CommandContext<S> context,
            @NotNull ArgumentInput input,
            int from,
            int to
    ) {
        return new CursorImpl<>(context, List.copyOf(input.subList(from, to)), input, from, 0, false);
    }

    /**
     * Convenience for delegating to an inner argument type with a single
     * already-known token (default-value parsing, value-flag parsing, etc.).
     * Returns a fresh cursor positioned at the start of the one-token list.
     */
    static <S extends CommandSource> Cursor<S> single(
            @NotNull CommandContext<S> context,
            @NotNull String token
    ) {
        return new CursorImpl<>(context, List.of(token), null, 0, 0);
    }

    /**
     * @return {@code true} if at least one more token is available within the
     *         cursor's budget.
     */
    boolean hasNext();

    /**
     * @return the index of the next token to be read, relative to this cursor's
     *         start. Always non-negative; equal to {@link #size()} at end of
     *         input.
     */
    int position();

    /**
     * @return the total number of tokens visible to this cursor (its budget).
     */
    int size();

    /**
     * @return number of tokens still available, equivalent to
     *         {@code size() - position()}.
     */
    default int remaining() {
        return size() - position();
    }

    /**
     * Returns the token at the current position without advancing, or
     * {@code null} if at end of input.
     */
    @Nullable
    String peek();

    /**
     * Returns the token at {@code position() + offset} without advancing, or
     * {@code null} if that position is out of bounds.
     */
    @Nullable
    String peekAt(int offset);

    /**
     * Reads the token at the current position and advances.
     *
     * @throws NoSuchElementException if at end of input
     */
    @NotNull
    String next();

    /**
     * Reads the token at the current position and advances. Returns
     * {@code null} at end of input (the position does not change in that
     * case).
     */
    @Nullable
    String nextOrNull();

    /**
     * Joins the next {@code count} tokens with a single space and advances
     * past them. Throws if fewer tokens remain than requested.
     */
    @NotNull
    String collect(int count);

    /**
     * Joins all remaining tokens with a single space and advances to end of
     * input. Returns an empty string if no tokens remain.
     */
    @NotNull
    String collectRemaining();

    /**
     * Returns the text of all remaining tokens as the source typed it and advances to end of input. Unlike
     * {@link #collectRemaining()} it keeps the quotes, the backslashes and every space between the tokens.
     * A type that reads its value with this method should also override {@link ArgumentType#readsTextAsTyped}.
     *
     * @return the text, empty if no tokens remain
     * @see #textAsTyped(int, int)
     * @since 4.5.0
     */
    @NotNull
    default String collectRemainingAsTyped() {
        String text = textAsTyped(position(), size());
        commitFromPosition(size());
        return text;
    }

    /**
     * Joins tokens in the half-open range {@code [from, to)} with a single
     * space, without changing the cursor position. Used by callers (typically
     * the tree) to build {@code ParseResult} input strings spanning the actual
     * consumed range.
     */
    @NotNull
    String slice(int from, int to);

    /**
     * How the next token was quoted in the typed line, {@link QuoteStyle#UNKNOWN} if that is not known or no token is
     * left.
     *
     * @since 4.5.0
     */
    @ApiStatus.Internal
    default @NotNull QuoteStyle peekQuoteStyle() {
        return QuoteStyle.UNKNOWN;
    }

    /**
     * Returns the text that the tokens in the half-open range {@code [from, to)} come from, exactly as the
     * source typed it, without changing the cursor position.
     *
     * <p>If that text is unknown, the tokens are joined like in {@link #slice}. That is the case when the
     * tokens do not follow each other in the line because a flag between them was taken out, when a
     * processor or an event changed the input, and when the value is a default. A value that a platform hands
     * over on its own, such as the option of a Discord slash command, counts as a line of its own.</p>
     *
     * @since 4.5.0
     */
    @NotNull
    String textAsTyped(int from, int to);

    /**
     * Moves the next {@code count} tokens to a cursor of their own and advances past them. The new cursor
     * does not depend on this one, so it may be handed to another thread, and it knows how its tokens were
     * typed, which gets lost in a list of tokens.
     *
     * @throws NoSuchElementException if fewer tokens remain than requested
     * @since 4.5.0
     */
    @NotNull
    Cursor<S> split(int count);

    /**
     * Returns a detached copy of this cursor at the current position. The
     * snapshot shares the same immutable token list as the parent but holds
     * its own mutable position; advancing the snapshot does not affect this
     * cursor.
     *
     * <p>The intended pattern is: callers (the tree) hand a snapshot to
     * {@link ArgumentType#parse}; on success, the caller commits the snapshot
     * back via {@link #commitFrom}; on a thrown exception the snapshot is
     * dropped and no advancement leaks back.</p>
     *
     * <p><b>Threading:</b> the snapshot is bound to the calling thread for
     * the same reason the parent cursor is — see the class-level
     * "Thread-safety contract" section. Do not pass a snapshot to a worker
     * thread; {@link #split} off the tokens you need on the calling thread
     * instead.</p>
     */
    @NotNull
    Cursor<S> snapshot();

    /**
     * Adopts the position of {@code other} into this cursor. Both cursors
     * must come from the same root via {@link #snapshot}; calling with a
     * cursor produced by an unrelated {@link #of} or {@link #single} factory
     * throws {@link IllegalArgumentException}.
     *
     * <p>Used by the framework after a successful {@code parse} to advance
     * the underlying input stream by the number of tokens the argument type
     * actually consumed. A failed parse simply omits the {@code commitFrom}
     * call — the original cursor's position is unchanged, providing
     * exception-safe rollback.</p>
     */
    void commitFrom(@NotNull Cursor<S> other);

    /**
     * @return the command context associated with the parse.
     */
    @NotNull
    CommandContext<S> context();

    void commitFromPosition(int pos);
}
