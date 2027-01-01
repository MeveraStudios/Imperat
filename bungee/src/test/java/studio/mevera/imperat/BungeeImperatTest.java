package studio.mevera.imperat;

import static org.assertj.core.api.Assertions.assertThat;

import net.kyori.adventure.text.Component;
import net.md_5.bungee.api.CommandSender;
import net.md_5.bungee.api.ProxyServer;
import net.md_5.bungee.api.config.ServerInfo;
import net.md_5.bungee.api.connection.ProxiedPlayer;
import net.md_5.bungee.api.plugin.Plugin;
import net.md_5.bungee.api.plugin.PluginDescription;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import studio.mevera.imperat.annotations.types.Default;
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
import java.util.logging.Logger;

/** Runs commands through BungeeCord's own plugin manager, like a proxy does. */
final class BungeeImperatTest {

    private static final String NO_PERMISSION = "no_permission";

    private final FriendCommand command = new FriendCommand();
    private FakeProxy proxy;
    private TestPlugin plugin;
    private ProxiedPlayer ann;
    private BungeeImperat<BungeeCommandSource> imperat;

    @BeforeEach
    void startImperat() {
        proxy = new FakeProxy();
        plugin = new TestPlugin(proxy.server);
        ann = proxy.join("Ann", "friend.use");
        imperat = BungeeImperat.builder(plugin).build();
        imperat.registerCommand(command);
    }

    @AfterEach
    void closeAudiences() {
        // They are kept per plugin name, with the console of this proxy.
        imperat.shutdownPlatform();
    }

    // ---------------------------------------------------------------- registering

    @Test
    void registersTheCommandWithItsAliasesAndShortcuts() {
        assertThat(proxy.commands()).containsExactlyInAnyOrder("friend", "f", "friends");
        assertThat(proxy.plugins.getCommands()).allSatisfy(
                registered -> assertThat(registered.getValue()).isInstanceOf(InternalBungeeCommand.class));
    }

    @Test
    void registeringTheSameCommandAgainReplacesIt() {
        imperat.registerSimpleCommand(imperat.getCommand("friend"));

        assertThat(proxy.commands()).containsExactlyInAnyOrder("friend", "f", "friends");
        proxy.execute(ann, "friend add me");
        assertThat(command.calls).hasSize(1);
    }

    @Test
    void unregisteringRemovesEveryNameOfTheCommandOnly() {
        imperat.registerCommand(new SendCommand());

        imperat.unregisterCommand("f");
        assertThat(proxy.commands()).containsExactly("send");

        imperat.unregisterAllCommands();
        assertThat(proxy.commands()).isEmpty();
    }

    // ---------------------------------------------------------------- executing

    @Test
    void runsASubcommandWithItsOptionalArgumentAndFlags() {
        ProxiedPlayer bob = proxy.join("Bob");

        assertThat(proxy.execute(ann, "friend add bob")).isTrue();
        assertThat(command.calls).containsExactly(Arrays.asList(ann, bob, null, false, 3));

        command.calls.clear();
        proxy.execute(ann, "f add Bob hello -silent -limit 5");
        assertThat(command.calls).containsExactly(List.of(ann, bob, "hello", true, 5));
        assertThat(proxy.messagesTo(ann)).isEmpty();
    }

    @Test
    void aShortcutRunsItsSubcommand() {
        proxy.execute(ann, "friends");

        assertThat(proxy.messagesTo(ann)).singleElement().asString().endsWith("No friends yet");
    }

    @Test
    void withoutThePermissionBungeeCordRefusesTheCommand() {
        ProxiedPlayer guest = proxy.join("Guest");

        proxy.execute(guest, "friend add ann");

        assertThat(command.calls).isEmpty();
        assertThat(proxy.messagesTo(guest)).containsExactly(NO_PERMISSION);
        assertThat(proxy.suggest(guest, "friend ")).isEmpty();
        assertThat(proxy.plugins.isExecutableCommand("friend", ann)).isTrue();
    }

    @Test
    void aSubcommandWithoutPermissionIsRefusedAndNotSuggested() {
        proxy.execute(ann, "friend clear");
        assertThat(proxy.messagesTo(ann)).singleElement().asString().contains("You don't have permission");
        assertThat(command.calls).isEmpty();
        assertThat(proxy.suggest(ann, "friend ")).containsExactlyInAnyOrder("add", "list", "whoami");

        ProxiedPlayer admin = proxy.join("Admin", "friend.use", "friend.clear");
        assertThat(proxy.suggest(admin, "friend cl")).containsExactly("clear");
        proxy.execute(admin, "friend clear");
        assertThat(command.calls).containsExactly(List.of("clear"));
    }

    @Test
    void theConsoleNeedsNoPermissionAndIsNotAPlayer() {
        proxy.execute(proxy.console, "friend clear");
        assertThat(command.calls).containsExactly(List.of("clear"));

        proxy.execute(proxy.console, "friend whoami");
        assertThat(proxy.messagesTo(proxy.console)).singleElement().asString().endsWith("Only players can do this!");

        proxy.execute(ann, "friend whoami");
        assertThat(command.calls).last().isEqualTo(List.of(ann));
    }

    // ---------------------------------------------------------------- argument types

    @Test
    void anUnknownPlayerIsReportedToTheSender() {
        proxy.execute(ann, "friend add nobody");

        assertThat(proxy.messagesTo(ann)).singleElement().asString()
                .endsWith("A player with the name 'nobody' doesn't seem to be online");
        assertThat(command.calls).isEmpty();
    }

    @Test
    void meIsTheSenderExceptOnTheConsole() {
        proxy.execute(ann, "friend add me");
        assertThat(command.calls).containsExactly(Arrays.asList(ann, ann, null, false, 3));

        proxy.execute(proxy.console, "friend add me");
        assertThat(proxy.messagesTo(proxy.console)).singleElement().asString()
                .endsWith("A player with the name 'me' doesn't seem to be online");
    }

    @Test
    void aServerIsFoundByItsName() {
        SendCommand send = new SendCommand();
        imperat.registerCommand(send);
        ServerInfo lobby = proxy.addServer("lobby");

        proxy.execute(ann, "send to lobby");
        assertThat(send.server).isSameAs(lobby);

        proxy.execute(ann, "send to nowhere");
        assertThat(proxy.messagesTo(ann)).singleElement().asString()
                .endsWith("A server with the name 'nowhere' doesn't seem to exist");
    }

    @Test
    void anArgumentTypeOfTheUserReplacesTheOneOfTheModule() {
        ProxiedPlayer bob = proxy.join("Bob");
        imperat.unregisterAllCommands();
        imperat = BungeeImperat.builder(plugin).argType(ProxiedPlayer.class, new AlwaysThePlayer(bob)).build();
        imperat.registerCommand(command);

        proxy.execute(ann, "friend add nobody");

        assertThat(command.calls).containsExactly(Arrays.asList(ann, bob, null, false, 3));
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
        assertThat(proxy.suggest(ann, "friend ")).contains("whoami");
        assertThat(proxy.suggest(proxy.console, "friend ")).contains("list").doesNotContain("whoami");
    }

    // ---------------------------------------------------------------- the platform

    @Test
    void wrapsTheSendersOfThePlatform() {
        BungeeCommandSource player = imperat.wrapSender(ann);
        assertThat(player.name()).isEqualTo("Ann");
        assertThat(player.uuid()).isEqualTo(ann.getUniqueId());
        assertThat(player.origin()).isSameAs(ann);
        assertThat(player.isConsole()).isFalse();

        BungeeCommandSource console = imperat.createDummySender();
        assertThat(console.origin()).isSameAs(proxy.console);
        assertThat(console.isConsole()).isTrue();
    }

    @Test
    void repliesInTheColorOfTheirKind() {
        BungeeCommandSource source = imperat.wrapSender(ann);

        source.reply("§afine");
        source.warn("careful");
        source.error("no");

        assertThat(proxy.messagesTo(ann)).satisfiesExactly(
                reply -> assertThat(reply).endsWith("§afine"),
                warning -> assertThat(warning).endsWith("§ecareful"),
                error -> assertThat(error).endsWith("§cno"));
    }

    @Test
    void componentsReachTheSender() {
        imperat.createDummySender().reply(Component.text("to the console"));
        imperat.wrapSender(ann).reply(Component.text("to a player"));

        assertThat(proxy.messagesTo(proxy.console)).singleElement().asString().contains("to the console");
        assertThat(proxy.messagesTo(ann)).singleElement().asString().contains("to a player");
    }

    @Test
    void shuttingDownDisablesThePlugin() {
        imperat.shutdownPlatform();

        assertThat(plugin.disabled).isEqualTo(1);
    }

    private static final class TestPlugin extends Plugin {

        private final ProxyServer proxy;
        private int disabled;

        private TestPlugin(ProxyServer proxy) {
            super(proxy, new PluginDescription());
            this.proxy = proxy;
        }

        // BungeeCord sets these when it loads the plugin, not in the constructor.

        @Override
        public ProxyServer getProxy() {
            return proxy;
        }

        @Override
        public PluginDescription getDescription() {
            PluginDescription description = new PluginDescription();
            description.setName("TestPlugin");
            return description;
        }

        @Override
        public Logger getLogger() {
            return proxy.getLogger();
        }

        @Override
        public void onDisable() {
            disabled++;
        }
    }

    private static final class AlwaysThePlayer extends SimpleArgumentType<BungeeCommandSource, ProxiedPlayer> {

        private final ProxiedPlayer player;

        private AlwaysThePlayer(ProxiedPlayer player) {
            this.player = player;
        }

        @Override
        public ProxiedPlayer parse(
                @NotNull CommandContext<BungeeCommandSource> context, @NotNull Argument<BungeeCommandSource> argument, @NotNull String input
        ) {
            return player;
        }
    }

    @RootCommand({"friend", "f"})
    @Permission("friend.use")
    public static final class FriendCommand {

        private final List<List<Object>> calls = new ArrayList<>();

        @SubCommand("add")
        public void add(CommandSender sender, @Named("player") ProxiedPlayer player, @Named("note") @Optional String note,
                @Switch({"silent", "s"}) boolean silent, @Flag({"limit", "l"}) @Default("3") int limit) {
            calls.add(Arrays.asList(sender, player, note, silent, limit));
        }

        @SubCommand("clear")
        @Permission("friend.clear")
        public void clear(BungeeCommandSource source) {
            calls.add(List.of("clear"));
        }

        @SubCommand("list")
        @Shortcut("friends")
        public void list(BungeeCommandSource source) {
            source.reply("No friends yet");
        }

        @SubCommand("whoami")
        public void whoAmI(ProxiedPlayer player) {
            calls.add(List.of(player));
        }
    }

    @RootCommand("send")
    public static final class SendCommand {

        private ServerInfo server;

        @SubCommand("to")
        public void to(BungeeCommandSource source, @Named("server") ServerInfo server) {
            this.server = server;
        }
    }
}
