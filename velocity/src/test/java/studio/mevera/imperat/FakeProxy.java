package studio.mevera.imperat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.velocitypowered.api.command.CommandManager;
import com.velocitypowered.api.command.CommandMeta;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.proxy.server.ServerInfo;

import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * A proxy whose command manager keeps what is registered with it and calls it like Velocity does: a command without
 * permission is not run, and the text behind the label is split at every single space.
 */
final class FakeProxy {

    final ProxyServer server = mock(ProxyServer.class);
    final ConsoleCommandSource console = mock(ConsoleCommandSource.class);
    final Map<String, SimpleCommand> commands = new LinkedHashMap<>();
    final List<CommandMeta> metas = new ArrayList<>();

    private final Map<String, Player> players = new LinkedHashMap<>();
    private final Map<String, RegisteredServer> servers = new LinkedHashMap<>();

    FakeProxy() {
        CommandManager manager = mock(CommandManager.class);
        when(manager.metaBuilder(anyString())).thenAnswer(call -> new MetaBuilder(call.getArgument(0)));
        doAnswer(call -> register(call.getArgument(0), call.getArgument(1)))
                .when(manager).register(any(CommandMeta.class), any());
        doAnswer(call -> commands.keySet().removeAll(call.<CommandMeta>getArgument(0).getAliases()))
                .when(manager).unregister(any(CommandMeta.class));

        when(server.getCommandManager()).thenReturn(manager);
        when(server.getConsoleCommandSource()).thenReturn(console);
        when(server.getAllPlayers()).thenAnswer(call -> List.copyOf(players.values()));
        when(server.getPlayer(anyString()))
                .thenAnswer(call -> Optional.ofNullable(players.get(call.<String>getArgument(0).toLowerCase(Locale.ROOT))));
        when(server.getServer(anyString())).thenAnswer(call -> Optional.ofNullable(servers.get(call.<String>getArgument(0))));
    }

    private Void register(CommandMeta meta, SimpleCommand command) {
        metas.add(meta);
        meta.getAliases().forEach(alias -> commands.put(alias, command));
        return null;
    }

    Player join(String name, String... permissions) {
        Player player = mock(Player.class);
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

    /** @return whether Velocity knows the command and lets the source use it */
    boolean execute(CommandSource source, String line) {
        Call call = Call.of(source, line);
        SimpleCommand command = commands.get(call.alias());
        if (command == null || !command.hasPermission(call)) {
            return false;
        }
        command.execute(call);
        return true;
    }

    List<String> suggest(CommandSource source, String line) {
        Call call = Call.of(source, line);
        SimpleCommand command = commands.get(call.alias());
        return command.hasPermission(call) ? command.suggestAsync(call).join() : List.of();
    }

    private record Call(CommandSource source, String alias, String[] arguments) implements SimpleCommand.Invocation {

        static Call of(CommandSource source, String line) {
            int space = line.indexOf(' ');
            String text = space == -1 ? "" : line.substring(space + 1);
            return new Call(source, space == -1 ? line : line.substring(0, space), text.isEmpty() ? new String[0] : text.split(" ", -1));
        }
    }

    private record Meta(Collection<String> getAliases, Object getPlugin) implements CommandMeta {

        @Override
        public Collection<com.mojang.brigadier.tree.CommandNode<CommandSource>> getHints() {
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
        public CommandMeta.Builder hint(com.mojang.brigadier.tree.CommandNode<CommandSource> node) {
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
