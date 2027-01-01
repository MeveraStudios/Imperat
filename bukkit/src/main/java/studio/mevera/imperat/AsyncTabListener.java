package studio.mevera.imperat;

import com.destroystokyo.paper.event.server.AsyncTabCompleteEvent;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import studio.mevera.imperat.command.suggestions.Suggestion;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Completes the commands of one {@link BukkitImperat} for players on Paper's threads for tab completion, so that the
 * main thread does not wait for suggestion providers. Only for commands in the server's command map.
 *
 * <p>Paper asks {@link InternalBukkitCommand#tabComplete} on the main thread for everything this listener does not
 * handle: lines without an argument, commands of others, and commands the player may not use.</p>
 */
public final class AsyncTabListener<S extends BukkitCommandSource> implements Listener {

    private static final boolean SUPPORTS_TOOLTIPS = supportsTooltips();

    private final BukkitImperat<S> imperat;

    public AsyncTabListener(BukkitImperat<S> imperat) {
        this.imperat = imperat;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void asyncTabComplete(AsyncTabCompleteEvent event) {
        // Paper's console also asks the command itself when the event is handled, so it would ask the providers twice.
        if (event.isHandled() || !event.isCommand() || !(event.getSender() instanceof Player player)) {
            return;
        }
        String commandLine = event.getBuffer();
        if (commandLine.startsWith("/")) {
            commandLine = commandLine.substring(1);
        }
        int labelEnd = commandLine.indexOf(' ');
        if (labelEnd == -1 || !ownsCommand(commandLine.substring(0, labelEnd), player)) {
            return;
        }

        // If this throws, for example because a source mapper needs the main thread, the event stays open for it.
        CompletableFuture<List<Suggestion>> completions = imperat.autoCompleteWithTooltips(imperat.wrapSender(player), commandLine);
        // From here on the providers are asked. Nobody may ask them again, even if they have nothing to suggest.
        event.setHandled(true);
        List<Suggestion> suggestions = completions.join();
        if (SUPPORTS_TOOLTIPS && suggestions.stream().anyMatch(Suggestion::hasTooltip)) {
            CompletionTooltips.addTo(event, suggestions);
        } else {
            event.setCompletions(Suggestion.toValues(suggestions));
        }
    }

    private static boolean supportsTooltips() {
        try {
            return CompletionTooltips.areSupported();
        } catch (LinkageError withoutAdventure) {
            return false;
        }
    }

    /** Whether {@code label} runs a command of this instance that {@code sender} may use. */
    private boolean ownsCommand(String label, CommandSender sender) {
        // First, because Paper builds the usage of a foreign Brigadier command when it is looked up in the command map.
        if (imperat.getCommand(label) == null) {
            return false;
        }
        return BukkitUtil.COMMAND_MAP.getCommand(label) instanceof InternalBukkitCommand<?> command
                       && command.isOwnedBy(imperat)
                       && command.testPermissionSilent(sender);
    }

}
