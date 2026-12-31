package studio.mevera.imperat.command.returns;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.concurrent.CompletionException;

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
}
