package studio.mevera.imperat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.network.ProtocolVersion;
import com.velocitypowered.api.plugin.PluginContainer;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.velocitypowered.api.proxy.Player;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import studio.mevera.imperat.annotations.types.Default;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Secret;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.annotations.types.Switch;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** What players get to see of a command, and what the proxy does with the lines they type. */
final class VelocityCommandTreeTest {

    private final Object plugin = new Object();
    private final List<String> calls = new ArrayList<>();
    private FakeProxy proxy;
    private Player ann;
    private Player admin;
    private VelocityImperat<Object, VelocityCommandSource> imperat;

    @BeforeEach
    void startImperat() {
        proxy = new FakeProxy();
        proxy.load(plugin, mock(PluginContainer.class));
        ann = proxy.join("Ann", "mail.use");
        admin = proxy.join("Admin", "mail.use", "mail.clear", "mail.urgent");
        imperat = VelocityImperat.builder(plugin, proxy.server).build();
        imperat.registerCommand(new MailCommand());
    }

    // ---------------------------------------------------------------- the tree of a player

    @Test
    void aPlayerGetsTheSubcommandsAndArgumentsOfACommand() {
        FakeClient client = proxy.commandsFor(ann);

        assertThat(client.names()).containsExactlyInAnyOrder("mail", "post");
        assertThat(client.after("mail")).containsExactlyInAnyOrder("send", "write", "read");
        assertThat(client.after("mail", "send")).contains("player").doesNotContain("arguments");
        assertThat(client.colors("mail send Ann lobby")).containsExactly("mail", "send", "player", "server");
        assertThat(client.colors("mail read")).containsExactly("mail", "read");
    }

    @Test
    void everyAliasHasTheSameTreeUnderItsOwnName() {
        FakeClient client = proxy.commandsFor(ann);

        assertThat(client.after("post")).isEqualTo(client.after("mail"));
        assertThat(client.commands().getChild("post").getChild("send")).isSameAs(client.commands().getChild("mail").getChild("send"));
        assertThat(client.colors("post send Ann")).containsExactly("post", "send", "player");
    }

    @Test
    void aPlayerDoesNotGetWhatHeMayNotUse() {
        assertThat(proxy.commandsFor(ann).after("mail")).doesNotContain("clear", "hidden");
        assertThat(proxy.commandsFor(admin).after("mail")).contains("clear").doesNotContain("hidden");
    }

    @Test
    void onlyArgumentTypesOfMinecraftAreSent() {
        imperat.registerCommand(new FlagCommand());

        assertThat(proxy.commandsFor(admin).argumentTypes()).isNotEmpty().allMatch(StringArgumentType.class::isInstance);
    }

    @Test
    void flagsHaveNodes() {
        assertThat(proxy.commandsFor(ann).colors("mail send Ann -copy lobby -times 3"))
                .startsWith("mail", "send", "player").hasSize(7);
    }

    @Test
    void theClientNeverHasToAskTwice() {
        imperat.registerCommand(new FlagCommand());
        imperat.registerCommand(new OverloadCommand());
        imperat.registerCommand(new PayCommand());
        imperat.registerCommand(new TownCommand());

        for (Player player : List.of(ann, admin)) {
            assertThat(proxy.commandsFor(player).allNodes())
                    .allSatisfy(node -> assertThat(FakeClient.askingAfter(node)).hasSizeLessThan(2));
        }
    }

    @Test
    void aCommandWithManyFlagsStaysSmall() {
        imperat.registerCommand(new FlagCommand());

        assertThat(proxy.commandsFor(admin).allNodes()).hasSizeLessThan(400);
    }

    @Test
    void greedyTextTakesTheRestOfTheLine() {
        assertThat(proxy.commandsFor(ann).colors("mail write Ann what: a day!")).containsExactly("mail", "write", "player", "text");
    }

    // ---------------------------------------------------------------- completions

    @Test
    void theClientShowsCompletionsEverywhere() {
        proxy.join("Bob");
        FakeClient client = proxy.commandsFor(ann);

        assertThat(client.complete("mail ")).containsExactlyInAnyOrder("send", "write", "read");
        assertThat(client.complete("mail s")).containsExactly("send");
        assertThat(client.complete("mail send B")).containsExactly("Bob");
        assertThat(client.complete("post send ")).contains("Ann", "Bob");
        assertThat(client.complete("mail send Ann ")).contains("lobby", "-copy", "-times");
        assertThat(client.complete("mail send Ann lobby -t")).contains("-times");
        assertThat(client.complete("mail send Ann -times ")).contains("10", "20");
        assertThat(client.complete("mail send Ann -copy l")).containsExactly("lobby");
    }

    @Test
    void aValueTheClientCannotReadDoesNotStopCompletions() {
        imperat.registerCommand(new FlagCommand());

        assertThat(proxy.commandsFor(ann).complete("many a:b e")).containsExactly("end");
    }

    @Test
    void completionsReplaceTheWordTheyComplete() {
        var suggestion = proxy.suggestions(ann, "mail send Ann lo").getList().get(0);

        assertThat(suggestion.apply("mail send Ann lo")).isEqualTo("mail send Ann lobby");
    }

    @Test
    void greedyTextIsCompletedAsAWhole() {
        var completions = proxy.suggestions(ann, "mail write Ann see y").getList();

        assertThat(completions).extracting(completion -> completion.apply("mail write Ann see y")).contains("mail write Ann see you");
    }

    @Test
    void completionsGoOnBehindAWordThatEndsAnotherOverload() {
        imperat.registerCommand(new PayCommand());
        imperat.registerCommand(new ReversedPayCommand());

        for (String label : List.of("pay", "reversed")) {
            FakeClient client = proxy.commandsFor(ann);
            assertThat(client.complete(label + " ")).containsExactlyInAnyOrder("Ann", "Bob");
            assertThat(client.complete(label + " A")).containsExactly("Ann");
            assertThat(client.complete(label + " Ann ")).containsExactlyInAnyOrder("10", "100");
            assertThat(client.complete(label + " Ann x ")).containsExactlyInAnyOrder("gold", "iron");
            assertThat(client.colors(label + " Ann x gold")).hasSize(4);
            assertThat(client.colors(label + " 3")).hasSize(2);
        }
    }

    @Test
    void argumentsThatAClientCannotTellApartLeadToTheSame() {
        imperat.registerCommand(new PayCommand());

        FakeClient client = proxy.commandsFor(ann);
        assertThat(client.after("pay")).containsExactlyInAnyOrder("page", "target");
        assertThat(client.after("pay", "target")).containsExactlyInAnyOrder("amount", "money");
        assertThat(client.after("pay", "page")).containsExactlyInAnyOrder("amount", "money");
    }

    @Test
    void differentNodesOfOneNameAreKeptApart() {
        LiteralCommandNode<CommandSource> command = LiteralArgumentBuilder.<CommandSource>literal("same")
                .then(argument("page", StringArgumentType.word()).then(LiteralArgumentBuilder.literal("list")))
                .then(argument("target", StringArgumentType.word())
                        .then(argument("list", StringArgumentType.word()).then(argument("end", StringArgumentType.word())))
                        .then(argument("end", StringArgumentType.greedyString())))
                .then(argument("name", StringArgumentType.word()).then(argument("end", StringArgumentType.word())))
                .build();
        RootCommandNode<CommandSource> root = new RootCommandNode<>();
        root.addChild(new PlayerCommandTree(ann).copyOf(command, "same").orElseThrow());

        FakeClient client = new FakeClient(proxy, ann, root);
        assertThat(client.after("same", "page")).containsExactlyInAnyOrder("list", "list_2", "end", "end_2");
        assertThat(client.after("same", "page", "list")).isEmpty();
        assertThat(client.colors("same x y z")).containsExactly("same", "page", "list_2", "end");
        assertThat(client.colors("same x what: a day")).containsExactly("same", "page", "end_2");
    }

    @Test
    void whatFollowsAnOverloadIsOnlyShownToThoseWhoMayUseIt() {
        imperat.registerCommand(new StaffCommand());

        assertThat(proxy.commandsFor(admin).complete("staff x ")).containsExactly("urgent");
        assertThat(proxy.commandsFor(ann).after("staff")).containsExactly("page");
        assertThat(proxy.commandsFor(ann).after("staff", "page")).isEmpty();
    }

    /** Whatever the proxy has for a line, the client has to show. It may know more than the proxy, such as a literal. */
    @Test
    void theClientShowsAllThatTheProxyOffers() {
        List.of(new FlagCommand(), new OverloadCommand(), new PayCommand(), new ReversedPayCommand(), new StaffCommand(), new TownCommand())
                .forEach(imperat::registerCommand);
        Map<String, List<String>> wordsByLabel = Map.of(
                "mail", List.of("send", "write", "Ann", "lobby", "-copy", "-times", "see"),
                "many", List.of("sub", "x", "a:b", "-a", "-d", "-d=4"),
                "level", List.of("low", "1", "-x"),
                "pay", List.of("Ann", "5", "a:b", "gold"),
                "reversed", List.of("Ann", "5", "a:b", "gold"),
                "staff", List.of("x", "5", "urgent"),
                "town", List.of("claim", "plot", "set", "pvp", "5", "-r")
        );

        for (Player player : List.of(ann, admin)) {
            FakeClient client = proxy.commandsFor(player);
            wordsByLabel.forEach((label, words) -> {
                for (String line : linesOf(label, words, 3)) {
                    for (String typed : List.of(line + " ", line + " -", line + " h")) {
                        assertThat(client.complete(typed)).as(typed).containsAll(proxy.suggest(player, typed));
                    }
                }
            });
        }
    }

    private static List<String> linesOf(String label, List<String> words, int mostWords) {
        List<String> lines = new ArrayList<>(List.of(label));
        List<String> longest = lines;
        for (int length = 1; length <= mostWords; length++) {
            longest = longest.stream().flatMap(line -> words.stream().map(word -> line + " " + word)).toList();
            lines.addAll(longest);
        }
        return lines;
    }

    @Test
    void completionsOfWholeTextsNeedAClientThatKnowsWhereTheyStart() {
        Player old = proxy.join(ProtocolVersion.MINECRAFT_1_12_2, "Old", "mail.use");
        Player first = proxy.join(ProtocolVersion.MINECRAFT_1_13, "First", "mail.use");

        assertThat(proxy.suggest(first, "mail write Ann see y")).containsExactly("see you");
        // These replace the last word, whatever the proxy says: "mail write Ann see see you".
        for (CommandSource source : List.of(old, proxy.console)) {
            assertThat(proxy.suggest(source, "mail write Ann see y")).isEmpty();
            assertThat(proxy.suggest(source, "post write Ann see y")).isEmpty();
        }
    }

    @Test
    void theConsoleAndOldClientsCompleteTheWordUnderTheCursor() {
        when(proxy.console.hasPermission(anyString())).thenReturn(true);
        Player old = proxy.join(ProtocolVersion.MINECRAFT_1_12_2, "Old", "mail.use", "mail.clear");

        for (CommandSource source : List.of(old, proxy.console)) {
            assertThat(proxy.suggest(source, "mail ")).containsExactlyInAnyOrder("send", "write", "read", "clear");
            assertThat(proxy.suggest(source, "mail cl")).containsExactly("clear");
            assertThat(proxy.suggest(source, "post send A")).containsExactlyInAnyOrder("Ann", "Admin");
            assertThat(proxy.suggest(source, "mail send Ann -times ")).containsExactlyInAnyOrder("10", "20");
            assertThat(proxy.suggest(source, "mail write Ann ")).contains("see you", "hello");
            assertThat(proxy.suggest(source, "mail write Ann s")).containsExactly("see you");
            assertThat(proxy.suggestions(source, "mail send Ann lo").getList())
                    .extracting(completion -> completion.apply("mail send Ann lo")).containsExactly("mail send Ann lobby");
        }
    }

    @Test
    void anOverloadIsOnlyShownToThoseWhoMayUseIt() {
        imperat.registerCommand(new OverloadCommand());

        assertThat(proxy.commandsFor(ann).after("level")).containsExactly("name");
        assertThat(proxy.commandsFor(ann).complete("level ")).containsExactly("low");
        assertThat(proxy.commandsFor(admin).complete("level ")).containsExactlyInAnyOrder("low", "1");
    }

    // ---------------------------------------------------------------- lines that do not fit the tree

    @Test
    void imperatAnswersLinesThatDoNotFit() {
        assertThat(proxy.execute(ann, "mail nonsense")).isTrue();
        verify(ann).sendRichMessage(contains("nonsense"));

        assertThat(proxy.execute(ann, "mail read and more")).isTrue();
        verify(ann).sendRichMessage(contains("read and more"));

        assertThat(proxy.execute(ann, "mail clear")).isTrue();
        verify(ann).sendRichMessage(contains("You don't have permission"));
        assertThat(calls).isEmpty();
    }

    @Test
    void aSecretSubcommandStillRuns() {
        proxy.execute(ann, "mail hidden");

        assertThat(calls).containsExactly("hidden");
    }

    @Test
    void textArrivesAsTyped() {
        proxy.execute(ann, "mail write Ann what:  a \"day\"");

        assertThat(calls).containsExactly("write what:  a \"day\"");
    }

    // ---------------------------------------------------------------- who has the command

    @Test
    void withoutPermissionEverythingIsLeftToTheServer() {
        Player guest = proxy.join("Guest");

        assertThat(proxy.execute(guest, "mail")).isFalse();
        assertThat(proxy.execute(guest, "mail send Ann")).isFalse();
        assertThat(proxy.commandsFor(guest).names()).isEmpty();
        assertThat(proxy.commandsFor(guest, serverCommand("mail")).after("mail")).containsExactly("server");
    }

    @Test
    void theCommandOfTheProxyReplacesTheOneOfTheServer() {
        FakeClient client = proxy.commandsFor(ann, serverCommand("mail"), serverCommand("spawn"));

        assertThat(client.names()).containsExactlyInAnyOrder("mail", "post", "spawn");
        assertThat(client.after("mail")).contains("send").doesNotContain("server");
        assertThat(client.after("spawn")).containsExactly("server");
    }

    @Test
    void commandsThatTheProxyDoesNotAnnounceStayAway() {
        proxy.commandsFor(ann);
        RootCommandNode<CommandSource> ofServer = new RootCommandNode<>();
        ofServer.addChild(serverCommand("mail"));

        assertThat(proxy.sendTo(ann, ofServer).after("mail")).containsExactly("server");
    }

    @Test
    void aCommandForTheConsoleIsNotShownButStillAnswers() {
        imperat.registerCommand(new StopCommand());

        assertThat(proxy.commandsFor(ann).names()).doesNotContain("halt");
        assertThat(proxy.execute(ann, "halt")).isTrue();
        verify(ann).sendRichMessage("Only console can do this!");
        assertThat(proxy.execute(proxy.console, "halt")).isTrue();
        assertThat(calls).containsExactly("halt");
    }

    @Test
    void anUnregisteredCommandIsGoneAndAnotherOneCanFollow() {
        imperat.unregisterCommand("mail");
        assertThat(proxy.commandsFor(ann).names()).isEmpty();

        imperat.registerCommand(new StopCommand());
        imperat.registerCommand(new MailCommand());
        assertThat(proxy.commandsFor(ann).after("mail")).contains("send");
    }

    @Test
    void aNameWithCapitalLettersIsFoundInLowerCase() {
        imperat.registerCommand(new CapitalCommand());

        assertThat(proxy.commandsFor(ann).after("capital")).containsExactly("go");
        assertThat(proxy.execute(ann, "capital go")).isTrue();
        assertThat(calls).containsExactly("go");
    }

    // ---------------------------------------------------------------- listening for players

    @Test
    void commandsMayBeRegisteredInTheConstructorOfThePlugin() {
        Object latePlugin = new Object();
        proxy.commands.clear();
        imperat = VelocityImperat.builder(latePlugin, proxy.server).build();
        imperat.registerCommand(new MailCommand());
        assertThat(proxy.execute(proxy.console, "mail read")).isTrue();

        proxy.load(latePlugin, mock(PluginContainer.class));

        assertThat(proxy.commandsFor(ann).after("mail")).contains("send");
    }

    @Test
    void twoInstancesOfOnePluginDoNotGetInEachOthersWay() {
        var other = VelocityImperat.builder(plugin, proxy.server).build();
        other.registerCommand(new StopCommand());
        other.registerCommand(new CapitalCommand());

        FakeClient client = proxy.commandsFor(ann);
        assertThat(client.after("mail")).contains("send");
        assertThat(client.after("capital")).containsExactly("go");
    }

    @Test
    void afterShuttingDownNothingListens() {
        proxy.commandsFor(ann);
        assertThat(proxy.hasListeners()).isTrue();

        imperat.shutdownPlatform();

        assertThat(proxy.hasListeners()).isFalse();
        assertThat(proxy.commandsFor(ann).after("mail")).containsExactly("arguments");
        assertThat(proxy.hasListeners()).isFalse();
    }

    @Test
    void aFailureLeavesTheCommandsThatTheProxyKnows() {
        proxy.commands.clear();
        imperat = VelocityImperat.builder(plugin, proxy.server).permissionChecker((source, permission) -> {
            if ("mail.clear".equals(permission)) {
                throw new IllegalStateException("no connection");
            }
            return true;
        }).build();
        imperat.registerCommand(new MailCommand());
        proxy.execute(proxy.console, "mail read");
        RootCommandNode<CommandSource> root = new RootCommandNode<>();
        proxy.commands.forEach((alias, command) -> root.addChild(command.getNode()));

        assertThatThrownBy(() -> proxy.sendTo(ann, root)).hasMessage("no connection");

        assertThat(root.getChild("mail")).isSameAs(proxy.commands.get("mail").getNode());
    }

    @Test
    void theClientMarksWhatDoesNotFit() {
        FakeClient client = proxy.commandsFor(ann);

        assertThatThrownBy(() -> client.colors("mail nonsense")).hasMessageContaining("nonsense");
    }

    private static RequiredArgumentBuilder<CommandSource, String> argument(String name, StringArgumentType type) {
        return RequiredArgumentBuilder.argument(name, type);
    }

    private static LiteralCommandNode<CommandSource> serverCommand(String name) {
        return LiteralArgumentBuilder.<CommandSource>literal(name).then(LiteralArgumentBuilder.literal("server")).build();
    }

    @RootCommand({"mail", "post"})
    @Permission("mail.use")
    public final class MailCommand {

        @SubCommand("send")
        public void send(
                VelocityCommandSource source, @Named("player") Player player, @Named("server") @Optional @Suggest({"lobby", "games"}) String server,
                @Switch({"copy", "c"}) boolean copy, @Flag({"times", "t"}) @Default("1") @Suggest({"10", "20"}) int times
        ) {
            calls.add("send");
        }

        @SubCommand("write")
        public void write(
                VelocityCommandSource source, @Named("player") Player player, @Named("text") @Greedy @Suggest({"see you", "hello"}) String text
        ) {
            calls.add("write " + text);
        }

        @SubCommand("read")
        public void read(VelocityCommandSource source) {
            calls.add("read");
        }

        @SubCommand("clear")
        @Permission("mail.clear")
        public void clear(VelocityCommandSource source) {
            calls.add("clear");
        }

        @SubCommand("hidden")
        @Secret
        public void hidden(VelocityCommandSource source) {
            calls.add("hidden");
        }
    }

    @RootCommand("many")
    public static final class FlagCommand {

        @Execute
        public void run(
                VelocityCommandSource source, @Named("first") String first, @Named("second") @Optional @Suggest("end") String second,
                @Switch("a") boolean a, @Switch("b") boolean b, @Switch("c") boolean c,
                @Flag("d") @Default("1") int d, @Flag("e") @Default("1") int e, @Flag("f") @Default("x") String f
        ) {
        }

        @SubCommand("sub")
        public void sub(VelocityCommandSource source, @Named("value") @Optional String value, @Switch("g") boolean g) {
        }
    }

    @RootCommand("level")
    public static final class OverloadCommand {

        @Execute
        public void byName(VelocityCommandSource source, @Named("name") @Suggest("low") String name) {
        }

        @Execute
        @Permission("mail.urgent")
        public void byNumber(VelocityCommandSource source, @Named("number") @Suggest("1") int number) {
        }
    }

    @RootCommand("pay")
    public static final class PayCommand {

        @Execute
        public void info(VelocityCommandSource source, @Named("page") int page) {
        }

        @Execute
        public void pay(
                VelocityCommandSource source, @Named("target") @Suggest({"Ann", "Bob"}) String target, @Named("amount") @Suggest({"10", "100"}) int amount
        ) {
        }

        @Execute
        public void payWith(
                VelocityCommandSource source, @Named("target") @Suggest({"Ann", "Bob"}) String target,
                @Named("money") String money, @Named("kind") @Suggest({"gold", "iron"}) String kind
        ) {
        }
    }

    @RootCommand("reversed")
    public static final class ReversedPayCommand {

        @Execute
        public void payWith(
                VelocityCommandSource source, @Named("target") @Suggest({"Ann", "Bob"}) String target,
                @Named("money") String money, @Named("kind") @Suggest({"gold", "iron"}) String kind
        ) {
        }

        @Execute
        public void pay(
                VelocityCommandSource source, @Named("target") @Suggest({"Ann", "Bob"}) String target, @Named("amount") @Suggest({"10", "100"}) int amount
        ) {
        }

        @Execute
        public void info(VelocityCommandSource source, @Named("page") int page) {
        }
    }

    @RootCommand("staff")
    public static final class StaffCommand {

        @Execute
        public void info(VelocityCommandSource source, @Named("page") int page) {
        }

        @Execute
        @Permission("mail.urgent")
        public void note(VelocityCommandSource source, @Named("about") String about, @Named("text") @Greedy @Suggest("urgent") String text) {
        }
    }

    @RootCommand("town")
    public static final class TownCommand {

        @SubCommand("claim")
        public void claim(
                VelocityCommandSource source, @Named("x") int x, @Named("z") @Default("7") int z,
                @Flag({"reason", "r"}) @Suggest({"war", "peace"}) String reason
        ) {
        }

        @SubCommand("plot")
        public static final class PlotCommand {

            @Execute
            public void show(VelocityCommandSource source, @Named("id") int id) {
            }

            @SubCommand("set")
            public void set(VelocityCommandSource source, @Named("key") @Suggest("pvp") String key, @Named("value") @Suggest({"on", "off"}) String value) {
            }

            @SubCommand("set")
            public void reset(VelocityCommandSource source, @Named("everything") boolean everything) {
            }
        }
    }

    @RootCommand("halt")
    public final class StopCommand {

        @Execute
        public void stop(ConsoleCommandSource console) {
            calls.add("halt");
        }
    }

    @RootCommand("Capital")
    public final class CapitalCommand {

        @SubCommand("go")
        public void go(VelocityCommandSource source) {
            calls.add("go");
        }
    }
}
