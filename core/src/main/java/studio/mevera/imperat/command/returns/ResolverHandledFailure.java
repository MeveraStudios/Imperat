package studio.mevera.imperat.command.returns;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

/**
 * The failure of a stage that a {@link ReturnResolver} deals with. The result of the execution holds its
 * cause, and the error handling is not told about it.
 *
 * @since 4.5.0
 */
@ApiStatus.Internal
public final class ResolverHandledFailure extends CompletionException {

    public ResolverHandledFailure(@NotNull Throwable cause) {
        super(cause);
    }

    /**
     * Finds such a failure, also if a coordinator has wrapped it once more.
     *
     * @return the failure, or {@code null} if {@code error} is another one
     */
    public static @Nullable ResolverHandledFailure in(@Nullable Throwable error) {
        Throwable current = error;
        while (current instanceof CompletionException || current instanceof ExecutionException) {
            if (current instanceof ResolverHandledFailure failure) {
                return failure;
            }
            current = current.getCause();
        }
        return null;
    }
}
