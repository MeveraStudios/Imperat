package studio.mevera.imperat.context.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.context.CommandContext;

/**
 * One call of a type's {@code parse}, which owns every future argument that is parsed because of it.
 *
 * <p>The tree parses an argument as often as it needs to: once for each pathway and position that may
 * match, and to see where a greedy argument ends. The handler receives the outcome of one of these
 * calls at most. The argument and its input can be the same in all of them, and a type may wrap the
 * future or parse it with an argument of its own, so only the call itself tells whose future failed.</p>
 *
 * @since 4.5.0
 */
@ApiStatus.Internal
public final class ParseAttempt {

    private static final ThreadLocal<ParseAttempt> CURRENT = new ThreadLocal<>();

    private final CommandContext<?> context;

    /**
     * @param context the context to parse with
     */
    public ParseAttempt(@NotNull CommandContext<?> context) {
        this.context = context;
    }

    /**
     * @return the attempt that the current thread works on, or {@code null} if the tree did not ask for the parse
     */
    public static @Nullable ParseAttempt current() {
        return CURRENT.get();
    }

    /**
     * Lets the current thread work on an attempt until the scope is closed.
     *
     * @param attempt the attempt, or {@code null} for a parse that the tree did not ask for
     * @return the scope, to be closed by the same thread
     */
    public static @NotNull Scope enter(@Nullable ParseAttempt attempt) {
        ParseAttempt outer = CURRENT.get();
        set(attempt);
        return () -> set(outer);
    }

    private static void set(@Nullable ParseAttempt attempt) {
        if (attempt == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(attempt);
        }
    }

    /** Whether the attempt was made for this execution, rather than for one that has started another inside a parse. */
    boolean isPartOf(CommandContext<?> execution) {
        return context == execution;
    }

    /** The time a thread works on an attempt. */
    @FunctionalInterface
    public interface Scope extends AutoCloseable {

        @Override
        void close();
    }
}
