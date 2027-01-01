package studio.mevera.imperat.exception;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.responses.JdaResponseKey;

/**
 * Thrown when a command needs a slash command but ran from a text message, or the other way round.
 */
public class UnsupportedInvocationException extends CommandException {

    private final @Nullable JdaResponseKey responseKey;

    public UnsupportedInvocationException(String message) {
        super(message);
        this.responseKey = null;
    }

    /**
     * @param responseKey the key of the response that the member gets
     * @param message     describes the error to the developer
     * @since 4.5.0
     */
    public UnsupportedInvocationException(@NotNull JdaResponseKey responseKey, String message) {
        super(message);
        this.responseKey = responseKey;
    }

    /**
     * @return the key of the response that the member gets, {@code null} if it is the message of this exception
     * @since 4.5.0
     */
    public @Nullable JdaResponseKey getResponseKey() {
        return responseKey;
    }
}
