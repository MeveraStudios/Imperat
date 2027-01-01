package studio.mevera.imperat.backend.capability;

import org.bukkit.command.CommandSender;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.ImperatConfig;
import studio.mevera.imperat.adventure.AdventureProvider;
import studio.mevera.imperat.backend.BukkitBackend;

/**
 * Capability-aware extension of {@link BukkitBackend}. Adds reflective-
 * instantiation lifecycle (no-arg ctor + {@link #initialize}) and a
 * {@link #kind()} discriminator for diagnostics.
 *
 * <p>{@link CapabilityResolver} loads impl classes by FQN — impls
 * therefore expose a public no-arg constructor; their real wiring runs
 * inside {@code initialize}. This keeps probed-but-unselected impl
 * classes off the classloader entirely on platforms that lack their
 * dependencies (e.g. {@code ModernPaperRegistration} never loads on
 * Spigot 1.8 because the resolver never asks for it).</p>
 *
 * @since 4.0.0
 */
public interface RegistrationCapability<S extends BukkitCommandSource> extends BukkitBackend<S> {

    /**
     * Bind the impl to its owning plugin + Imperat instance. Called once
     * by the resolver after the impl is instantiated reflectively.
     *
     * @throws CapabilityUnavailableException if the server does not let {@code plugin} use this capability
     */
    void initialize(@NotNull Plugin plugin,
            @NotNull BukkitImperat<S> imperat,
            @NotNull AdventureProvider<CommandSender> adventureProvider);

    /**
     * Applies the argument types that this server has and {@link BukkitCapability#PLAIN_COMMAND_MAP} lacks. Called
     * instead of {@link #applyArgumentTypeDefaults} after {@link #initialize} threw a
     * {@link CapabilityUnavailableException}, when the commands of the plugin go to the command map. The types
     * therefore have to parse and complete without this capability.
     *
     * @since 4.5.0
     */
    default void applyCommandMapArgumentTypes(@NotNull ImperatConfig<S> config) {
    }

    /**
     * Hands the commands that were registered from a Paper bootstrapper over to the plugin, now that it is enabled.
     *
     * @throws IllegalStateException if this capability was not initialized by a bootstrapper, or if {@code plugin} cannot
     *         take over any more
     * @since 4.5.0
     */
    default void bindPlugin(@NotNull Plugin plugin) {
        throw new IllegalStateException("Only commands from a Paper bootstrapper can be bound to a plugin");
    }

    /** Identifies the capability this impl satisfies — for diagnostics. */
    @NotNull BukkitCapability kind();
}
