package studio.mevera.imperat;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandRegistry;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.exception.DuplicateCommandException;
import studio.mevera.imperat.util.Preconditions;
import studio.mevera.imperat.util.StringUtils;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;

/**
 * In-memory {@link CommandRegistry} keyed by lowercase command name, alias,
 * and shortcut. Default implementation used by {@code BaseImperat} when the
 * embedder does not supply a custom registry.
 *
 * <p>Every label has exactly one owner: registering a different command under a
 * taken label throws {@link DuplicateCommandException} and changes nothing.
 * Labels are compared case-insensitively ({@link Locale#ROOT}); a
 * {@code namespace:} prefix is ignored on lookup and removal.</p>
 *
 * <p>Thread-safe: writers are serialised and publish a new immutable snapshot, so
 * readers never lock and never observe a half-applied registration.</p>
 */
final class MapCommandRegistry<S extends CommandSource> implements CommandRegistry<S> {

    /** Immutable snapshot; replaced, never modified, by the synchronized writers. */
    private volatile Map<String, Registration<S>> labels = Map.of();

    @Override
    public synchronized void register(@NotNull Command<S> command) {
        Map<String, Registration<S>> claimed = new LinkedHashMap<>();
        claimed.put(normalize(command.getName()), new Registration<>(command, command));
        for (var alias : command.aliases()) {
            claimed.put(normalize(alias), new Registration<>(command, command));
        }
        for (var shortcut : command.getAllShortcuts()) {
            claimed.put(normalize(shortcut.getName()), new Registration<>(command, shortcut));
        }

        // Check every label before touching the map, so a rejected command leaves no trace.
        claimed.keySet().forEach(label -> {
            Registration<S> existing = labels.get(label);
            if (existing != null && existing.owner() != command) {
                throw new DuplicateCommandException(label, command.getName(), existing.owner().getName());
            }
        });

        Map<String, Registration<S>> next = without(command);
        next.putAll(claimed);
        publish(next);
    }

    @Override
    public synchronized void unregister(@NotNull String name) {
        Preconditions.notNull(name, "commandToRemove");
        Registration<S> registration = find(name);
        if (registration != null) {
            publish(without(registration.owner()));
        }
    }

    @Override
    public synchronized void clear() {
        labels = Map.of();
    }

    @Override
    public @Nullable Command<S> get(@NotNull String name) {
        Registration<S> registration = find(name);
        return registration == null ? null : registration.target();
    }

    @Override
    public @NotNull Collection<? extends Command<S>> values() {
        // Multiple labels (canonical + aliases) point to the same command;
        // collapse to one entry. Insertion-ordered for stable visualization.
        Collection<Command<S>> commands = new LinkedHashSet<>();
        labels.values().forEach(registration -> commands.add(registration.target()));
        return commands;
    }

    private @Nullable Registration<S> find(String name) {
        String label = normalize(StringUtils.stripNamespace(name));
        Registration<S> registration = labels.get(label);
        if (registration != null) {
            return registration;
        }
        // Aliases added to a command after it was registered.
        for (Registration<S> candidate : labels.values()) {
            if (candidate.target().hasName(label)) {
                return candidate;
            }
        }
        return null;
    }

    private Map<String, Registration<S>> without(Command<S> owner) {
        Map<String, Registration<S>> copy = new LinkedHashMap<>(labels);
        copy.values().removeIf(registration -> registration.owner() == owner);
        return copy;
    }

    private void publish(Map<String, Registration<S>> next) {
        labels = Collections.unmodifiableMap(next);
    }

    private static String normalize(String label) {
        return label.trim().toLowerCase(Locale.ROOT);
    }

    /** What a label resolves to ({@code target}) and which registration it belongs to ({@code owner}). */
    private record Registration<S extends CommandSource>(Command<S> owner, Command<S> target) {
    }
}
