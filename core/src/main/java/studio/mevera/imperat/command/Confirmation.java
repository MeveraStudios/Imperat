package studio.mevera.imperat.command;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.util.Preconditions;

import java.time.Duration;

/**
 * That a source has to run a {@link CommandPathway} twice, as described at
 * {@link studio.mevera.imperat.annotations.types.Confirm}.
 *
 * @param timeLimit  how long the source can confirm after it was asked, more than zero
 * @param permission the permission to run the pathway without being asked, {@code null} if there is none
 * @since 4.5.0
 */
public record Confirmation(@NotNull Duration timeLimit, @Nullable String permission) {

    /**
     * @throws IllegalArgumentException if the time limit is not more than zero, as nobody could ever confirm then
     */
    public Confirmation {
        Preconditions.notNull(timeLimit, "timeLimit");
        if (!timeLimit.isPositive()) {
            throw new IllegalArgumentException("The time limit of a confirmation has to be more than zero, but is " + timeLimit);
        }
    }
}
