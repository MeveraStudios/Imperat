package studio.mevera.imperat;

import org.bukkit.command.PluginCommand;
import org.bukkit.command.PluginIdentifiableCommand;
import org.bukkit.plugin.Plugin;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.util.StringUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiPredicate;

/**
 * Removes from the server's shared command map only the entries one {@link BukkitImperat}
 * instance created. Everything else (server built-ins, other plugins, later replacements
 * under the same label) is left untouched.
 *
 * <p>An entry is owned when it is an {@link InternalBukkitCommand} of that instance. With
 * {@code brigadierWrappers} (modern Paper, which wraps Brigadier registrations in its own
 * command class) it is also owned when the wrapper belongs to the same plugin and carries one
 * of the command's labels.</p>
 */
final class OwnedBukkitCommands {

    private OwnedBukkitCommands() {
    }

    /** Removes every entry owned by {@code owner}. */
    static void removeAll(
            Map<String, org.bukkit.command.Command> knownCommands,
            BukkitImperat<?> owner,
            Collection<? extends Command<?>> registered,
            boolean brigadierWrappers
    ) {
        removeIf(knownCommands, (label, entry) -> {
            if (entry instanceof InternalBukkitCommand<?> internal) {
                return internal.isOwnedBy(owner);
            }
            return brigadierWrappers
                           && registered.stream().anyMatch(command -> isWrapperOf(label, entry, owner.getPlatform(), command));
        });
    }

    /** Removes the entries {@code owner} created for {@code command}. */
    static void remove(
            Map<String, org.bukkit.command.Command> knownCommands,
            BukkitImperat<?> owner,
            Command<?> command,
            boolean brigadierWrappers
    ) {
        removeIf(knownCommands, (label, entry) -> {
            if (entry instanceof InternalBukkitCommand<?> internal) {
                return internal.isOwnedBy(owner) && internal.imperatCommand.getName().equalsIgnoreCase(command.getName());
            }
            return brigadierWrappers && isWrapperOf(label, entry, owner.getPlatform(), command);
        });
    }

    private static boolean isWrapperOf(String label, org.bukkit.command.Command entry, Plugin plugin, Command<?> command) {
        // PluginCommand is a plugin.yml command, never something Imperat registered.
        if (entry instanceof PluginCommand
                    || !(entry instanceof PluginIdentifiableCommand identifiable)
                    || identifiable.getPlugin() != plugin) {
            return false;
        }
        String bareLabel = StringUtils.stripNamespace(label);
        boolean ownNamespace = bareLabel.length() == label.length()
                                       || label.toLowerCase(Locale.ROOT)
                                                  .startsWith(plugin.getName().toLowerCase(Locale.ROOT) + ":");
        return ownNamespace && command.hasName(bareLabel);
    }

    private static void removeIf(
            Map<String, org.bukkit.command.Command> knownCommands,
            BiPredicate<String, org.bukkit.command.Command> owned
    ) {
        // Snapshot first: Paper's map is a live view over the Brigadier dispatcher.
        List<Map.Entry<String, org.bukkit.command.Command>> entries = new ArrayList<>(knownCommands.entrySet());
        for (var entry : entries) {
            if (owned.test(entry.getKey(), entry.getValue())) {
                knownCommands.remove(entry.getKey());
            }
        }
    }
}
