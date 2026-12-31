package studio.mevera.imperat.command;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * The pathways, subcommands and shortcuts a command had at one moment, to take back what is added
 * to a command that is already registered.
 *
 * @since 4.5.0
 */
@ApiStatus.Internal
public final class CommandSnapshot {

    private final Runnable restore;

    private CommandSnapshot(Runnable restore) {
        this.restore = restore;
    }

    public static CommandSnapshot of(@NotNull Command<?> command) {
        return new CommandSnapshot(command instanceof CommandImpl<?> impl ? impl.snapshot() : () -> { });
    }

    /** Gives the command back what it had, and drops everything that was added since. */
    public void restore() {
        restore.run();
    }
}
