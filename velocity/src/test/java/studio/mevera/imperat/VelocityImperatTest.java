package studio.mevera.imperat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.velocitypowered.api.plugin.PluginContainer;
import com.velocitypowered.api.plugin.PluginManager;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.server.ServerInfo;
import net.kyori.adventure.text.Component;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import studio.mevera.imperat.annotations.types.Context;
import studio.mevera.imperat.annotations.types.Default;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Shortcut;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.type.SimpleArgumentType;
import studio.mevera.imperat.context.CommandContext;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;

/** Runs commands through the object that the module registers with Velocity's command manager. */
final class VelocityImperatTest {

    private final Object plugin = new Object();
    private final FriendCommand command = new FriendCommand();
    private FakeProxy proxy;
    private Player ann;
    private VelocityImperat<Object, VelocityCommandSource> imperat;

    @BeforeEach
    void startImperat() {
        proxy = new FakeProxy();
        ann = proxy.join("Ann", "friend.use");
        imperat = VelocityImperat.builder(plugin, proxy.server).build();
        imperat.registerCommand(command);
    }

    // ---------------------------------------------------------------- registering

    @Test
    void registersTheCommandWithItsAliasesAndShortcutsForThePlugin() {
        assertThat(proxy.commands).containsOnlyKeys("friend", "f", "friends");
        assertThat(proxy.commands.get("f")).isSameAs(proxy.commands.get("friend"));
        assertThat(proxy.commands.get("f").getNode().getName()).isEqualTo("friend");
        assertThat(proxy.metas).allSatisfy(meta -> assertThat(meta.getPlugin()).isSameAs(plugin));
    }

    @Test
    void registeringTheSameCommandAgainReplacesIt() {
        var before = proxy.commands.get("friend");

        imperat.registerSimpleCommand(imperat.getCommand("friend"));

        assertThat(proxy.commands).containsOnlyKeys("friend", "f", "friends");
        assertThat(proxy.commands.get("friend")).isNotSameAs(before);
    }

    @Test
    void unregisteringRemovesEveryNameOfTheCommandOnly() {
        imperat.registerCommand(new SendCommand());

        imperat.unregisterCommand("f");
        assertThat(proxy.commands).containsOnlyKeys("send");

        imperat.unregisterAllCommands();
        assertThat(proxy.commands).isEmpty();
    }

    // ---------------------------------------------------------------- executing

    @Test
    void runsASubcommandWithItsOptionalArgumentAndFlags() {
        Player bob = proxy.join("Bob");

        assertThat(proxy.execute(ann, "friend add bob")).isTrue();
        assertThat(command.calls).containsExactly(Arrays.asList(ann, bob, null, false, 3));

        command.calls.clear();
        assertThat(proxy.execute(ann, "f add Bob hello -silent -limit 5")).isTrue();
        assertThat(command.calls).containsExactly(List.of(ann, bob, "hello", true, 5));
        verify(ann, never()).sendRichMessage(anyString());
    }

    @Test
    void aNamespacedLabelRunsTheCommand() {
        proxy.commands.put("plugin:friend", proxy.commands.get("friend"));

        proxy.execute(ann, "plugin:friend add me");

        assertThat(command.calls).containsExactly(Arrays.asList(ann, ann, null, false, 3));
        assertThat(proxy.suggest(ann, "plugin:friend a")).containsExactly("add");
    }

    @Test
    void aShortcutRunsItsSubcommand() {
        proxy.execute(ann, "friends");

        verify(ann).sendRichMessage("No friends yet");
    }

    @Test
    void withoutThePermissionVelocityHidesTheCommand() {
        Player guest = proxy.join("Guest");

        assertThat(proxy.execute(guest, "friend add ann")).isFalse();
        assertThat(proxy.suggest(guest, "friend ")).isEmpty();
        assertThat(command.calls).isEmpty();
    }

    @Test
    void aSubcommandWithoutPermissionIsRefusedAndNotSuggested() {
        assertThat(proxy.execute(ann, "friend clear")).isTrue();
        verify(ann).sendRichMessage(contains("You don't have permission"));
        assertThat(command.calls).isEmpty();
        assertThat(proxy.suggest(ann, "friend ")).containsExactlyInAnyOrder("add", "list", "whoami");

        Player admin = proxy.join("Admin", "friend.use", "friend.clear");
        assertThat(proxy.suggest(admin, "friend cl")).containsExactly("clear");
        proxy.execute(admin, "friend clear");
        assertThat(command.calls).containsExactly(List.of("clear"));
    }

    @Test
    void theConsoleNeedsNoPermissionAndIsNotAPlayer() {
        assertThat(proxy.execute(proxy.console, "friend clear")).isTrue();
        assertThat(command.calls).containsExactly(List.of("clear"));

        proxy.execute(proxy.console, "friend whoami");
        verify(proxy.console).sendRichMessage("Only players can do this!");

        proxy.execute(ann, "friend whoami");
        verify(ann).sendRichMessage("Ann");
    }

    @Test
    void aCommandForTheConsoleRefusesPlayers() {
        imperat.registerCommand(new SendCommand());

        proxy.execute(ann, "send console");
        verify(ann).sendRichMessage("Only console can do this!");

        proxy.execute(proxy.console, "send console");
        verify(proxy.console).sendMessage(Component.text("sent"));
    }

    // ---------------------------------------------------------------- argument types

    @Test
    void anUnknownPlayerIsReportedToTheSender() {
        proxy.execute(ann, "friend add nobody");

        verify(ann).sendRichMessage("A player with the name 'nobody' doesn't seem to be online");
        assertThat(command.calls).isEmpty();
    }

    @Test
    void meIsTheSenderExceptOnTheConsole() {
        proxy.execute(ann, "friend add me");
        assertThat(command.calls).containsExactly(Arrays.asList(ann, ann, null, false, 3));

        proxy.execute(proxy.console, "friend add me");
        verify(proxy.console).sendRichMessage("Only players can do this!");
    }

    @Test
    void aServerIsFoundByItsName() {
        SendCommand send = new SendCommand();
        imperat.registerCommand(send);
        ServerInfo lobby = proxy.addServer("lobby");

        proxy.execute(ann, "send to lobby");
        assertThat(send.server).isSameAs(lobby);

        proxy.execute(ann, "send to nowhere");
        verify(ann).sendRichMessage("A server with the name 'nowhere' doesn't seem to exist");
    }

    @Test
    void anArgumentTypeOfTheUserReplacesTheOneOfTheModule() {
        Player bob = proxy.join("Bob");
        imperat = VelocityImperat.builder(plugin, proxy.server).argType(Player.class, new AlwaysThePlayer(bob)).build();
        imperat.registerCommand(command);

        proxy.execute(ann, "friend add nobody");

        assertThat(command.calls).containsExactly(Arrays.asList(ann, bob, null, false, 3));
    }

    @Test
    void aContextArgumentOfTheUserReplacesTheOneOfTheModule() {
        Player bob = proxy.join("Bob");
        imperat = VelocityImperat.builder(plugin, proxy.server).contextArgumentProvider(Player.class, (context, parameter) -> bob).build();
        imperat.registerCommand(new ContextCommand());
        proxy.execute(ann, "context");

        verify(bob).sendRichMessage("found");
    }

    @Test
    void aPlayerInTheContextIsTheSender() {
        imperat.registerCommand(new ContextCommand());

        proxy.execute(ann, "context");
        verify(ann).sendRichMessage("found");

        proxy.execute(proxy.console, "context");
        verify(proxy.console).sendRichMessage("Only players can do this!");
    }

    // ---------------------------------------------------------------- completing

    @Test
    void completesThroughTheRegisteredCommand() {
        proxy.join("Bob");
        proxy.join("Bella");

        assertThat(proxy.suggest(ann, "friend a")).containsExactly("add");
        assertThat(proxy.suggest(ann, "friend add ")).contains("Ann", "Bob", "Bella");
        assertThat(proxy.suggest(ann, "f add B")).containsExactlyInAnyOrder("Bob", "Bella");
        assertThat(proxy.suggest(ann, "friend add Bob hello -s")).contains("-silent");
    }

    @Test
    void completesOnlyWhatTheKindOfSenderCanRun() {
        imperat.registerCommand(new SendCommand());

        assertThat(proxy.suggest(ann, "send ")).containsExactly("to");
        assertThat(proxy.suggest(proxy.console, "send ")).containsExactlyInAnyOrder("to", "console");
        assertThat(proxy.suggest(ann, "friend ")).contains("whoami");
        assertThat(proxy.suggest(proxy.console, "friend ")).contains("list").doesNotContain("whoami");
    }

    // ---------------------------------------------------------------- the platform

    @Test
    void wrapsTheSendersOfThePlatform() {
        VelocityCommandSource player = imperat.wrapSender(ann);
        assertThat(player.name()).isEqualTo("Ann");
        assertThat(player.uuid()).isEqualTo(ann.getUniqueId());
        assertThat(player.origin()).isSameAs(ann);
        assertThat(player.isConsole()).isFalse();

        VelocityCommandSource console = imperat.createDummySender();
        assertThat(console.origin()).isSameAs(proxy.console);
        assertThat(console.isConsole()).isTrue();

        player.warn("careful");
        verify(ann).sendRichMessage("<yellow>careful</yellow>");
        player.error("no");
        verify(ann).sendRichMessage("<red>no</red>");
    }

    @Test
    void shuttingDownStopsTheExecutorOfThePlugin() {
        PluginManager plugins = mock(PluginManager.class);
        PluginContainer container = mock(PluginContainer.class);
        ExecutorService executor = mock(ExecutorService.class);
        when(proxy.server.getPluginManager()).thenReturn(plugins);
        when(container.getExecutorService()).thenReturn(executor);
        when(plugins.fromInstance(any())).thenReturn(java.util.Optional.empty());

        imperat.shutdownPlatform();
        verify(executor, never()).shutdown();

        when(plugins.fromInstance(plugin)).thenReturn(java.util.Optional.of(container));
        imperat.shutdownPlatform();
        verify(executor).shutdown();
    }

    private static final class AlwaysThePlayer extends SimpleArgumentType<VelocityCommandSource, Player> {

        private final Player player;

        private AlwaysThePlayer(Player player) {
            this.player = player;
        }

        @Override
        public Player parse(
                @NotNull CommandContext<VelocityCommandSource> context, @NotNull Argument<VelocityCommandSource> argument, @NotNull String input
        ) {
            return player;
        }
    }

    @RootCommand({"friend", "f"})
    @Permission("friend.use")
    public static final class FriendCommand {

        private final List<List<Object>> calls = new ArrayList<>();

        @SubCommand("add")
        public void add(VelocityCommandSource source, @Named("player") Player player, @Named("note") @Optional String note,
                @Switch({"silent", "s"}) boolean silent, @Flag({"limit", "l"}) @Default("3") int limit) {
            calls.add(Arrays.asList(source.origin(), player, note, silent, limit));
        }

        @SubCommand("clear")
        @Permission("friend.clear")
        public void clear(VelocityCommandSource source) {
            calls.add(List.of("clear"));
        }

        @SubCommand("list")
        @Shortcut("friends")
        public void list(VelocityCommandSource source) {
            source.reply("No friends yet");
        }

        @SubCommand("whoami")
        public void whoAmI(Player player) {
            player.sendRichMessage(player.getUsername());
        }
    }

    @RootCommand("send")
    public static final class SendCommand {

        private ServerInfo server;

        @SubCommand("to")
        public void to(VelocityCommandSource source, @Named("server") ServerInfo server) {
            this.server = server;
        }

        @SubCommand("console")
        public void console(ConsoleCommandSource console) {
            console.sendMessage(Component.text("sent"));
        }
    }

    @RootCommand("context")
    public static final class ContextCommand {

        @Execute
        public void run(VelocityCommandSource source, @Context Player player) {
            player.sendRichMessage("found");
        }
    }
}
