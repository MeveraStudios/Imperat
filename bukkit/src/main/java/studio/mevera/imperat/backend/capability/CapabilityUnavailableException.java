package studio.mevera.imperat.backend.capability;

import org.jetbrains.annotations.NotNull;

/**
 * Thrown by {@link RegistrationCapability#initialize} when the server has the classes of the capability, but
 * does not let this plugin use it. The message names the plugin and the reason, and the
 * {@linkplain #getCause() cause} is what the server threw. {@code BukkitImperat} logs it and registers the
 * commands of the plugin in the server's command map instead.
 *
 * @since 4.5.0
 */
public final class CapabilityUnavailableException extends RuntimeException {

    /**
     * @param message names the plugin, and says why it cannot use the capability
     * @param cause   what the server threw
     */
    public CapabilityUnavailableException(@NotNull String message, @NotNull Throwable cause) {
        super(message, cause);
    }
}
