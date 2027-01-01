package studio.mevera.imperat;

import net.kyori.adventure.text.Component;
import net.minestom.server.MinecraftServer;
import net.minestom.server.ServerProcess;
import net.minestom.server.command.CommandSender;
import net.minestom.server.entity.Player;
import net.minestom.server.event.EventListener;
import net.minestom.server.event.player.PlayerPacketEvent;
import net.minestom.server.network.packet.client.play.ClientTabCompletePacket;
import net.minestom.server.network.packet.server.play.TabCompletePacket;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.suggestions.Suggestion;
import studio.mevera.imperat.providers.CommandSourceMapper;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

public final class MinestomImperat<S extends MinestomCommandSource> extends BaseImperat<S> {

    private final ServerProcess serverProcess;
    private final Map<String, InternalMinestomCommand<S>> published = new ConcurrentHashMap<>();
    private final EventListener<PlayerPacketEvent> completionListener;

    MinestomImperat(@NotNull ServerProcess serverProcess, @NotNull ImperatConfig<S> config) {
        super(config);
        this.serverProcess = serverProcess;
        SyntaxDataLoader.migrateToImperatTypeData(this);
        this.completionListener = EventListener.of(PlayerPacketEvent.class, this::completeForPlayer);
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
        return super.autoComplete(source, withoutNul(fullCommandLine));
    }

    @Override
    public @NotNull CompletableFuture<List<Suggestion>> autoCompleteWithTooltips(@NotNull S source, @NotNull String fullCommandLine) {
        return super.autoCompleteWithTooltips(source, withoutNul(fullCommandLine));
    }

    private static String withoutNul(String line) {
        return line.endsWith("\0") ? line.substring(0, line.length() - 1) : line;
    }

    @Override
    protected void publishToPlatform(@NotNull Command<S> command) {
        // Minestom refuses a name it already knows.
        retractFromPlatform(command);
        listenForCompletions();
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
        if (published.isEmpty()) {
            MinecraftServer.getGlobalEventHandler().removeListener(completionListener);
        }
    }

    private void listenForCompletions() {
        var events = MinecraftServer.getGlobalEventHandler();
        events.removeListener(completionListener);
        events.addListener(completionListener);
    }

    /**
     * Answers in place of Minestom, which stays silent if none of its parsers accepts the word that is being typed. The
     * client would keep waiting then, and not even show the subcommands that it knows itself.
     */
    private void completeForPlayer(PlayerPacketEvent event) {
        if (event.isCancelled() || !(event.getPacket() instanceof ClientTabCompletePacket question)) {
            return;
        }
        String line = question.text();
        int start = line.lastIndexOf(' ') + 1;
        if (start == 0 || !isPublished(nameOf(line))) {
            return;
        }
        event.setCancelled(true);
        Player player = event.getPlayer();
        complete(player, line).thenAccept(completions -> player.sendPacket(new TabCompletePacket(
                question.transactionId(), start, line.length() - start,
                completions.stream().map(completion -> new TabCompletePacket.Match(completion.value(), tooltipOf(completion))).toList()
        )));
    }

    static @Nullable Component tooltipOf(Suggestion suggestion) {
        return suggestion.hasTooltip() ? Component.text(suggestion.tooltip()) : null;
    }

    private boolean isPublished(String name) {
        return MinecraftServer.getCommandManager().getCommand(name) instanceof InternalMinestomCommand<?> command && command.imperat == this;
    }

    private static String nameOf(String line) {
        return withoutSlash(line).split(" ", 2)[0];
    }

    private static String withoutSlash(String line) {
        return line.startsWith("/") ? line.substring(1) : line;
    }

    CompletableFuture<List<Suggestion>> complete(CommandSender sender, String line) {
        S source = wrapSender(sender);
        Command<S> command = getCommand(nameOf(line));
        if (command == null || !config().getPermissionChecker().hasPermission(source, command)) {
            return CompletableFuture.completedFuture(List.of());
        }
        return autoCompleteWithTooltips(source, withoutSlash(line));
    }
}
