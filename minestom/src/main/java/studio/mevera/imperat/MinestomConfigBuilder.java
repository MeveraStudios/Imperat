package studio.mevera.imperat;

import net.minestom.server.ServerProcess;
import net.minestom.server.command.CommandSender;
import net.minestom.server.command.ConsoleSender;
import net.minestom.server.entity.Player;
import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.command.tree.help.CommandHelp;
import studio.mevera.imperat.context.ExecutionContext;
import studio.mevera.imperat.exception.ResponseException;
import studio.mevera.imperat.exception.UnknownPlayerException;
import studio.mevera.imperat.providers.CommandSourceMapper;
import studio.mevera.imperat.providers.SourceProvider;
import studio.mevera.imperat.responses.MinestomResponseKey;
import studio.mevera.imperat.util.TypeWrap;

public class MinestomConfigBuilder<S extends MinestomCommandSource>
        extends ConfigBuilder<S, MinestomImperat<S>, MinestomConfigBuilder<S>> {

    private final ServerProcess serverProcess;

    MinestomConfigBuilder(
            @NotNull ServerProcess serverProcess,
            Class<S> sourceClass,
            CommandSourceMapper<MinestomCommandSource, S> mapper
    ) {
        super(sourceClass);
        this.serverProcess = serverProcess;
        config.setSourceMapper(mapper);
        this.permissionChecker((src, perm) -> perm == null || src.isConsole());
        registerDefaultSourceProviders();
        addThrowableHandlers();
        registerMinestomResponses();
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

        config.registerContextArgumentProvider(ServerProcess.class, (ctx, paramElement) -> serverProcess);
    }

    private void registerDefaultSourceProviders() {
        config.registerSourceProvider(CommandSender.class, MinestomCommandSource::origin);
        config.registerSourceProvider(ConsoleSender.class, SourceProvider.onlyFor(MinestomCommandSource::isConsole, source -> {
            if (!source.isConsole()) {
                throw ResponseException.of(MinestomResponseKey.ONLY_CONSOLE);
            }
            return (ConsoleSender) source.origin();
        }));
        config.registerSourceProvider(Player.class, SourceProvider.onlyFor(source -> !source.isConsole(), source -> {
            if (source.isConsole()) {
                throw ResponseException.of(MinestomResponseKey.ONLY_PLAYER);
            }
            return source.asPlayer();
        }));
    }

    private void addThrowableHandlers() {
        config.setErrorHandler(
                UnknownPlayerException.class,
                (exception, context) -> context.imperatConfig().getResponseRegistry().sendResponse(
                        exception.getResponseKey(), context, exception.getPlaceholderDataProvider())
        );
    }

    private void registerMinestomResponses() {
        this.visit(ImperatConfig::getResponseRegistry, responseRegistry -> {
            SyntaxDataLoader.registerDefaultResponses(responseRegistry);
            responseRegistry.registerResponse(
                    MinestomResponseKey.ONLY_PLAYER,
                    () -> "Only players can do this!"
            );
            responseRegistry.registerResponse(
                    MinestomResponseKey.ONLY_CONSOLE,
                    () -> "Only console can do this!"
            );
            responseRegistry.registerResponse(
                    MinestomResponseKey.UNKNOWN_PLAYER,
                    () -> "A player with the name '%input%' is not online.",
                    "input"
            );
            responseRegistry.getResponse(MinestomResponseKey.UNKNOWN_PLAYER).markAsError();
        });
    }

    @Override
    public @NotNull MinestomImperat<S> build() {
        materializeDeferredDefaults();
        return new MinestomImperat<>(serverProcess, config);
    }
}
