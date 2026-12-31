package studio.mevera.imperat.command

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import studio.mevera.imperat.context.CommandSource
import studio.mevera.imperat.context.ExecutionContext
import studio.mevera.imperat.context.internal.FutureFailures
import studio.mevera.imperat.util.ImperatDebugger
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

/**
 * RootCommand coordinator that executes commands in a coroutine scope.
 * Provides proper structured concurrency and automatic cleanup.
 */
class CoroutineCommandCoordinator<S : CommandSource>(
    val scope: CoroutineScope
) : CommandCoordinator<S> {
    override fun coordinate(context: ExecutionContext<S>, execution: CommandExecution<S>) {
        scope.launch {
            try {
                execution.execute(context.source(), context)
            } catch (e: Exception) {
                if (FutureFailures.isReported(context, e)) {
                    return@launch
                }
                ImperatDebugger.error(
                    CoroutineCommandCoordinator::class.java,
                    "execute",
                    e
                )
                throw e
            }
        }
    }

    override fun coordinateAsync(context: ExecutionContext<S>, execution: CommandExecution<S>): CompletionStage<Void> =
        scope.launchToFuture {
            execution.execute(context.source(), context)
            null
        }
}

/**
 * Runs [block] in a coroutine and completes the future with its result. A failure only fails the future: the scope
 * would report it a second time, and cancel every later command if it has no supervisor.
 */
internal fun <T> CoroutineScope.launchToFuture(block: suspend () -> T): CompletableFuture<T> {
    val future = CompletableFuture<T>()
    val job = launch {
        try {
            future.complete(block())
        } catch (error: Throwable) {
            future.completeExceptionally(error)
        }
    }
    // A scope that is cancelled before the coroutine starts never runs the block.
    job.invokeOnCompletion { cause -> cause?.let(future::completeExceptionally) }
    return future
}
