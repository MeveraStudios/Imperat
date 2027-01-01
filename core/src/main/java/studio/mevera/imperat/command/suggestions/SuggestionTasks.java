package studio.mevera.imperat.command.suggestions;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.ImperatConfig;

import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * Starts what Imperat itself computes for suggestions, where the configuration wants it.
 *
 * @see ImperatConfig#getSuggestionExecutor()
 * @since 4.5.0
 */
@ApiStatus.Internal
public final class SuggestionTasks {

    private SuggestionTasks() {
    }

    /**
     * Runs {@code task} on the suggestion executor of {@code config}, or on the default one without a configuration.
     *
     * @return what the task returns. It fails with what the task throws, and also if the executor does not accept the
     *         task, so that the caller handles both in the same way.
     */
    public static <T> @NotNull CompletableFuture<T> start(@Nullable ImperatConfig<?> config, @NotNull Supplier<T> task) {
        if (config == null) {
            return CompletableFuture.supplyAsync(task);
        }
        try {
            return CompletableFuture.supplyAsync(task, config.getSuggestionExecutor());
        } catch (RuntimeException | Error rejected) {
            return CompletableFuture.failedFuture(rejected);
        }
    }
}
