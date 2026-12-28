package studio.mevera.imperat.command;

import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.ExecutionContext;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;

/** Runs handlers on an {@link ExecutorService}. */
record ExecutorCommandCoordinator<S extends CommandSource>(@NotNull ExecutorService executorService)
        implements CommandCoordinator<S> {

    /** Fire and forget: a rejected task throws to the caller, a handler failure is reported here. */
    @Override
    public void coordinate(@NotNull ExecutionContext<S> context, @NotNull CommandExecution<S> execution) {
        submit(context, execution).whenComplete((ignored, error) -> {
            if (error != null) {
                context.imperat().config().handleExecutionError(
                        error,
                        context,
                        CommandCoordinator.class,
                        "async(executorService)"
                );
            }
        });
    }

    @Override
    public CompletionStage<Void> coordinateAsync(
            @NotNull ExecutionContext<S> context,
            @NotNull CommandExecution<S> execution
    ) {
        try {
            return submit(context, execution);
        } catch (RejectedExecutionException rejected) {
            return CompletableFuture.failedFuture(rejected);
        }
    }

    private CompletableFuture<Void> submit(ExecutionContext<S> context, CommandExecution<S> execution) {
        CompletableFuture<Void> completion = new CompletableFuture<>();
        executorService.execute(() -> {
            try {
                execution.execute(context.source(), context);
                completion.complete(null);
            } catch (Throwable error) {
                completion.completeExceptionally(error);
            }
        });
        return completion;
    }
}
