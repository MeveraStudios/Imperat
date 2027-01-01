package studio.mevera.imperat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEFAULTS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hypixel.hytale.common.plugin.PluginIdentifier;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.command.system.CommandRegistry;
import com.hypixel.hytale.server.core.command.system.CommandSender;
import com.hypixel.hytale.server.core.console.ConsoleSender;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.PluginManager;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import org.jetbrains.annotations.NotNull;
import org.joml.Vector3i;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import studio.mevera.imperat.annotations.types.Default;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.type.SimpleArgumentType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Runs commands through the object that the module registers with Hytale's command registry. */
final class HytaleImperatTest {

    private final ArenaCommand command = new ArenaCommand();
    private final Map<String, AbstractCommand> commands = new HashMap<>();
    private final Map<String, World> worlds = new HashMap<>();
    private final List<PlayerRef> players = new ArrayList<>();
    private final List<String> replies = new ArrayList<>();
    private final JavaPlugin plugin = mock(JavaPlugin.class);
    private final Universe universe = mock(Universe.class);
    private final HytaleServer server = mock(HytaleServer.class);
    private MockedStatic<Universe> currentUniverse;
    private MockedStatic<HytaleServer> currentServer;
    private CommandSender ann;
    private HytaleImperat<HytaleCommandSource> imperat;

    @BeforeEach
    void startImperat() {
        CommandRegistry registry = mock(CommandRegistry.class);
        when(plugin.getCommandRegistry()).thenReturn(registry);
        when(registry.registerCommand(any())).thenAnswer(call -> {
            AbstractCommand registered = call.getArgument(0);
            commands.put(registered.getName(), registered);
            registered.getAliases().forEach(alias -> commands.put(alias, registered));
            return null;
        });
        CommandManager manager = mock(CommandManager.class);
        when(manager.getCommandRegistration()).thenReturn(commands);
        when(server.getCommandManager()).thenReturn(manager);
        when(universe.getPlayers()).thenReturn(players);
        when(universe.getWorlds()).thenReturn(worlds);
        when(universe.getWorld(any(String.class))).thenAnswer(call -> worlds.get(call.<String>getArgument(0)));
        currentUniverse = mockStatic(Universe.class);
        currentUniverse.when(Universe::get).thenReturn(universe);
        currentServer = mockStatic(HytaleServer.class);
        currentServer.when(HytaleServer::get).thenReturn(server);

        ann = sender(CommandSender.class, "Ann");
        when(ann.hasPermission("arena.use")).thenReturn(true);
        imperat = HytaleImperat.builder(plugin).build();
        imperat.registerCommand(command);
    }

    @AfterEach
    void closeStatics() {
        currentServer.close();
        currentUniverse.close();
    }

    @Test
    void registersTheCommandWithItsAliasPermissionAndSubcommands() {
        AbstractCommand registered = commands.get("arena");

        assertThat(commands).containsOnlyKeys("arena", "a");
        assertThat(registered).isInstanceOf(InternalHytaleCommand.class);
        assertThat(registered.getPermission()).isEqualTo("arena.use");
        assertThat(registered.getSubCommands()).containsKeys("mode", "corner", "pay", "world", "reset", "whoami");
    }

    @Test
    void unregisteringRemovesEveryNameOfTheCommand() {
        imperat.unregisterCommand("a");

        assertThat(commands).isEmpty();
    }

    @Test
    void runsASubcommandWithItsOptionalArgumentAndFlags() {
        execute(ann, "arena mode creative");
        assertThat(command.calls).containsExactly(Arrays.asList(ann, GameMode.Creative, null, false, 3));

        command.calls.clear();
        execute(ann, "a mode adventure 5 -silent -limit 7");
        assertThat(command.calls).containsExactly(List.of(ann, GameMode.Adventure, 5, true, 7));
        assertThat(replies).isEmpty();
    }

    @Test
    void anArgumentOfSeveralWordsLeavesTheRestOfTheLineAlone() {
        execute(ann, "arena corner 1 2 3 blue");

        assertThat(command.calls).containsExactly(List.of(new Vector3i(1, 2, 3), "blue"));
    }

    @Test
    void aValueThatHytaleRefusesIsReportedToTheSender() {
        execute(ann, "arena mode nope");

        assertThat(replies).containsExactly("Invalid game mode: 'nope'");
        assertThat(command.calls).isEmpty();
    }

    @Test
    void aPlayerIsFoundByTheNameAlone() {
        PlayerRef bob = mock(PlayerRef.class);
        when(bob.getUsername()).thenReturn("Bob");
        players.add(bob);

        execute(ann, "arena pay Bob 5");
        assertThat(command.calls).containsExactly(List.of(bob, 5));

        execute(ann, "arena pay nobody 5");
        assertThat(replies).containsExactly("Player 'nobody' not found");
    }

    @Test
    void aWorldIsFoundByItsName() {
        World world = mock(World.class);
        worlds.put("lobby", world);

        execute(ann, "arena world lobby");
        assertThat(command.calls).containsExactly(List.of(world));

        execute(ann, "arena world nowhere");
        assertThat(replies).containsExactly("World 'nowhere' not found");
    }

    @Test
    void aSubcommandWithoutPermissionIsRefused() {
        execute(ann, "arena reset");
        assertThat(replies).singleElement().asString().contains("You don't have permission");
        assertThat(command.calls).isEmpty();

        when(ann.hasPermission("arena.reset")).thenReturn(true);
        execute(ann, "arena reset");
        assertThat(command.calls).containsExactly(List.of("reset"));
    }

    @Test
    void theConsoleNeedsNoPermissionAndIsNotAPlayer() {
        ConsoleSender console = sender(ConsoleSender.class, "Console");

        execute(console, "arena reset");
        assertThat(command.calls).containsExactly(List.of("reset"));

        execute(console, "arena whoami");
        assertThat(replies).containsExactly("Only players can do this!");
    }

    @Test
    void anArgumentTypeOfTheUserReplacesTheOneOfTheModule() {
        imperat = HytaleImperat.builder(plugin).argType(GameMode.class, new AlwaysCreative()).build();
        imperat.registerCommand(command);

        execute(ann, "arena mode nope");

        assertThat(command.calls).containsExactly(Arrays.asList(ann, GameMode.Creative, null, false, 3));
    }

    @Test
    void wrapsOnlyTheSendersOfThePlatform() {
        HytaleCommandSource source = imperat.wrapSender(ann);

        assertThat(source.name()).isEqualTo("Ann");
        assertThat(source.uuid()).isEqualTo(ann.getUuid());
        assertThat(source.origin()).isSameAs(ann);
        assertThat(source.isConsole()).isFalse();
        assertThatThrownBy(() -> imperat.wrapSender("Ann")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shuttingDownUnloadsThePlugin() {
        PluginManager plugins = mock(PluginManager.class);
        PluginIdentifier identifier = mock(PluginIdentifier.class);
        when(server.getPluginManager()).thenReturn(plugins);
        when(plugin.getIdentifier()).thenReturn(identifier);

        imperat.shutdownPlatform();

        verify(plugins).unload(identifier);
    }

    private void execute(CommandSender sender, String line) {
        AbstractCommand registered = commands.get(line.split(" ")[0]);
        ((InternalHytaleCommand<?>) registered).executeSync(new CommandContext(registered, sender, line));
    }

    private <T extends CommandSender> T sender(Class<T> type, String name) {
        T sender = mock(type, call -> {
            if (call.getMethod().getName().equals("sendMessage")) {
                replies.add(call.<Message>getArgument(0).getRawText());
            }
            return RETURNS_DEFAULTS.answer(call);
        });
        when(sender.getUsername()).thenReturn(name);
        when(sender.getUuid()).thenReturn(new UUID(0, name.hashCode()));
        return sender;
    }

    private static final class AlwaysCreative extends SimpleArgumentType<HytaleCommandSource, GameMode> {

        @Override
        public GameMode parse(
                @NotNull studio.mevera.imperat.context.CommandContext<HytaleCommandSource> context,
                @NotNull Argument<HytaleCommandSource> argument, @NotNull String input
        ) {
            return GameMode.Creative;
        }
    }

    @RootCommand({"arena", "a"})
    @Permission("arena.use")
    public static final class ArenaCommand {

        private final List<List<Object>> calls = new ArrayList<>();

        @SubCommand("mode")
        public void mode(HytaleCommandSource source, @Named("gamemode") GameMode mode, @Named("rounds") @Optional Integer rounds,
                @Switch({"silent", "s"}) boolean silent, @Flag({"limit", "l"}) @Default("3") int limit) {
            calls.add(Arrays.asList(source.origin(), mode, rounds, silent, limit));
        }

        @SubCommand("corner")
        public void corner(HytaleCommandSource source, @Named("corner") Vector3i corner, @Named("team") String team) {
            calls.add(List.of(corner, team));
        }

        @SubCommand("pay")
        public void pay(HytaleCommandSource source, @Named("player") PlayerRef player, @Named("amount") int amount) {
            calls.add(List.of(player, amount));
        }

        @SubCommand("world")
        public void world(HytaleCommandSource source, @Named("world") World world) {
            calls.add(List.of(world));
        }

        @SubCommand("reset")
        @Permission("arena.reset")
        public void reset(HytaleCommandSource source) {
            calls.add(List.of("reset"));
        }

        @SubCommand("whoami")
        public void whoAmI(PlayerRef player) {
            calls.add(List.of(player));
        }
    }
}
