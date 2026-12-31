package studio.mevera.imperat.smoke;

import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.exception.CommandException;

/** What the future of {@link SmokeCommand#future} fails with. */
final class FailedFutureException extends CommandException {

    FailedFutureException(@NotNull String message) {
        super(message);
    }
}
