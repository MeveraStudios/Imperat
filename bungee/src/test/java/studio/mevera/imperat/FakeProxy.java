package studio.mevera.imperat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.CommandSender;
import net.md_5.bungee.api.ProxyConfig;
import net.md_5.bungee.api.ProxyServer;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.config.ServerInfo;
import net.md_5.bungee.api.connection.PendingConnection;
import net.md_5.bungee.api.connection.ProxiedPlayer;
import net.md_5.bungee.api.plugin.PluginManager;
import org.mockito.invocation.InvocationOnMock;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.logging.Logger;
import java.util.stream.Collectors;

/** A proxy with players and servers in front of BungeeCord's own plugin manager, which also dispatches the commands. */
final class FakeProxy {

    private static final int MINECRAFT_1_21 = 767;

    /** BungeeCord takes one proxy for the lifetime of the JVM. */
    private static final ProxyServer INSTANCE = mock(ProxyServer.class);

    static {
        when(INSTANCE.getLogger()).thenReturn(Logger.getLogger("FakeProxy"));
        ProxyServer.setInstance(INSTANCE);
    }

    final ProxyServer server = INSTANCE;
    final PluginManager plugins;
    final CommandSender console = mock(CommandSender.class);

    private final Map<String, ProxiedPlayer> players = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private final Map<String, ServerInfo> servers = new HashMap<>();
    private final Map<CommandSender, List<String>> messages = new HashMap<>();

    FakeProxy() {
        reset(server);
        when(server.getLogger()).thenReturn(Logger.getLogger("FakeProxy"));
        when(server.getName()).thenReturn("FakeProxy");
        when(server.getConfig()).thenReturn(mock(ProxyConfig.class));
        when(server.getDisabledCommands()).thenReturn(List.of());
        when(server.getTranslation(anyString())).thenAnswer(call -> call.getArgument(0));
        when(server.getConsole()).thenReturn(console);
        when(server.getPlayers()).thenAnswer(call -> List.copyOf(players.values()));
        when(server.getPlayer(anyString())).thenAnswer(call -> players.get(call.<String>getArgument(0)));
        when(server.getServerInfo(anyString())).thenAnswer(call -> servers.get(call.<String>getArgument(0)));
        plugins = new PluginManager(server);
        when(server.getPluginManager()).thenReturn(plugins);

        when(console.getName()).thenReturn("CONSOLE");
        recordMessages(console);
    }

    ProxiedPlayer join(String name, String... permissions) {
        ProxiedPlayer player = mock(ProxiedPlayer.class);
        when(player.getName()).thenReturn(name);
        when(player.getUniqueId()).thenReturn(UUID.nameUUIDFromBytes(name.getBytes()));
        Set<String> granted = Set.of(permissions);
        when(player.hasPermission(anyString())).thenAnswer(call -> granted.contains(call.<String>getArgument(0)));
        PendingConnection connection = mock(PendingConnection.class);
        when(connection.getVersion()).thenReturn(MINECRAFT_1_21);
        when(player.getPendingConnection()).thenReturn(connection);
        recordMessages(player);
        doAnswer(call -> record(player, call)).when(player).sendMessage(any(ChatMessageType.class), any(BaseComponent[].class));
        doAnswer(call -> record(player, call)).when(player).sendMessage(any(UUID.class), any(BaseComponent[].class));
        players.put(name, player);
        return player;
    }

    ServerInfo addServer(String name) {
        ServerInfo info = mock(ServerInfo.class);
        servers.put(name, info);
        return info;
    }

    private void recordMessages(CommandSender sender) {
        messages.put(sender, new ArrayList<>());
        doAnswer(call -> record(sender, call)).when(sender).sendMessage(any(BaseComponent[].class));
        doAnswer(call -> record(sender, call)).when(sender).sendMessage(any(BaseComponent.class));
        doAnswer(call -> messages.get(sender).add(call.getArgument(0))).when(sender).sendMessage(anyString());
    }

    private Object record(CommandSender sender, InvocationOnMock call) {
        StringBuilder text = new StringBuilder();
        for (Object argument : call.getArguments()) {
            if (argument instanceof BaseComponent component) {
                text.append(component.toLegacyText());
            }
        }
        return messages.get(sender).add(text.toString());
    }

    /** What the sender was told, with the colors in the legacy format. */
    List<String> messagesTo(CommandSender sender) {
        return messages.get(sender);
    }

    boolean execute(CommandSender sender, String line) {
        return plugins.dispatchCommand(sender, line);
    }

    List<String> suggest(CommandSender sender, String line) {
        List<String> suggestions = new ArrayList<>();
        plugins.dispatchCommand(sender, line, suggestions);
        return suggestions;
    }

    Set<String> commands() {
        return plugins.getCommands().stream().map(Map.Entry::getKey).collect(Collectors.toSet());
    }
}
