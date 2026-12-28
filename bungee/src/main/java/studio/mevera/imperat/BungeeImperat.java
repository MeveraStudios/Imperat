package studio.mevera.imperat;

import net.md_5.bungee.api.CommandSender;
import net.md_5.bungee.api.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.adventure.AdventureProvider;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.providers.CommandSourceMapper;
import studio.mevera.imperat.util.ImperatDebugger;
import studio.mevera.imperat.util.StringUtils;

import java.util.HashSet;
import java.util.logging.Level;

public final class BungeeImperat<S extends BungeeCommandSource> extends BaseImperat<S> {

    private final Plugin plugin;
    private final AdventureProvider<CommandSender> adventureProvider;

    BungeeImperat(
            Plugin plugin,
            @NotNull AdventureProvider<CommandSender> adventureProvider,
            ImperatConfig<S> config
    ) {
        super(config);
        this.plugin = plugin;
        this.adventureProvider = adventureProvider;
        ImperatDebugger.setLogger(plugin.getLogger());
    }

    public static BungeeConfigBuilder<BungeeCommandSource> builder(Plugin plugin) {
        return new BungeeConfigBuilder<>(plugin, BungeeCommandSource.class, CommandSourceMapper.identity(), null);
    }

    public static <S extends BungeeCommandSource> BungeeConfigBuilder<S> builder(
            Plugin plugin, Class<S> sourceClass, CommandSourceMapper<BungeeCommandSource, S> mapper
    ) {
        return new BungeeConfigBuilder<>(plugin, sourceClass, mapper, null);
    }

    @Override
    protected void publishToPlatform(@NotNull Command<S> command) {
        plugin.getProxy().getPluginManager().registerCommand(plugin, new InternalBungeeCommand<>(this, command));
    }

    @Override
    public void unregisterCommand(String name) {
        Command<S> imperatCmd = getCommand(name);
        super.unregisterCommand(name);
        if (imperatCmd == null) {
            return;
        }

        for (var entry : new HashSet<>(plugin.getProxy().getPluginManager().getCommands())) {
            var key = StringUtils.stripNamespace(entry.getKey());

            if (imperatCmd.hasName(key)) {
                plugin.getProxy().getPluginManager().unregisterCommand(entry.getValue());
            }
        }
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public S createDummySender() {
        BungeeCommandSource platform = new BungeeCommandSource(adventureProvider, plugin.getProxy().getConsole());
        CommandSourceMapper mapper = config().sourceMapper();
        return (S) mapper.wrap(platform);
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public S wrapSender(Object sender) {
        BungeeCommandSource platform = new BungeeCommandSource(adventureProvider, (CommandSender) sender);
        CommandSourceMapper mapper = config().sourceMapper();
        return (S) mapper.wrap(platform);
    }

    @Override
    public Plugin getPlatform() {
        return plugin;
    }

    /**
     * Shuts this plugin's part of the proxy down: closes Adventure, then removes the plugin's
     * listeners and commands and cancels its tasks. BungeeCord has no call that disables a single
     * plugin, and {@code onDisable()} is deliberately not invoked from here.
     */
    @Override
    public void shutdownPlatform() {
        var proxy = plugin.getProxy();
        attempt("close Adventure", adventureProvider::close);
        attempt("unregister listeners", () -> proxy.getPluginManager().unregisterListeners(plugin));
        attempt("unregister commands", () -> proxy.getPluginManager().unregisterCommands(plugin));
        attempt("cancel tasks", () -> proxy.getScheduler().cancel(plugin));
    }

    /** Runs one shutdown step, logging its failure so that the remaining steps still run. */
    private void attempt(String step, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException exception) {
            plugin.getLogger().log(Level.SEVERE, "Failed to " + step + " during shutdown", exception);
        }
    }
}
