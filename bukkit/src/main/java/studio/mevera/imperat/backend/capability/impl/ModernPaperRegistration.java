package studio.mevera.imperat.backend.capability.impl;

import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.plugin.bootstrap.BootstrapContext;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.ImperatConfig;
import studio.mevera.imperat.adventure.AdventureProvider;
import studio.mevera.imperat.backend.capability.BukkitCapability;
import studio.mevera.imperat.backend.capability.CapabilityUnavailableException;
import studio.mevera.imperat.backend.capability.RegistrationCapability;
import studio.mevera.imperat.backend.modern.BootstrappedPlugin;
import studio.mevera.imperat.backend.modern.ModernPaperBrigadierManager;
import studio.mevera.imperat.backend.modern.argument.PaperArgumentMappings;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.providers.CommandSourceMapper;
import studio.mevera.imperat.util.ImperatDebugger;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * {@link BukkitCapability#MODERN_NATIVE_BRIGADIER} registration impl.
 * Hooks Paper's {@link LifecycleEvents#COMMANDS} event and registers
 * commands via the stable {@link Commands} API.
 *
 * <h2>Timing model</h2>
 * Paper's command registrar is only valid during the {@code COMMANDS}
 * lifecycle event, and Paper fires that event again with an empty dispatcher on
 * every data reload. {@link #initialize} hooks the event, and every event
 * registers all the commands that are currently registered. After the first event,
 * commands are registered in the running server right away, see {@link PaperCommandTree}.
 *
 * <p>Paper only accepts the hook until the {@code onEnable()} of the plugin has returned. {@link #initialize}
 * throws a {@link CapabilityUnavailableException} after that.</p>
 *
 * <h2>Bootstrappers</h2>
 * Paper fires the event twice for every new dispatcher: for the handlers of bootstrappers before it reads the
 * functions of the data packs, and for those of plugins when the dispatcher is in use. Commands from a bootstrapper
 * are registered by the first event. The second one, which {@link #bindPlugin} hooks, keeps the nodes of those commands,
 * except for what was registered, registered again or unregistered since then.
 *
 * @since 4.0.0
 */
public final class ModernPaperRegistration<S extends BukkitCommandSource> implements RegistrationCapability<S> {

    /** Read by the event on the server thread while any thread may register commands. */
    private final List<Registration<S>> commands = new CopyOnWriteArrayList<>();
    private AdventureProvider<CommandSender> adventureProvider;
    private ModernPaperBrigadierManager<S> brigadierManager;
    private Logger logger;
    private @Nullable BootstrappedPlugin bootstrapped;
    /** {@code null} until there is a plugin. */
    private volatile @Nullable PaperCommandTree commandTree;
    /** What the event for bootstrappers has added to the tree that the next event for plugins completes. */
    private volatile List<Registration<S>> registeredByBootstrap = List.of();
    @SuppressWarnings("rawtypes")
    private CommandSourceMapper mapper;

    /**
     * One call of {@link #registerCommand}. Only equal to itself: a command that is registered again after a change gets a
     * new one, and the nodes of the old one are outdated.
     */
    private static final class Registration<S extends BukkitCommandSource> {

        private final Command<S> command;

        private Registration(Command<S> command) {
            this.command = command;
        }
    }

    /** Reflective instantiation entrypoint — wiring happens in {@link #initialize}. */
    public ModernPaperRegistration() {
    }

    @Override
    public void initialize(@NotNull Plugin plugin,
            @NotNull BukkitImperat<S> imperat,
            @NotNull AdventureProvider<CommandSender> adventureProvider) {
        this.adventureProvider = adventureProvider;
        this.brigadierManager = new ModernPaperBrigadierManager<>(imperat);
        this.logger = plugin.getLogger();
        this.mapper = imperat.config().sourceMapper();
        try {
            hookInto(plugin);
        } catch (IllegalStateException e) {
            throw unavailable(plugin, "Paper only allows that until onEnable() has returned. Build BukkitImperat in onEnable().", e);
        } catch (RuntimeException | LinkageError e) {
            // Older MockBukkit versions end up here, and servers whose API differs from the one Imperat knows.
            throw unavailable(plugin, "this server does not support it the way Imperat needs it: " + e, e);
        }
    }

    /**
     * Like {@link #initialize(Plugin, BukkitImperat, AdventureProvider)}, for the bootstrapper of a plugin that does not
     * exist yet. {@link #bindPlugin} has to follow.
     *
     * @throws IllegalStateException if the bootstrapper has returned already
     * @since 4.5.0
     */
    public void initialize(@NotNull BootstrapContext context,
            @NotNull BukkitImperat<S> imperat,
            @NotNull AdventureProvider<CommandSender> adventureProvider) {
        BootstrappedPlugin bootstrapped = new BootstrappedPlugin(context.getPluginMeta());
        this.adventureProvider = adventureProvider;
        this.brigadierManager = new ModernPaperBrigadierManager<>(imperat, bootstrapped);
        this.logger = bootstrapped.logger();
        this.mapper = imperat.config().sourceMapper();
        this.bootstrapped = bootstrapped;
        ImperatDebugger.setLogger(logger);
        try {
            context.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS,
                    event -> registeredByBootstrap = registerAll(event.registrar(), commands));
        } catch (IllegalStateException e) {
            throw new IllegalStateException("Cannot hook into Paper's command registration for the plugin '" + context.getPluginMeta().getName()
                                                    + "': Paper only allows that until bootstrap(BootstrapContext) has returned.", e);
        }
    }

    @Override
    public void bindPlugin(@NotNull Plugin plugin) {
        BootstrappedPlugin bootstrapped = this.bootstrapped;
        if (bootstrapped == null) {
            RegistrationCapability.super.bindPlugin(plugin);
            return;
        }
        bootstrapped.requireSame(plugin);
        try {
            hookInto(plugin);
        } catch (IllegalStateException e) {
            throw new IllegalStateException("The plugin '" + plugin.getName() + "' cannot take over the commands of its bootstrapper anymore: "
                                                    + "Paper only allows that until onEnable() has returned. Call bindPlugin(this) in onEnable().", e);
        }
        bootstrapped.bind(plugin);
    }

    private void hookInto(Plugin plugin) {
        PaperCommandTree tree = new PaperCommandTree(plugin);
        plugin.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> completeTree(tree, event.registrar()));
        this.commandTree = tree;
    }

    private static CapabilityUnavailableException unavailable(Plugin plugin, String reason, Throwable cause) {
        return new CapabilityUnavailableException(
                "Cannot hook into Paper's command registration for the plugin '" + plugin.getName() + "': " + reason, cause);
    }

    private void completeTree(PaperCommandTree tree, Commands registrar) {
        tree.publishedBy(registrar);
        List<Registration<S>> present = registeredByBootstrap;
        registeredByBootstrap = List.of();
        List<Registration<S>> current = List.copyOf(commands);
        // Also those that were registered again: Paper would keep their old aliases.
        present.stream().filter(registration -> !current.contains(registration)).forEach(outdated -> removeFrom(tree, outdated.command));
        registerAll(registrar, current.stream().filter(registration -> !present.contains(registration)).toList());
    }

    private void removeFrom(PaperCommandTree tree, Command<S> command) {
        try {
            tree.remove(command);
        } catch (RuntimeException e) {
            // Paper looks up the plugin of every label, and fails if that plugin has not been loaded.
            logger.log(Level.SEVERE, "The command '/" + command.getName() + "' is outdated, but could not be removed from the server.", e);
        }
    }

    /** @return those whose command is in the tree now */
    private List<Registration<S>> registerAll(Commands registrar, List<Registration<S>> registrations) {
        List<Registration<S>> registered = new ArrayList<>();
        for (Registration<S> registration : registrations) {
            Command<S> command = registration.command;
            try {
                brigadierManager.register(registrar, command);
                registered.add(registration);
            } catch (Throwable e) {
                // Whatever leaves an event handler stops the server while it starts, and breaks off a data reload.
                if (e instanceof VirtualMachineError && !(e instanceof StackOverflowError)) {
                    throw e;
                }
                logger.log(Level.SEVERE, "The command '/" + command.getName() + "' could not be registered on the server. "
                                                 + "The other commands of the plugin are not affected.", e);
            }
        }
        return registered;
    }

    @Override
    public void registerCommand(@NotNull Command<S> command) {
        PaperCommandTree tree = commandTree;
        if (tree != null) {
            // A bootstrapper cannot create the types yet. A wrong one is logged when the server asks for the commands.
            brigadierManager.check(command);
        }
        // Remembered first, so that the next event registers it whatever happens now.
        Registration<S> registration = new Registration<>(command);
        boolean again = isRegistered(command);
        if (again) {
            commands.replaceAll(other -> other.command == command ? registration : other);
        } else {
            commands.add(registration);
        }
        if (tree != null && tree.isPublished()) {
            tree.onServerThread(() -> registerInRunningServer(tree, command, again));
        }
    }

    private void registerInRunningServer(PaperCommandTree commandTree, Command<S> command, boolean again) {
        if (!isRegistered(command)) {
            // Unregistered by another thread before the server thread got here.
            return;
        }
        boolean registered = commandTree.register(registrar -> {
            if (again) {
                commandTree.removeAliases(command);
            }
            brigadierManager.register(registrar, command);
        });
        if (registered) {
            commandTree.updatePlayers();
        } else {
            logger.warning("The command '/" + command.getName() + "' could not be added to the running server. "
                                   + "It will be available after the next data reload (/minecraft:reload).");
        }
    }

    /** By identity: another command of the same name may have taken its place. */
    private boolean isRegistered(Command<S> command) {
        return commands.stream().anyMatch(registration -> registration.command == command);
    }

    @Override
    public void unregisterCommand(@NotNull Command<S> command) {
        commands.removeIf(registration -> registration.command.getName().equalsIgnoreCase(command.getName()));
        PaperCommandTree tree = commandTree;
        if (tree != null && tree.isPublished()) {
            tree.updatePlayers();
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public @NotNull S wrapSender(@NotNull Object sender) {
        if (sender instanceof CommandSourceStack stack) {
            // Paper-specific stack carries selector-resolver context — keep
            // the stack reference on the wrapped source so downstream
            // resolvers (entity/position) can use it.
            BukkitCommandSource platform = new BukkitCommandSource(stack.getSender(), adventureProvider, stack);
            return (S) mapper.wrap(platform);
        }
        if (sender instanceof CommandSender plain) {
            return (S) mapper.wrap(SenderWrappers.plain(plain, adventureProvider));
        }
        throw SenderWrappers.reject(sender, "CommandSourceStack or CommandSender");
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void applyArgumentTypeDefaults(@NotNull ImperatConfig<S> config) {
        if (bootstrapped != null) {
            PaperArgumentMappings.applyBootstrapDefaults((ImperatConfig) config);
        } else {
            PaperArgumentMappings.applyDefaults((ImperatConfig) config);
        }
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void applyCommandMapArgumentTypes(@NotNull ImperatConfig<S> config) {
        PaperArgumentMappings.applyCommandMapDefaults((ImperatConfig) config);
    }

    @Override
    public void shutdown() {
        PaperCommandTree tree = commandTree;
        if (tree != null) {
            tree.flushPlayerUpdate();
        }
        if (adventureProvider != null) {
            adventureProvider.close();
        }
    }

    @Override
    public @NotNull AdventureProvider<CommandSender> adventureProvider() {
        return adventureProvider;
    }

    @Override
    public @NotNull BukkitCapability kind() {
        return BukkitCapability.MODERN_NATIVE_BRIGADIER;
    }
}
