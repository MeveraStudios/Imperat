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
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.stream.Stream;

/**
 * The parse failures of the {@code CompletableFuture} arguments of one execution, each of which its
 * source is told about exactly once.
 *
 * <p>Such a parse fails on another thread and at any time. It may also belong to a pathway that lost
 * to another one, or to an execution that stops before its handler. A failure is therefore held until
 * the handler is about to start. From then on, it is reported as soon as it happens, provided that the
 * handler receives the argument.</p>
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

    private final List<Failure<S>> held = new ArrayList<>();
    private final List<Failure<S>> announced = new ArrayList<>();
    private final List<Throwable> reported = new ArrayList<>();
    private @Nullable ExecutionContext<S> started;

    FutureFailures() {
    }

    /**
     * Takes note of a failed parse. Call this before failing the future: whoever sees the future
     * fail can then rely on {@link #isReported}.
     *
     * @param context  the context the argument was parsed with
     * @param argument the argument that holds the future
     * @param input    the tokens that were parsed
     * @param cause    what the parse threw
     */
    public static <S extends CommandSource> void add(
            @NotNull CommandContext<S> context,
            @NotNull Argument<S> argument,
            @NotNull List<String> input,
            @NotNull Throwable cause
    ) {
        if (context instanceof SuggestionContext<S>) {
            // The sender is still typing: only an execution has errors to report.
            return;
        }
        if (context instanceof ExecutionContextImpl<S> execution) {
            execution.futureFailures().add(new Failure<>(argument, input, cause));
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
        return context instanceof ContextImpl<?> impl && impl.hasReported(error);
    }

    private void add(Failure<S> failure) {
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
        List<Failure<S>> early;
        synchronized (this) {
            started = context;
            early = List.copyOf(held);
            held.clear();
        }
        early.forEach(failure -> report(context, failure));
    }

    private void report(ExecutionContext<S> context, Failure<S> failure) {
        if (!receives(context, failure.argument())) {
            return;
        }
        if (announce(failure)) {
            report(context, failure.cause());
        }
        synchronized (this) {
            reported.add(unwrap(failure.cause()));
        }
    }

    /** Whether the handler can see the argument, rather than one of a pathway that was not chosen. */
    private boolean receives(ExecutionContext<S> context, Argument<S> argument) {
        return Stream.concat(context.getParsedArguments().stream(), context.getResolvedFlags().stream())
                       .anyMatch(parsed -> parsed.getOriginalArgument() == argument);
    }

    /** @return {@code false} for input that failed before: a greedy argument probes the one after it. */
    private synchronized boolean announce(Failure<S> failure) {
        if (announced.stream().anyMatch(failure::repeats)) {
            return false;
        }
        return announced.add(failure);
    }

    synchronized boolean contains(Throwable error) {
        Throwable failure = unwrap(error);
        return reported.stream().anyMatch(known -> known == failure);
    }

    private static <S extends CommandSource> void report(CommandContext<S> context, Throwable cause) {
        var config = context.imperatConfig();
        try {
            config.handleExecutionError(cause, context, CompletableFutureArgument.class, "parse");
        } catch (Throwable brokenHandler) {
            config.getThrowablePrinter().print(brokenHandler);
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

    private record Failure<S extends CommandSource>(Argument<S> argument, List<String> input, Throwable cause) {

        boolean repeats(Failure<S> other) {
            return argument == other.argument && input.equals(other.input);
        }
    }
}
