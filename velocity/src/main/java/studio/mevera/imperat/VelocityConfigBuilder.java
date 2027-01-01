package studio.mevera.imperat;

import com.velocitypowered.api.plugin.PluginContainer;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.config.ProxyConfig;
import com.velocitypowered.api.proxy.server.ServerInfo;
import com.velocitypowered.api.util.ProxyVersion;
import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.tree.help.CommandHelp;
import studio.mevera.imperat.context.ExecutionContext;
import studio.mevera.imperat.exception.ResponseException;
import studio.mevera.imperat.providers.CommandSourceMapper;
import studio.mevera.imperat.providers.SourceProvider;
import studio.mevera.imperat.responses.ResponseRegistry;
import studio.mevera.imperat.responses.VelocityResponseKey;
import studio.mevera.imperat.type.PlayerArgument;
import studio.mevera.imperat.type.ServerInfoArgument;
import studio.mevera.imperat.util.TypeWrap;
import studio.mevera.imperat.util.priority.Priority;

import java.lang.reflect.Type;

public class VelocityConfigBuilder<P, S extends VelocityCommandSource>
        extends ConfigBuilder<S, VelocityImperat<P, S>, VelocityConfigBuilder<P, S>> {

    private final P plugin;
    private final ProxyServer proxyServer;
    private final BrigadierTypeRegistry<S> brigadierTypes = new BrigadierTypeRegistry<>();

    VelocityConfigBuilder(
            @NotNull P plugin,
            @NotNull ProxyServer proxyServer,
            Class<S> sourceClass,
            CommandSourceMapper<VelocityCommandSource, S> mapper
    ) {
        super(sourceClass);
        this.plugin = plugin;
        this.proxyServer = proxyServer;
        config.setSourceMapper(mapper);
        this.permissionChecker((src, perm) -> {
            if (perm == null || src.isConsole()) {
                return true;
            }
            return src.asPlayer().hasPermission(perm);
        });
        registerVelocityResponses();
        registerDefaultSourceProviders();
        registerArgumentTypes();
        registerContextResolvers();
    }

    private void registerContextResolvers() {
        deferredDefaults.add(cfg -> {
            cfg.registerContextArgumentProvider(
                    TypeWrap.ofParameterized(ExecutionContext.class, sourceClass).getType(),
                    (ctx, paramElement) -> ctx
            );
            cfg.registerContextArgumentProvider(
                    TypeWrap.ofParameterized(CommandHelp.class, sourceClass).getType(),
                    (ctx, paramElement) -> CommandHelp.create(ctx)
            );
        });

        config.registerContextArgumentProvider(Player.class, (ctx, paramElement) -> {
            VelocityCommandSource source = ctx.source();
            if (source.isConsole()) {
                throw ResponseException.of(VelocityResponseKey.ONLY_PLAYER);
            }
            return source.asPlayer();
        });
        config.registerContextArgumentProvider(ProxyConfig.class, (ctx, paramElement) -> proxyServer.getConfiguration());
        config.registerContextArgumentProvider(ProxyVersion.class, (ctx, paramElement) -> proxyServer.getVersion());
        config.registerContextArgumentProvider(ServerInfo.class, (ctx, paramElement) -> {
            VelocityCommandSource source = ctx.source();
            if (source.isConsole()) {
                throw ResponseException.of(VelocityResponseKey.ONLY_PLAYER);
            }
            Player player = source.asPlayer();
            return player.getCurrentServer()
                           .map(serverConnection -> serverConnection.getServer().getServerInfo())
                           .orElseThrow(() -> new IllegalStateException("CommandSource is not connected to any server"));
        });
        config.registerContextArgumentProvider(PluginContainer.class,
                (ctx, paramElement) -> proxyServer.getPluginManager().fromInstance(plugin).orElseThrow(
                () -> new IllegalStateException("Cannot get plugin container")));
    }

    private void registerDefaultSourceProviders() {
        config.registerSourceProvider(CommandSource.class, VelocityCommandSource::origin);
        config.registerSourceProvider(Player.class, SourceProvider.onlyFor(source -> !source.isConsole(), source -> {
            if (source.isConsole()) {
                throw ResponseException.of(VelocityResponseKey.ONLY_PLAYER);
            }
            return source.asPlayer();
        }));
        config.registerSourceProvider(ConsoleCommandSource.class, SourceProvider.onlyFor(VelocityCommandSource::isConsole, source -> {
            if (!source.isConsole()) {
                throw ResponseException.of(VelocityResponseKey.ONLY_CONSOLE);
            }
            return source.asConsole();
        }));
    }

    private void registerVelocityResponses() {
        this.visit(ImperatConfig::getResponseRegistry, responseRegistry -> {
            responseRegistry.registerResponse(
                    VelocityResponseKey.ONLY_PLAYER,
                    () -> "Only players can do this!"
            );
            responseRegistry.registerResponse(
                    VelocityResponseKey.ONLY_CONSOLE,
                    () -> "Only console can do this!"
            );
            registerInputResponse(responseRegistry, VelocityResponseKey.UNKNOWN_PLAYER,
                    "A player with the name '%input%' doesn't seem to be online");
            registerInputResponse(responseRegistry, VelocityResponseKey.UNKNOWN_SERVER,
                    "A server with the name '%input%' doesn't seem to exist");
        });
    }

    private void registerInputResponse(ResponseRegistry responseRegistry, VelocityResponseKey responseKey, String message) {
        responseRegistry.registerResponse(
                responseKey,
                () -> message,
                "input"
        );
    }

    private void registerArgumentTypes() {
        registerDefaultArgType(Player.class, new PlayerArgument(proxyServer));
        registerDefaultArgType(ServerInfo.class, new ServerInfoArgument(proxyServer));
    }

    /** Below the priority of {@code argType}, so an argument type of the user always replaces it. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private void registerDefaultArgType(Class<?> type, ArgumentType<?, ?> argumentType) {
        config.getArgumentTypeRegistry().registerResolver(type, () -> (ArgumentType) argumentType, Priority.LOW.plus(1));
    }

    /**
     * Sets the Brigadier type that describes arguments of {@code type} to the players. Their clients color the value and
     * mark a wrong one with it.
     *
     * <pre>{@code
     * VelocityImperat.builder(plugin, proxy)
     *         .argType(Percent.class, new PercentArgument())
     *         .brigadierType(Percent.class, argument -> IntegerArgumentType.integer(0, 100))
     *         .build();
     * }</pre>
     *
     * <ul>
     *   <li><b>What it changes:</b> only what the clients show. Imperat still reads the value and accepts or refuses it, even
     *   if it is red for the player. The suggestions always come from Imperat.</li>
     *   <li><b>Which arguments:</b> those with a value of {@code type}, also inside an {@code Optional} or a
     *   {@code CompletableFuture}, and those with a type derived from it with {@code map}. Greedy arguments, the values of
     *   flags and the alternatives of an {@code Either} stay text.</li>
     *   <li><b>Values of several words:</b> the type describes each of the words.</li>
     *   <li><b>Flags beside the argument:</b> a client takes any word for a flag, so it does not mark a wrong value where a
     *   flag may be typed.</li>
     *   <li><b>Possible types:</b> those of Brigadier. Velocity has no API for the types of Minecraft, and throws for one that
     *   it does not know when a player joins. Registering a command with any other type, or with {@code greedyString()},
     *   therefore throws an {@link IllegalArgumentException}.</li>
     * </ul>
     *
     * @param type    the class of the value, its generic type, or the class of the Imperat argument type that reads it
     * @param factory creates the type for an argument
     * @return this builder
     * @since 4.5.0
     */
    public VelocityConfigBuilder<P, S> brigadierType(@NotNull Type type, @NotNull BrigadierTypeFactory<S> factory) {
        brigadierTypes.register(type, factory);
        return this;
    }

    @Override
    public @NotNull VelocityImperat<P, S> build() {
        materializeDeferredDefaults();
        return new VelocityImperat<>(plugin, proxyServer, this.config, brigadierTypes);
    }
}
