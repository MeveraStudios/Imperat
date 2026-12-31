package studio.mevera.imperat;

import net.minestom.server.MinecraftServer;
import net.minestom.server.ServerProcess;
import net.minestom.server.command.CommandSender;
import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.providers.CommandSourceMapper;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

public final class MinestomImperat<S extends MinestomCommandSource> extends BaseImperat<S> {

    private final ServerProcess serverProcess;
    private final Map<String, InternalMinestomCommand<S>> published = new ConcurrentHashMap<>();

    MinestomImperat(@NotNull ServerProcess serverProcess, @NotNull ImperatConfig<S> config) {
        super(config);
        this.serverProcess = serverProcess;
        SyntaxDataLoader.migrateToImperatTypeData(this);
    }

    public static MinestomConfigBuilder<MinestomCommandSource> builder(@NotNull ServerProcess serverProcess) {
        return new MinestomConfigBuilder<>(serverProcess, MinestomCommandSource.class, CommandSourceMapper.identity());
    }

    public static <S extends MinestomCommandSource> MinestomConfigBuilder<S> builder(
            @NotNull ServerProcess serverProcess, Class<S> sourceClass, CommandSourceMapper<MinestomCommandSource, S> mapper
    ) {
        return new MinestomConfigBuilder<>(serverProcess, sourceClass, mapper);
    }

    @Override
    public ServerProcess getPlatform() {
        return serverProcess;
    }

    @Override
    public void shutdownPlatform() {
        serverProcess.stop();
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public S createDummySender() {
        MinestomCommandSource platform = new MinestomCommandSource(MinecraftServer.getCommandManager().getConsoleSender());
        CommandSourceMapper mapper = config().sourceMapper();
        return (S) mapper.wrap(platform);
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public S wrapSender(Object sender) {
        if (!(sender instanceof CommandSender commandSender)) {
            throw new IllegalArgumentException("platform sender is not of valueType `" + CommandSender.class.getName() + "`");
        }
        MinestomCommandSource platform = new MinestomCommandSource(commandSender);
        CommandSourceMapper mapper = config().sourceMapper();
        return (S) mapper.wrap(platform);
    }

    /** Until late 2026, Minestom ended the input with a NUL character when nothing of the next argument was typed yet. */
    @Override
    public CompletableFuture<List<String>> autoComplete(@NotNull S source, @NotNull String fullCommandLine) {
        String typed = fullCommandLine.endsWith("\0") ? fullCommandLine.substring(0, fullCommandLine.length() - 1) : fullCommandLine;
        return super.autoComplete(source, typed);
    }

    @Override
    protected void publishToPlatform(@NotNull Command<S> command) {
        // Minestom refuses a name it already knows.
        retractFromPlatform(command);
        var nativeCommand = new InternalMinestomCommand<>(this, command);
        MinecraftServer.getCommandManager().register(nativeCommand);
        published.put(command.getName(), nativeCommand);
    }

    @Override
    protected void retractFromPlatform(@NotNull Command<S> command) {
        var nativeCommand = published.remove(command.getName());
        if (nativeCommand != null) {
            MinecraftServer.getCommandManager().unregister(nativeCommand);
        }
    }
}
