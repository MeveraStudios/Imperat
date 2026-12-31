package studio.mevera.imperat.context.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.type.CompletableFutureArgument;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.ExecutionContext;
import studio.mevera.imperat.context.SuggestionContext;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.function.Supplier;

/**
 * The parse failures of the {@code CompletableFuture} arguments of one execution, each of which its
 * source is told about exactly once.
 *
 * <p>Such a parse fails on another thread and at any time. It may also belong to a {@link ParseAttempt}
 * that the tree gave up, or to an execution that stops before its handler. A failure is therefore held
 * until the handler is about to start. From then on, it is reported as soon as it happens, unless the
 * handler receives the outcome of another attempt.</p>
 *
 * <p>The handler gets the same failure from its future and may let it escape. The error handling asks
 * {@link #isReported} to leave out what the source already knows.</p>
 *
 * <p>Thread-safe: parses fail on worker threads while the handler runs on its own.</p>
 *
 * @param <S> the command-source type
 * @since 4.5.0
 */
@ApiStatus.Internal
public final class FutureFailures<S extends CommandSource> {

    /** The failures of the execution whose handler threw what the current thread handles. */
    private static final ThreadLocal<FutureFailures<?>> HANDLED_EXECUTION = new ThreadLocal<>();

    /** What the current thread is reporting. A type may throw the same exception for several arguments, which all count. */
    private static final ThreadLocal<Throwable> BEING_REPORTED = new ThreadLocal<>();

    private final Map<Binding, ParseAttempt> received = new HashMap<>();
    private final List<Failure> held = new ArrayList<>();
    private final List<Throwable> reported = new ArrayList<>();
    private @Nullable ExecutionContext<S> started;

    FutureFailures() {
    }

    /**
     * Takes note of a failed parse. Call this before failing the future: whoever sees the future
     * fail can then rely on {@link #isReported}.
     *
     * @param context the context the argument was parsed with
     * @param attempt the attempt that the parse was {@linkplain ParseAttempt#current() started} in
     * @param cause   what the parse threw
     */
    public static <S extends CommandSource> void add(
            @NotNull CommandContext<S> context,
            @Nullable ParseAttempt attempt,
            @NotNull Throwable cause
    ) {
        if (context instanceof SuggestionContext<S>) {
            // The sender is still typing: only an execution has errors to report.
            return;
        }
        if (context instanceof ExecutionContextImpl<S> execution) {
            execution.futureFailures().add(new Failure(attempt, cause));
            return;
        }
        // The context of a custom ContextFactory cannot hold the failure back.
        report(context, cause);
    }

    /**
     * Reports the failures so far, and lets later ones be reported when they happen.
     *
     * @param context the execution whose handler runs next
     */
    public static <S extends CommandSource> void reportFromNowOn(@NotNull ExecutionContext<S> context) {
        if (context instanceof ExecutionContextImpl<S> execution) {
            execution.futureFailures().start(context);
        }
    }

    /**
     * Whether the source already knows about an error, because it is the failure of a future argument
     * that was reported before. What {@code join()}, {@code get()} or a reflective call wrap around
     * the failure makes no difference, an exception that the handler raises because of it does.
     *
     * @param context the context the error is handled with
     * @param error   the error to handle
     * @return whether reporting the error would repeat an earlier message
     */
    public static boolean isReported(@Nullable CommandContext<?> context, @NotNull Throwable error) {
        FutureFailures<?> failures = context instanceof ExecutionContextImpl<?> execution
                                             ? execution.futureFailures()
                                             : HANDLED_EXECUTION.get();
        return failures != null && failures.contains(unwrap(error));
    }

    /**
     * Handles what a handler threw with the context that its execution was started from. That context
     * does not know the execution, so {@link #isReported} looks at the execution instead.
     *
     * @param context  the execution whose handler threw
     * @param handling handles the error on the current thread
     * @return the result of the handling
     */
    public static <T> T handlingErrorOf(@NotNull ExecutionContext<?> context, @NotNull Supplier<T> handling) {
        FutureFailures<?> outer = HANDLED_EXECUTION.get();
        set(HANDLED_EXECUTION, context instanceof ExecutionContextImpl<?> execution ? execution.futureFailures() : null);
        try {
            return handling.get();
        } finally {
            set(HANDLED_EXECUTION, outer);
        }
    }

    private static <T> void set(ThreadLocal<T> local, @Nullable T value) {
        if (value == null) {
            local.remove();
        } else {
            local.set(value);
        }
    }

    /**
     * Notes that the handler receives the outcome of an attempt, instead of an earlier one that was
     * bound to the same name.
     *
     * @param argument the argument that was parsed
     * @param attempt  the attempt, or {@code null} if the value did not come from a type
     */
    synchronized void receive(Argument<S> argument, @Nullable ParseAttempt attempt) {
        received.put(new Binding(argument.getName(), argument.isFlag()), attempt);
    }

    private void add(Failure failure) {
        ExecutionContext<S> context;
        synchronized (this) {
            if (started == null) {
                held.add(failure);
                return;
            }
            context = started;
        }
        report(context, failure);
    }

    private void start(ExecutionContext<S> context) {
        List<Failure> early;
        synchronized (this) {
            started = context;
            early = List.copyOf(held);
            held.clear();
        }
        early.forEach(failure -> report(context, failure));
    }

    private void report(ExecutionContext<S> context, Failure failure) {
        if (isGivenUp(context, failure.attempt())) {
            return;
        }
        report(context, failure.cause());
        synchronized (this) {
            reported.add(unwrap(failure.cause()));
        }
    }

    /**
     * Whether the handler does not receive the outcome of an attempt. That is only known of what the
     * tree parsed for this execution. A default value, or a future that a processor or a type creates
     * in its own way, has no such attempt and is never left out.
     */
    private synchronized boolean isGivenUp(ExecutionContext<S> context, @Nullable ParseAttempt attempt) {
        return attempt != null && attempt.isPartOf(context) && !received.containsValue(attempt);
    }

    private synchronized boolean contains(Throwable failure) {
        return failure != BEING_REPORTED.get() && reported.stream().anyMatch(known -> known == failure);
    }

    private static <S extends CommandSource> void report(CommandContext<S> context, Throwable cause) {
        var config = context.imperatConfig();
        Throwable outer = BEING_REPORTED.get();
        set(BEING_REPORTED, unwrap(cause));
        try {
            config.handleExecutionError(cause, context, CompletableFutureArgument.class, "parse");
        } catch (Throwable brokenHandler) {
            config.getThrowablePrinter().print(brokenHandler);
        } finally {
            set(BEING_REPORTED, outer);
        }
    }

    private static Throwable unwrap(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null && onlyPassesOn(current, current.getCause())) {
            current = current.getCause();
        }
        return current;
    }

    /** Whether an exception says nothing that its cause does not. */
    private static boolean onlyPassesOn(Throwable error, Throwable cause) {
        return error instanceof CompletionException
                       || error instanceof ExecutionException
                       || error instanceof InvocationTargetException
                       // A method caller rethrows a checked exception, such as the one of get(), like this.
                       || error.getClass() == RuntimeException.class && cause.toString().equals(error.getMessage())
                       // While assertions are enabled, a coroutine rethrows a copy with the original as its cause.
                       || error.getClass() == cause.getClass() && Objects.equals(error.getMessage(), cause.getMessage());
    }

    private record Failure(@Nullable ParseAttempt attempt, Throwable cause) {

    }

    /** How a handler looks up a value. A flag may have the name of another argument. */
    private record Binding(String name, boolean flag) {

    }
}
