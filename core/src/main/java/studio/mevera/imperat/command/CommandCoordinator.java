package studio.mevera.imperat.command;

import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.ExecutionContext;
import studio.mevera.imperat.exception.CommandException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;

public interface CommandCoordinator<S extends CommandSource> {

    static <S extends CommandSource> CommandCoordinator<S> sync() {
        return (context, execution) -> {
            execution.execute(context.source(), context);
        };
    }

    static <S extends CommandSource> CommandCoordinator<S> async(final @NotNull ExecutorService executorService) {
        return new ExecutorCommandCoordinator<>(executorService);
    }

    void coordinate(
            @NotNull ExecutionContext<S> context,
            @NotNull CommandExecution<S> execution
    ) throws CommandException;

    /**
     * Runs the execution and reports when it has finished. Unlike {@link #coordinate}, failures
     * are not handled here: they complete the stage exceptionally and the caller reports them.
     *
     * <p>The default suits coordinators whose {@link #coordinate} returns only after the handler
     * has finished. A coordinator that defers the work must override this method.</p>
     *
     * <p>A handler may return a {@link CompletionStage} and go on after {@link CommandExecution#execute}
     * has returned. Imperat itself waits for that stage and reports its failure. Only a coordinator that
     * has to know when it completes calls {@link CommandExecution#executeAsync} instead, and passes on
     * what that returns.</p>
     *
     * @param context   the execution context
     * @param execution the handler to run
     * @return a stage that completes when {@link CommandExecution#execute} has returned, or later
     */
    default CompletionStage<Void> coordinateAsync(
            @NotNull ExecutionContext<S> context,
            @NotNull CommandExecution<S> execution
    ) {
        try {
            coordinate(context, execution);
            return CompletableFuture.completedFuture(null);
        } catch (Throwable error) {
            return CompletableFuture.failedFuture(error);
        }
    }

    @FunctionalInterface
    interface UnsafeRunnable extends Runnable {

        void runUnsafe() throws Throwable;

        @Override
        default void run() {
            try {
                runUnsafe();
            } catch (Throwable e) {
                throw new RuntimeException(e);
            }
        }
    }
}
