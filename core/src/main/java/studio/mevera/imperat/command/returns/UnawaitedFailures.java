package studio.mevera.imperat.command.returns;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.command.CommandExecution;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.ExecutionContext;

import java.util.concurrent.CompletionStage;

/**
 * Reports the failure of a handler that goes on after its caller has stopped waiting for it.
 *
 * @since 4.5.0
 */
@ApiStatus.Internal
public final class UnawaitedFailures {

    private UnawaitedFailures() {
    }

    /** Tells the error handling if {@code completion} fails, unless a {@link ReturnResolver} deals with that. */
    public static <S extends CommandSource> void report(@NotNull ExecutionContext<S> context, @NotNull CompletionStage<Void> completion) {
        completion.whenComplete((ignored, error) -> {
            if (error == null || error instanceof ResolverHandledFailure) {
                return;
            }
            var config = context.imperatConfig();
            try {
                config.handleExecutionError(error, context, CommandExecution.class, "execute");
            } catch (Throwable brokenHandler) {
                // Nobody else would see it on the thread that completed the stage.
                config.getThrowablePrinter().print(brokenHandler);
            }
        });
    }
}
