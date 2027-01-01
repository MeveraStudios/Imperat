package studio.mevera.imperat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import com.velocitypowered.api.command.BrigadierCommand;
import com.velocitypowered.api.command.CommandManager;
import com.velocitypowered.api.command.CommandMeta;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.event.EventHandler;
import com.velocitypowered.api.event.EventManager;
import com.velocitypowered.api.event.PostOrder;
import com.velocitypowered.api.event.command.PlayerAvailableCommandsEvent;
import com.velocitypowered.api.network.ProtocolVersion;
import com.velocitypowered.api.plugin.PluginContainer;
import com.velocitypowered.api.plugin.PluginManager;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.proxy.server.ServerInfo;

import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * A proxy that does with commands what Velocity does, on a real Brigadier dispatcher: it copies the nodes for every alias,
 * reads lines with them, and adds them to the commands that the server of a player sends.
 */
final class FakeProxy {

    final ProxyServer server = mock(ProxyServer.class);
    final ConsoleCommandSource console = mock(ConsoleCommandSource.class);
    final Map<String, BrigadierCommand> commands = new LinkedHashMap<>();
    final List<CommandMeta> metas = new ArrayList<>();

    private final Map<String, Player> players = new LinkedHashMap<>();
    private final Map<String, RegisteredServer> servers = new LinkedHashMap<>();
    private final Map<EventHandler<PlayerAvailableCommandsEvent>, Object> listeners = new LinkedHashMap<>();
    private final Map<Object, PluginContainer> plugins = new IdentityHashMap<>();

    FakeProxy() {
        CommandManager manager = mock(CommandManager.class);
        when(manager.metaBuilder(anyString())).thenAnswer(call -> new MetaBuilder(call.getArgument(0)));
        doAnswer(call -> register(call.getArgument(0), call.getArgument(1)))
                .when(manager).register(any(CommandMeta.class), any());
        doAnswer(call -> commands.keySet().removeAll(call.<CommandMeta>getArgument(0).getAliases()))
                .when(manager).unregister(any(CommandMeta.class));

        EventManager events = mock(EventManager.class);
        doAnswer(call -> listeners.put(call.getArgument(3), containerOf(call.getArgument(0))))
                .when(events).register(any(), eq(PlayerAvailableCommandsEvent.class), eq(PostOrder.FIRST), any());
        doAnswer(call -> listeners.remove(call.<EventHandler<PlayerAvailableCommandsEvent>>getArgument(1)))
                .when(events).unregister(any(), any());
        PluginManager pluginManager = mock(PluginManager.class);
        when(pluginManager.fromInstance(any())).thenAnswer(call -> Optional.ofNullable(plugins.get(call.getArgument(0))));

        when(server.getCommandManager()).thenReturn(manager);
        when(server.getEventManager()).thenReturn(events);
        when(server.getPluginManager()).thenReturn(pluginManager);
        when(server.getConsoleCommandSource()).thenReturn(console);
        when(server.getAllPlayers()).thenAnswer(call -> List.copyOf(players.values()));
        when(server.getPlayer(anyString()))
                .thenAnswer(call -> Optional.ofNullable(players.get(call.<String>getArgument(0).toLowerCase(Locale.ROOT))));
        when(server.getServer(anyString())).thenAnswer(call -> Optional.ofNullable(servers.get(call.<String>getArgument(0))));
    }

    private Void register(CommandMeta meta, BrigadierCommand command) {
        metas.add(meta);
        meta.getAliases().forEach(alias -> commands.put(alias, command));
        return null;
    }

    /** What Velocity does once the constructor of a plugin is done. */
    void load(Object plugin, PluginContainer container) {
        plugins.put(plugin, container);
    }

    private PluginContainer containerOf(Object plugin) {
        return Optional.ofNullable(plugins.get(plugin)).orElseThrow(() -> new IllegalArgumentException("no plugin"));
    }

    Player join(String name, String... permissions) {
        return join(ProtocolVersion.MAXIMUM_VERSION, name, permissions);
    }

    Player join(ProtocolVersion version, String name, String... permissions) {
        Player player = mock(Player.class);
        when(player.getProtocolVersion()).thenReturn(version);
        when(player.getUsername()).thenReturn(name);
        when(player.getUniqueId()).thenReturn(UUID.nameUUIDFromBytes(name.getBytes()));
        Set<String> granted = Set.of(permissions);
        when(player.hasPermission(anyString())).thenAnswer(call -> granted.contains(call.<String>getArgument(0)));
        players.put(name.toLowerCase(Locale.ROOT), player);
        return player;
    }

    ServerInfo addServer(String name) {
        ServerInfo info = new ServerInfo(name, InetSocketAddress.createUnresolved("localhost", 25566));
        RegisteredServer registered = mock(RegisteredServer.class);
        when(registered.getServerInfo()).thenReturn(info);
        servers.put(name, registered);
        return info;
    }

    /** The root of the proxy's own dispatcher, with a copy of the command for each alias. */
    private RootCommandNode<CommandSource> registered() {
        RootCommandNode<CommandSource> root = new RootCommandNode<>();
        commands.forEach((alias, command) -> root.addChild(named(alias, command.getNode().createBuilder()).build()));
        return root;
    }

    private LiteralArgumentBuilder<CommandSource> named(String alias, LiteralArgumentBuilder<CommandSource> original) {
        LiteralArgumentBuilder<CommandSource> builder = LiteralArgumentBuilder.<CommandSource>literal(alias)
                .requires(original.getRequirement())
                .executes(original.getCommand());
        commands.get(alias).getNode().getChildren().forEach(builder::then);
        return builder;
    }

    /** @return whether Velocity runs the line itself; it forwards any other to the server of the player */
    boolean execute(CommandSource source, String line) {
        try {
            new CommandDispatcher<>(registered()).execute(line.trim(), source);
            return true;
        } catch (CommandSyntaxException failure) {
            if (failure.getType() == CommandSyntaxException.BUILT_IN_EXCEPTIONS.dispatcherUnknownCommand()) {
                return false;
            }
            throw new AssertionError("Velocity answers '" + line + "' itself", failure);
        }
    }

    List<String> suggest(CommandSource source, String line) {
        return suggestions(source, line).getList().stream().map(Suggestion::getText).toList();
    }

    Suggestions suggestions(CommandSource source, String line) {
        CommandDispatcher<CommandSource> dispatcher = new CommandDispatcher<>(registered());
        return dispatcher.getCompletionSuggestions(dispatcher.parse(line, source)).join();
    }

    /** The commands that {@code player} gets, where {@code ofServer} are those of the server he is on. */
    @SafeVarargs
    final FakeClient commandsFor(Player player, LiteralCommandNode<CommandSource>... ofServer) {
        RootCommandNode<CommandSource> root = new RootCommandNode<>();
        List.of(ofServer).forEach(root::addChild);
        for (CommandNode<CommandSource> command : registered().getChildren()) {
            if (command.canUse(player)) {
                root.removeChildByName(command.getName());
                root.addChild(command);
            }
        }
        return sendTo(player, root);
    }

    /** What is left of {@code root} once the plugins are done with it. */
    FakeClient sendTo(Player player, RootCommandNode<CommandSource> root) {
        PlayerAvailableCommandsEvent event = new PlayerAvailableCommandsEvent(player, root);
        for (EventHandler<PlayerAvailableCommandsEvent> listener : List.copyOf(listeners.keySet())) {
            listener.execute(event);
        }
        return new FakeClient(this, player, root);
    }

    boolean hasListeners() {
        return !listeners.isEmpty();
    }

    private record Meta(Collection<String> getAliases, Object getPlugin) implements CommandMeta {

        @Override
        public Collection<CommandNode<CommandSource>> getHints() {
            return List.of();
        }
    }

    private static final class MetaBuilder implements CommandMeta.Builder {

        private final List<String> aliases = new ArrayList<>();
        private Object plugin;

        private MetaBuilder(String name) {
            aliases.add(name);
        }

        @Override
        public CommandMeta.Builder aliases(String... aliases) {
            this.aliases.addAll(List.of(aliases));
            return this;
        }

        @Override
        public CommandMeta.Builder hint(CommandNode<CommandSource> node) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CommandMeta.Builder plugin(Object plugin) {
            this.plugin = plugin;
            return this;
        }

        @Override
        public CommandMeta build() {
            return new Meta(List.copyOf(aliases), plugin);
        }
    }
}
