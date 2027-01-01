package studio.mevera.imperat;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.command.UnknownCommandEvent;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.adventure.AdventureProvider;
import studio.mevera.imperat.backend.BukkitBackend;
import studio.mevera.imperat.backend.capability.BukkitCapability;
import studio.mevera.imperat.backend.capability.CapabilityResolver;
import studio.mevera.imperat.backend.capability.CapabilityUnavailableException;
import studio.mevera.imperat.backend.capability.RegistrationCapability;
import studio.mevera.imperat.backend.capability.impl.PlainCommandMapRegistration;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.providers.CommandSourceMapper;
import studio.mevera.imperat.util.ImperatDebugger;
import studio.mevera.imperat.util.reflection.Reflections;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;

/**
 * Main Imperat implementation for Bukkit/Spigot/Paper servers.
 * This class serves as the primary entry point for integrating the Imperat command framework
 * with Bukkit-based server platforms, providing comprehensive command management capabilities.
 *
 * <p>Backend selection is automatic — at construction time the runtime classpath
 * is probed; if Paper's modern Brigadier API ({@code io.papermc.paper.command.brigadier.Commands})
 * <i>and</i> the lifecycle event types are present, the modern backend is selected
 * and Brigadier integration is wired transparently. Otherwise the legacy backend
 * registers commands via Bukkit's command-map reflection with no Brigadier on the
 * legacy path.</p>
 *
 * <p>Plugin authors choose nothing — both classpaths produce the same
 * {@code BukkitImperat} entry-point.</p>
 *
 * <p>Usage Example:</p>
 * <pre>{@code
 * public class MyPlugin extends JavaPlugin {
 *     private BukkitImperat imperat;
 *
 *     @Override
 *     public void onEnable() {
 *         imperat = BukkitImperat.builder(this).build();
 *         imperat.registerCommand(MyCommand.class);
 *     }
 * }
 * }</pre>
 *
 * <p>No {@code onDisable()} code is needed: Imperat unregisters its commands and
 * cleans up on its own when the plugin is disabled.</p>
 *
 * <p>The bootstrapper of a Paper plugin uses {@link ImperatBootstrap} instead, and the plugin {@link #bindPlugin}.</p>
 *
 * @since 1.0
 * @author Imperat Framework
 * @see BukkitConfigBuilder
 * @see BukkitCommandSource
 */
public final class BukkitImperat<S extends BukkitCommandSource> extends BaseImperat<S> {

    private final AdventureProvider<CommandSender> adventureProvider;
    private final BrigadierTypeRegistry<S> brigadierTypes;
    private final RegistrationCapability<S> backend;
    private final boolean rewriteUnknownCommandMessage;
    /** {@code null} from the bootstrapper of the plugin until {@link #bindPlugin}. */
    private volatile @Nullable Plugin plugin;

    @SuppressWarnings("unchecked") BukkitImperat(
            Plugin plugin,
            AdventureProvider<CommandSender> adventureProvider,
            ImperatConfig<S> config,
            BrigadierTypeRegistry<S> brigadierTypes,
            boolean rewriteUnknownCommandMessage
    ) {
        super(config);
        this.plugin = plugin;
        this.adventureProvider = adventureProvider;
        this.brigadierTypes = brigadierTypes;
        this.rewriteUnknownCommandMessage = rewriteUnknownCommandMessage;

        ImperatDebugger.setLogger(plugin.getLogger());

        // Capability resolver picks the right registration backend based on
        // runtime class probes (modern Paper > legacy Paper Brigadier event >
        // Commodore > plain CommandMap). Impl class is loaded reflectively
        // — probed-but-unselected impls never hit the classloader.
        this.backend = startBackend(CapabilityResolver.resolve(plugin));
        registerListeners(plugin);
    }

    /**
     * For the bootstrapper of a Paper plugin.
     *
     * @param backend initialized by the caller, {@link ImperatBootstrap}, because it needs the context of the bootstrapper
     */
    BukkitImperat(
            AdventureProvider<CommandSender> adventureProvider,
            ImperatConfig<S> config,
            BrigadierTypeRegistry<S> brigadierTypes,
            boolean rewriteUnknownCommandMessage,
            RegistrationCapability<S> backend
    ) {
        super(config);
        this.adventureProvider = adventureProvider;
        this.brigadierTypes = brigadierTypes;
        this.rewriteUnknownCommandMessage = rewriteUnknownCommandMessage;
        this.backend = backend;
    }

    /**
     * Hands the commands that a Paper bootstrapper registered over to its plugin. From then on they run, and they are
     * unregistered when the plugin is disabled. Has to be called in {@code onEnable()}, and only for an instance from
     * {@link ImperatBootstrap}.
     *
     * @throws IllegalPluginAccessException if {@code plugin} is not enabled, for example in a constructor or in {@code onLoad()}
     * @throws IllegalArgumentException     if {@code plugin} is not the one that was bootstrapped
     * @throws IllegalStateException        if this instance has a plugin already, or if {@code onEnable()} has returned
     * @since 4.5.0
     */
    public void bindPlugin(@NotNull Plugin plugin) {
        Plugin current = this.plugin;
        if (current != null) {
            throw new IllegalStateException("This BukkitImperat already belongs to the plugin '" + current.getName() + "'.");
        }
        if (!plugin.isEnabled()) {
            throw new IllegalPluginAccessException("Cannot bind Imperat to the plugin '" + plugin.getName() + "', because it is not enabled. "
                                                           + "Call bindPlugin(this) in onEnable().");
        }
        backend.bindPlugin(plugin);
        this.plugin = plugin;
        ImperatDebugger.setLogger(plugin.getLogger());
        registerListeners(plugin);
    }

    private void registerListeners(Plugin plugin) {
        // Permission-denied rewrite via UnknownCommandEvent is independent
        // of registration backend — wired here so all Bukkit-flavoured
        // backends benefit when the option is enabled. UnknownCommandEvent
        // was added in 1.13 (CB/Spigot/Paper); on 1.8.x–1.12.x the class
        // doesn't exist and PluginManager.registerEvents reflects on the
        // listener's @EventHandler methods at registration time, throwing
        // NoClassDefFoundError. Gate the registration on runtime class
        // presence so legacy servers boot the plugin instead of crashing.
        if (rewriteUnknownCommandMessage
                    && Reflections.findClass("org.bukkit.event.command.UnknownCommandEvent")) {
            registerUnknownCommandListener(plugin);
        }

        // Only on the plain CommandMap backend. On the Brigadier backends
        // (modern Paper, legacy Paper, Commodore) Paper fires the event
        // before it asks the Brigadier tree, so an answer would replace
        // native selector menus, tooltips and other rich completions with
        // our flat list. InternalBukkitCommand#tabComplete needs to know
        // nothing about this choice: Paper does not call it for a handled
        // event, and everywhere else it is asked as usual.
        if (Version.SUPPORTS_PAPER_ASYNC_TAB_COMPLETION
                    && backend.kind() == BukkitCapability.PLAIN_COMMAND_MAP) {
            plugin.getServer().getPluginManager().registerEvents(new AsyncTabListener<>(this), plugin);
        }

        registerAutoCleanupListener(plugin);
    }

    /**
     * Initializes {@code preferred} and applies its argument-type defaults, which are backend-specific
     * and therefore registered LATE.
     *
     * @return {@code preferred}, or the command map when the server does not let the plugin use it. The
     *         command map takes commands at any time, and Paper keeps them on a data reload.
     */
    private RegistrationCapability<S> startBackend(RegistrationCapability<S> preferred) {
        try {
            preferred.initialize(plugin, this, adventureProvider);
        } catch (CapabilityUnavailableException e) {
            plugin.getLogger().log(Level.WARNING, e.getMessage()
                                                          + " The commands are registered in the server's command map instead. "
                                                          + "There, a command whose name is already taken only runs as '/"
                                                          + plugin.getName().toLowerCase(Locale.ROOT) + ":<command>', "
                                                          + "and the client cannot highlight or complete arguments on its own.", e.getCause());
            RegistrationCapability<S> commandMap = new PlainCommandMapRegistration<>();
            commandMap.initialize(plugin, this, adventureProvider);
            commandMap.applyArgumentTypeDefaults(config);
            preferred.applyCommandMapArgumentTypes(config);
            return commandMap;
        }
        preferred.applyArgumentTypeDefaults(config);
        return preferred;
    }

    /**
     * Auto-unregisters Imperat commands when the owning plugin is disabled.
     * Bukkit's {@link org.bukkit.command.CommandMap} doesn't unregister
     * plugin-scoped entries on plugin disable — without this listener,
     * a hot-reload or {@code /reload} leaves orphan command entries that
     * either ghost on the next enable or trip the registration's
     * "command already registered" path. Mirrors the standard
     * {@code PluginDisableEvent} cleanup pattern other command frameworks
     * use.
     *
     * <p>Calls {@link #unregisterAllCommands()} + {@link #shutdownPlatform()}
     * — plugins do not need to repeat either from their {@code onDisable}.</p>
     */
    private void registerAutoCleanupListener(Plugin plugin) {
        plugin.getServer().getPluginManager().registerEvents(new Listener() {
            @EventHandler(priority = EventPriority.HIGHEST)
            public void onPluginDisable(org.bukkit.event.server.PluginDisableEvent event) {
                if (event.getPlugin() == plugin) {
                    unregisterAllCommands();
                    shutdownPlatform();
                }
            }
        }, plugin);
    }

    private static String stripLabel(@NotNull String commandLine) {
        String trimmed = commandLine.startsWith("/") ? commandLine.substring(1) : commandLine;
        int space = trimmed.indexOf(' ');
        String label = space >= 0 ? trimmed.substring(0, space) : trimmed;
        return label.isEmpty() ? null : label.toLowerCase();
    }

    /**
     * Default-source builder. The canonical {@code S} is the platform's
     * own {@link BukkitCommandSource} and the mapper is the identity.
     */
    public static BukkitConfigBuilder<BukkitCommandSource> builder(Plugin plugin) {
        return new BukkitConfigBuilder<>(plugin, BukkitCommandSource.class, CommandSourceMapper.identity());
    }

    /**
     * Custom-source builder — both the source class token AND the mapper
     * are required at construction. There is no half-configured state:
     * either the user supplies both pieces (custom path) or neither
     * (default path via {@link #builder(Plugin)}).
     */
    public static <S extends BukkitCommandSource> BukkitConfigBuilder<S> builder(
            Plugin plugin, Class<S> sourceClass, CommandSourceMapper<BukkitCommandSource, S> mapper
    ) {
        return new BukkitConfigBuilder<>(plugin, sourceClass, mapper);
    }

    private void registerUnknownCommandListener(Plugin plugin) {
        plugin.getServer().getPluginManager().registerEvents(new Listener() {
            @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
            public void onUnknown(UnknownCommandEvent event) {
                String line = event.getCommandLine();
                if (line == null || line.isEmpty()) {
                    return;
                }
                String label = stripLabel(line);
                if (label == null) {
                    return;
                }
                Command<S> imperatCommand = getCommand(label);
                if (imperatCommand == null) {
                    return;
                }
                event.message(null);
                execute(wrapSender(event.getSender()), line);
            }
        }, plugin);
    }

    /** @return the active backend (modern Paper, legacy Paper, Commodore, or plain CommandMap). */
    public BukkitBackend<S> backend() {
        return backend;
    }

    /**
     * @return the capability of the active backend — for diagnostics. {@link BukkitCapability#PLAIN_COMMAND_MAP} also
     *         when the server did not let the plugin use the one that satisfied the runtime probe.
     */
    public BukkitCapability capability() {
        return backend.kind();
    }

    /**
     * What {@link BukkitConfigBuilder#brigadierType} has registered, for the backend.
     *
     * @since 4.5.0
     */
    @ApiStatus.Internal
    public @NotNull BrigadierTypeRegistry<S> brigadierTypes() {
        return brigadierTypes;
    }

    /** @throws IllegalStateException in the bootstrapper of a plugin, where there is no console yet */
    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public S createDummySender() {
        if (Bukkit.getServer() == null) {
            throw new IllegalStateException("There is no server yet whose console could be the sender: "
                                                    + "the bootstrapper of a plugin runs before it exists.");
        }
        BukkitCommandSource platform = new BukkitCommandSource(Bukkit.getConsoleSender(), adventureProvider);
        // Lift via the user's mapper so a dummy sender produced for
        // tree-only phases (parse-without-source, suggestion previews,
        // help printers) is the same canonical type the rest of the
        // framework operates on.
        CommandSourceMapper mapper = config().sourceMapper();
        return (S) mapper.wrap(platform);
    }

    /**
     * Wraps the sender into the platform-aware command-source type. Modern
     * backend may receive a Paper {@code CommandSourceStack}; legacy backend
     * always receives a {@code CommandSender}. Backend-specific logic is
     * delegated to the active {@link BukkitBackend}.
     *
     * @param sender the platform sender (CommandSender or CommandSourceStack)
     * @return the wrapped command source
     */
    @Override
    public S wrapSender(Object sender) {
        return backend.wrapSender(sender);
    }

    /**
     * @return the platform plugin instance.
     * @throws IllegalStateException if a bootstrapper created this instance and {@link #bindPlugin} was not called yet
     */
    @Override
    public Plugin getPlatform() {
        Plugin plugin = this.plugin;
        if (plugin == null) {
            throw new IllegalStateException("There is no plugin yet: a bootstrapper created this BukkitImperat, "
                                                    + "and the plugin has not called bindPlugin(this) in onEnable().");
        }
        return plugin;
    }

    @Override
    public void shutdownPlatform() {
        backend.shutdown();
    }

    /**
     * Registering a command into the dispatcher
     *
     * @param command the command to register
     */
    @Override
    protected void publishToPlatform(@NotNull Command<S> command) {
        backend.registerCommand(command);
    }

    @Override
    protected void retractFromPlatform(@NotNull Command<S> command) {
        backend.unregisterCommand(command);
        Map<String, org.bukkit.command.Command> knownCommands = knownCommands();
        if (knownCommands != null) {
            OwnedBukkitCommands.remove(knownCommands, this, command, usesBrigadierWrappers());
        }
    }

    public void updateCommand(Command<S> command) {
        registerSimpleCommand(command);
    }

    /**
     * Unregisters every command of this instance. Entries owned by the server or by other
     * plugins stay in the server's command map. Safe to call repeatedly.
     */
    @Override
    public void unregisterAllCommands() {
        List<Command<S>> registered = List.copyOf(getRegisteredCommands());
        super.unregisterAllCommands();

        Map<String, org.bukkit.command.Command> knownCommands = knownCommands();
        if (knownCommands != null) {
            OwnedBukkitCommands.removeAll(knownCommands, this, registered, usesBrigadierWrappers());
        }
    }

    private boolean usesBrigadierWrappers() {
        return backend.kind() == BukkitCapability.MODERN_NATIVE_BRIGADIER;
    }

    /**
     * The server's live command map, or {@code null} when it could not be reflected, or when there is no plugin yet. The
     * bootstrapper of a plugin runs before the server exists, and the backend keeps track of its commands until later.
     */
    @SuppressWarnings("unchecked")
    private @Nullable Map<String, org.bukkit.command.Command> knownCommands() {
        if (plugin == null || BukkitUtil.KNOWN_COMMANDS == null) {
            return null;
        }
        try {
            return (Map<String, org.bukkit.command.Command>) BukkitUtil.KNOWN_COMMANDS.get(BukkitUtil.COMMAND_MAP);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Cannot read the server's command map", e);
        }
    }
}
