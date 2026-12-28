package studio.mevera.imperat;

import net.md_5.bungee.api.CommandSender;
import net.md_5.bungee.api.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.adventure.AdventureProvider;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.providers.CommandSourceMapper;
import studio.mevera.imperat.util.ImperatDebugger;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class BungeeImperat<S extends BungeeCommandSource> extends BaseImperat<S> {

    private final Plugin plugin;
    private final AdventureProvider<CommandSender> adventureProvider;
    private final Map<String, InternalBungeeCommand<S>> published = new ConcurrentHashMap<>();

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
        // BungeeCord compares commands by name, so an earlier registration has to go first.
        retractFromPlatform(command);
        var nativeCommand = new InternalBungeeCommand<>(this, command);
        plugin.getProxy().getPluginManager().registerCommand(plugin, nativeCommand);
        published.put(command.getName(), nativeCommand);
    }

    @Override
    protected void retractFromPlatform(@NotNull Command<S> command) {
        var nativeCommand = published.remove(command.getName());
        if (nativeCommand != null) {
            plugin.getProxy().getPluginManager().unregisterCommand(nativeCommand);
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
     * {@inheritDoc}
     *
     * <p>On BungeeCord this also calls the plugin's {@code onDisable()}, so calling it from
     * {@code onDisable()} recurses until the stack overflows.</p>
     */
    @Override
    public void shutdownPlatform() {
        this.adventureProvider.close();
        this.plugin.onDisable();
    }
}
