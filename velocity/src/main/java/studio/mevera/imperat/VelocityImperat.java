package studio.mevera.imperat;

import com.velocitypowered.api.command.CommandManager;
import com.velocitypowered.api.command.CommandMeta;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.plugin.PluginContainer;
import com.velocitypowered.api.proxy.ProxyServer;
import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.providers.CommandSourceMapper;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;

public final class VelocityImperat<P, S extends VelocityCommandSource> extends BaseImperat<S> {

    private final P plugin;
    private final ProxyServer proxyServer;
    private final Map<String, CommandMeta> published = new ConcurrentHashMap<>();
    private final VelocityBrigadierManager<S> brigadierManager;
    private final CommandTreeSender treeSender = new CommandTreeSender(this);

    VelocityImperat(
            @NotNull P plugin,
            @NotNull ProxyServer proxyServer,
            @NotNull ImperatConfig<S> config,
            @NotNull BrigadierTypeRegistry<S> brigadierTypes
    ) {
        super(config);
        this.plugin = plugin;
        this.proxyServer = proxyServer;
        this.brigadierManager = new VelocityBrigadierManager<>(this, brigadierTypes);
    }

    public static <P> VelocityConfigBuilder<P, VelocityCommandSource> builder(@NotNull P plugin, @NotNull ProxyServer proxyServer) {
        return new VelocityConfigBuilder<>(plugin, proxyServer, VelocityCommandSource.class, CommandSourceMapper.identity());
    }

    public static <P, S extends VelocityCommandSource> VelocityConfigBuilder<P, S> builder(
            @NotNull P plugin, @NotNull ProxyServer proxyServer, Class<S> sourceClass, CommandSourceMapper<VelocityCommandSource, S> mapper
    ) {
        return new VelocityConfigBuilder<>(plugin, proxyServer, sourceClass, mapper);
    }

    @Override
    protected void publishToPlatform(@NotNull Command<S> command) {
        retractFromPlatform(command);
        CommandManager manager = proxyServer.getCommandManager();
        InternalVelocityCommand<P, S> internalCmd = new InternalVelocityCommand<>(this, command, manager, brigadierManager);
        manager.register(internalCmd.getMeta(), internalCmd.registration());
        published.put(command.getName(), internalCmd.getMeta());
    }

    @Override
    protected void retractFromPlatform(@NotNull Command<S> command) {
        CommandMeta meta = published.remove(command.getName());
        if (meta != null) {
            // Removing by meta releases the aliases too.
            proxyServer.getCommandManager().unregister(meta);
        }
    }

    /** Velocity asks who may use a command before it sends any, so this is early enough. */
    void sendTrees() {
        treeSender.start();
    }

    @Override
    public ProxyServer getPlatform() {
        return proxyServer;
    }


    public @NotNull P getPlugin() {
        return plugin;
    }

    @Override
    public void shutdownPlatform() {
        treeSender.stop();
        proxyServer.getPluginManager().fromInstance(plugin)
                .map(PluginContainer::getExecutorService)
                .ifPresent(ExecutorService::shutdown);
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public S createDummySender() {
        VelocityCommandSource platform = new VelocityCommandSource(proxyServer.getConsoleCommandSource());
        CommandSourceMapper mapper = config().sourceMapper();
        return (S) mapper.wrap(platform);
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public S wrapSender(Object sender) {
        VelocityCommandSource platform = new VelocityCommandSource((CommandSource) sender);
        CommandSourceMapper mapper = config().sourceMapper();
        return (S) mapper.wrap(platform);
    }
}
