package studio.mevera.imperat.command;

import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.ExecutionContext;
import studio.mevera.imperat.exception.CommandException;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicReference;

/**
 * An execution whose caller wants to know when it has finished. A {@link CommandCoordinator} runs it like any
 * other, so it only has to know when {@link #execute} has returned and not what the handler has left to do.
 */
final class AwaitedExecution<S extends CommandSource> implements CommandExecution<S> {

    private final CommandExecution<S> execution;
    private final AtomicReference<CompletableFuture<Void>> awaited = new AtomicReference<>();

    AwaitedExecution(CommandExecution<S> execution) {
        this.execution = execution;
    }

    /** Only the first run that does not throw is awaited. Every other one has nobody to report its failure, and does so itself. */
    @Override
    public void execute(S source, ExecutionContext<S> context) throws CommandException {
        CompletableFuture<Void> completion = new CompletableFuture<>();
        if (!awaited.compareAndSet(null, completion)) {
            execution.execute(source, context);
            return;
        }
        try {
            execution.executeAsync(source, context).whenComplete((ignored, error) -> {
                if (error == null) {
                    completion.complete(null);
                } else {
                    completion.completeExceptionally(error);
                }
            });
        } catch (Throwable error) {
            // The coordinator decides what becomes of it. If it tries again, that run is the one to wait for.
            awaited.compareAndSet(completion, null);
            completion.complete(null);
            throw error;
        }
    }

    /** For a coordinator that waits for the execution on its own and passes on its failure. */
    @Override
    public CompletionStage<Void> executeAsync(S source, ExecutionContext<S> context) throws CommandException {
        return execution.executeAsync(source, context);
    }

    /**
     * Call this once the coordinator is done. A run that has not started by then is not awaited.
     *
     * @return a stage that completes when the awaited run has finished
     */
    CompletionStage<Void> completion() {
        awaited.compareAndSet(null, CompletableFuture.completedFuture(null));
        return awaited.get();
    }
}
