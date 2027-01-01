package studio.mevera.imperat.backend.capability.impl;

import com.mojang.brigadier.CommandDispatcher;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.PluginIdentifiableCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.command.Command;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * The command tree of a running Paper server, between two {@code COMMANDS} lifecycle events.
 *
 * <p>Paper's registrar throws as soon as the event is over. Before the server fires the event again, it
 * opens the registrar with {@code setValid()}, a public method that is not part of the API. This class
 * does the same for the time of one registration.</p>
 *
 * <p>Adding nodes to the registrar's dispatcher would not need that method, but Paper takes such a node
 * for a vanilla command: it has no owner in the command map, and there it asks for the permission
 * {@code minecraft.command.<name>}, which breaks {@code Bukkit.dispatchCommand} on 1.21.4.</p>
 */
final class PaperCommandTree {

    private final Plugin plugin;
    private final AtomicBoolean playersOutdated = new AtomicBoolean();
    private volatile @Nullable Published published;

    /** The registrar of the last event, and the dispatcher it wrote to: the one the server uses since then. */
    private record Published(Commands registrar, CommandDispatcher<CommandSourceStack> dispatcher) {
    }

    PaperCommandTree(@NotNull Plugin plugin) {
        this.plugin = plugin;
    }

    /** Has to be called during every event, with its registrar. */
    void publishedBy(@NotNull Commands registrar) {
        published = new Published(registrar, registrar.getDispatcher());
    }

    /** False until the first event, which registers everything that is queued by then. */
    boolean isPublished() {
        return published != null;
    }

    /** Runs {@code change} right away on a thread that ticks the server, and in the next tick for any other thread. */
    void onServerThread(@NotNull Runnable change) {
        if (Bukkit.isPrimaryThread()) {
            change.run();
        } else {
            Bukkit.getGlobalRegionScheduler().execute(plugin, change);
        }
    }

    /**
     * Runs {@code registration} with a registrar that accepts commands.
     *
     * @return false, without running it, when the server offers no safe way to do that now. The next
     *         event is then the first chance to register anything.
     */
    boolean register(@NotNull Consumer<Commands> registration) {
        Published current = published;
        if (current == null) {
            return false;
        }
        // All plugins share the registrar, and Folia ticks regions in parallel: one must not close it on another.
        synchronized (current.registrar) {
            boolean open = openDispatcher(current.registrar) != null;
            if (!open && !call(current.registrar, "setValid")) {
                return false;
            }
            try {
                if (openDispatcher(current.registrar) != current.dispatcher) {
                    // The server is reloading: another thread builds the next tree, and its event follows.
                    return false;
                }
                registration.accept(current.registrar);
                return true;
            } finally {
                // Never close it on a reload that has started in the meantime.
                if (!open && openDispatcher(current.registrar) == current.dispatcher) {
                    call(current.registrar, "invalidate");
                }
            }
        }
    }

    /** The dispatcher the registrar writes to, or {@code null} while it is closed. */
    private static @Nullable CommandDispatcher<CommandSourceStack> openDispatcher(Commands registrar) {
        try {
            return registrar.getDispatcher();
        } catch (IllegalStateException closed) {
            return null;
        }
    }

    private static boolean call(Commands registrar, String method) {
        try {
            registrar.getClass().getMethod(method).invoke(registrar);
            return true;
        } catch (ReflectiveOperationException unsupported) {
            return false;
        }
    }

    /** Paper replaces a command that is registered again, but keeps the aliases it already has. */
    void removeAliases(@NotNull Command<?> command) {
        remove(command.aliases());
    }

    /** Removes every label of the command that belongs to the plugin. */
    void remove(@NotNull Command<?> command) {
        remove(List.of(command.getName()));
        removeAliases(command);
    }

    private void remove(Collection<String> names) {
        Map<String, org.bukkit.command.Command> knownCommands = Bukkit.getCommandMap().getKnownCommands();
        String namespace = plugin.getName().toLowerCase(Locale.ROOT) + ":";
        for (String name : names) {
            for (String label : List.of(name, namespace + name)) {
                // PluginCommand is a plugin.yml command, never something Imperat registered.
                if (knownCommands.get(label) instanceof PluginIdentifiableCommand entry
                            && !(entry instanceof PluginCommand)
                            && entry.getPlugin() == plugin) {
                    knownCommands.remove(label);
                }
            }
        }
    }

    /**
     * Sends the changed tree to the online players in the next tick. That is once for all changes until
     * then, and after them: Paper may read the tree on another thread while it builds the packet.
     */
    void updatePlayers() {
        if (Bukkit.getOnlinePlayers().isEmpty() || !playersOutdated.compareAndSet(false, true)) {
            return;
        }
        if (!plugin.isEnabled()) {
            flushPlayerUpdate();
            return;
        }
        try {
            Bukkit.getGlobalRegionScheduler().execute(plugin, this::flushPlayerUpdate);
        } catch (RuntimeException e) {
            playersOutdated.set(false);
            reportUpdateFailure(e);
        }
    }

    /** Sends an update that is still waiting now, for a plugin that will not see another tick. */
    void flushPlayerUpdate() {
        if (!playersOutdated.compareAndSet(true, false)) {
            return;
        }
        try {
            sendToPlayers();
        } catch (RuntimeException e) {
            reportUpdateFailure(e);
        }
    }

    private void sendToPlayers() {
        if (Bukkit.isStopping()) {
            return;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (Bukkit.isOwnedByCurrentRegion(player)) {
                player.updateCommands();
            } else {
                player.getScheduler().execute(plugin, player::updateCommands, null, 1L);
            }
        }
    }

    /** Outdated suggestions must not undo a registration that worked, so the failure ends here. */
    private void reportUpdateFailure(RuntimeException failure) {
        plugin.getLogger().log(Level.WARNING, "Could not send the changed commands to the online players", failure);
    }
}
