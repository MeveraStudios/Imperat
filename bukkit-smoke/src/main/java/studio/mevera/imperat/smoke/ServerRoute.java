package studio.mevera.imperat.smoke;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandException;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.command.UnknownCommandEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** Like a line typed into the console: {@code Bukkit.dispatchCommand} and the tab completion of the command map. */
final class ServerRoute implements CommandRoute, Listener {

    private final Answers answers;
    private @Nullable String rejection;

    ServerRoute(Answers answers) {
        this.answers = answers;
    }

    @Override
    public @NotNull String name() {
        return "dispatch";
    }

    @Override
    public @NotNull Outcome run(@NotNull String line) {
        answers.clear();
        rejection = null;
        try {
            if (!Bukkit.dispatchCommand(Bukkit.getConsoleSender(), line) && rejection == null) {
                rejection = "unknown command";
            }
        } catch (CommandException e) {
            // Since 26.1 Paper throws what Brigadier says about the line.
            rejection = String.valueOf(e.getCause() != null ? e.getCause() : e);
        }
        return new Outcome(answers.last(), rejection);
    }

    /**
     * Imperat executes a line that Brigadier did not accept when this event fires, so a wrong tree only shows here.
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onUnknownCommand(UnknownCommandEvent event) {
        rejection = "the server does not know '" + event.getCommandLine() + "'";
    }

    /**
     * Lacks what a suggestion provider returns: by default Imperat asks it on another thread, and the command map does not
     * wait.
     */
    @Override
    public @NotNull List<String> suggest(@NotNull String line) {
        List<String> suggestions = Bukkit.getCommandMap().tabComplete(Bukkit.getConsoleSender(), line);
        return suggestions != null ? suggestions : List.of();
    }
}
