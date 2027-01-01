package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import studio.mevera.imperat.BaseBrigadierManager;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.FlagTokenArgumentType;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.bukkit.test.commands.FlagBrigadierCmd;
import studio.mevera.imperat.bukkit.test.commands.FlagCollisionBrigadierCmd;
import studio.mevera.imperat.bukkit.test.commands.FlagNamedLiteralsCmd;
import studio.mevera.imperat.bukkit.test.commands.FlagNodeNamesCmd;
import studio.mevera.imperat.bukkit.test.commands.GreedyAliasBrigadierCmd;
import studio.mevera.imperat.bukkit.test.commands.GreedyWithSwitchBrigadierCmd;
import studio.mevera.imperat.bukkit.test.commands.MessageBrigadierCmd;
import studio.mevera.imperat.bukkit.test.commands.MessageSelectorBrigadierCmd;
import studio.mevera.imperat.bukkit.test.commands.MultiTokenBrigadierCmd;
import studio.mevera.imperat.bukkit.test.commands.MultiTokenFlagCmd;
import studio.mevera.imperat.bukkit.test.commands.MultiTokenSubcommandFlagCmd;
import studio.mevera.imperat.bukkit.test.commands.OptionalGreedyCmd;
import studio.mevera.imperat.bukkit.test.commands.QuadCoord;
import studio.mevera.imperat.bukkit.test.commands.QuadCoordArgumentType;
import studio.mevera.imperat.bukkit.test.commands.RealMessageBrigadierCmd;
import studio.mevera.imperat.bukkit.test.commands.SameNamedOverloadsCmd;
import studio.mevera.imperat.bukkit.test.commands.SwitchAndFlagCmd;
import studio.mevera.imperat.command.arguments.Argument;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Stream;

/** A command has to survive the copies that servers make of its tree: see {@link PaperTreeModel}. */
class BukkitBrigadierTreeCopiesTest {

    private BukkitImperat<BukkitCommandSource> imperat;
    private PlayerMock player;

    @BeforeEach
    void setUp() {
        var server = MockBukkit.mock();
        imperat = MockBukkit.load(TestImperatPlugin.class).getImperat();
        imperat.config().registerArgType(QuadCoord.class, new QuadCoordArgumentType());
        player = server.addPlayer("TestPlayer");
        player.setOp(true);
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    static Stream<Arguments> commandsWithFlags() {
        String amount = "-amount 5|-amount=5";
        return Stream.of(
                Arguments.of("flagtest", new FlagBrigadierCmd(), List.of("-scenario castle|-sc=castle", "-shallow", "-silent", "-anon"),
                        List.of("", "play", "mix bob", "greedyflag some path", "multi hello world")),
                Arguments.of("ff", new FlagCollisionBrigadierCmd(), List.of("-tag x|-t=x", "-sc"), List.of("arena")),
                Arguments.of("literals", new FlagNamedLiteralsCmd(), List.of(amount, "-silent"),
                        List.of("", "apple", "switch bob", "switch_2 bob", "set bob", "flag bob", "item bob")),
                Arguments.of("names", new FlagNodeNamesCmd(), List.of(amount, "-silent"),
                        List.of("", "plain a", "plain a b", "switches bob", "flags bob", "values bob", "all a b c",
                                "optionals a", "optionals a b", "optionals a b 7", "parts 1 2 3 4 home", "either spawn home",
                                "either 1 2 3 4 home", "eitherlast", "eitherlast spawn", "eitherlast 1 2 3 4", "typed 1 kg",
                                "typed true why now", "mixed a", "mixed a 7", "mixed a true why", "split 7", "split true why")),
                Arguments.of("chat", new GreedyAliasBrigadierCmd(), List.of("-scenario castle|-sc=castle"),
                        List.of("send hello world", "s hello")),
                Arguments.of("greedysw", new GreedyWithSwitchBrigadierCmd(), List.of("-shallow"), List.of("migrate alpha beta")),
                Arguments.of("msgtest", new MessageBrigadierCmd(), List.of("-direct"), List.of("message bob hello world")),
                Arguments.of("msgsel", new MessageSelectorBrigadierCmd(), List.of("-direct"), List.of("message TestPlayer hello world")),
                Arguments.of("itsmyconfig", new RealMessageBrigadierCmd(), List.of("-direct"),
                        List.of("", "help", "message TestPlayer hello world", "config a b")),
                Arguments.of("message", new RealMessageBrigadierCmd(), List.of("-direct"), List.of("TestPlayer hello world")),
                Arguments.of("mt", new MultiTokenBrigadierCmd(), List.of("-mode safe|-m=safe"),
                        List.of("1 2 3 4 home", "1 2 3 4 home nether")),
                Arguments.of("same", new SameNamedOverloadsCmd(), List.of("-silent"), List.of("flagged true", "flagged some text")),
                Arguments.of("swflag", new SwitchAndFlagCmd(), List.of(amount, "-silent", "-force"), List.of("apple", "apple steve")),
                Arguments.of("kit", new SubcommandFlagsCmd(), List.of(amount, "-silent"), List.of("give apple", "give apple bob")),
                Arguments.of("toggle", new RootFlagsCmd(), List.of("-delay 5|-delay=5", "-silent"), List.of("lamp")),
                Arguments.of("levels", new LevelsCmd(), List.of(amount, "-silent", "-reason x", "-force"),
                        List.of("", "user", "user bob", "user rank admin", "user rank admin 5")),
                Arguments.of("ban", new OptionalGreedyCmd(), List.of("-days 5|-days=5", "-silent"),
                        List.of("bob", "bob spam", "bob spam and eggs")),
                Arguments.of("spawn", new MultiTokenFlagCmd(), List.of("-at 1 2 3 4", "-to home|-to 1 2 3 4", "-silent"),
                        List.of("zombie", "zombie 5")),
                Arguments.of("area", new MultiTokenSubcommandFlagCmd(), List.of("-corner 1 2 3 4", "-silent"),
                        List.of("", "make", "make a"))
        );
    }

    /** All flags at all positions between the arguments, each flag at most once. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("commandsWithFlags")
    void everyCopyAcceptsWhatTheCommandAccepts(String name, Object command, List<String> flags, List<String> arguments) {
        imperat.registerCommand(command);
        List<String> lines = acceptedLines(name, flags, arguments);

        for (var harness : List.of(new BrigadierHarness(imperat, name), BrigadierHarness.withNativeTypes(imperat, name))) {
            var paper = new PaperTreeModel();
            paper.register(harness.command(), "alias", "other");
            assertEquals(6, paper.labels().size());

            var registered = BrigadierHarness.of(paper.registeredTree());
            var converted = BrigadierHarness.of(paper.convertedTree());
            var client = clientOf(paper.registeredTree(), true);
            var modernClient = clientOf(paper.convertedTree(), true);
            var clientWithoutNamespaces = clientOf(paper.convertedTree(), false);

            for (String line : lines) {
                assertTrue(harness.accepts(player, line), line);
                // A client cannot read '=' in an unquoted string.
                String typed = line.replace('=', '_');
                for (String label : paper.labels()) {
                    String server = label + line.substring(name.length());
                    assertTrue(registered.accepts(player, server), () -> "registered: " + server);
                    assertTrue(converted.accepts(player, server), () -> "converted: " + server);

                    String sent = label + typed.substring(name.length());
                    assertTrue(client.accepts(player, sent), () -> "client: " + sent);
                    assertTrue(modernClient.accepts(player, sent), () -> "client of the converted tree: " + sent);
                    assertEquals(!label.contains(":"), clientWithoutNamespaces.accepts(player, sent), sent);
                }
            }
        }
    }

    /** A client reads every flag as the first node that takes a word. Wherever that leads, the rest of the line has to fit. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("commandsWithFlags")
    void clientExpectsEveryWordOfALine(String name, Object command, List<String> flags, List<String> arguments) {
        imperat.registerCommand(command);
        for (var harness : List.of(new BrigadierHarness(imperat, name), BrigadierHarness.withNativeTypes(imperat, name))) {
            var paper = new PaperTreeModel();
            paper.register(harness.command());
            var client = clientOf(paper.convertedTree(), true);

            for (String line : acceptedLines(name, flags, arguments)) {
                String typed = line.replace('=', '_');
                for (int end = typed.indexOf(' '); end >= 0; end = typed.indexOf(' ', end + 1)) {
                    String start = typed.substring(0, end + 1);
                    assertTrue(client.expectsWordAtEnd(player, start), () -> "'" + start + "' of " + typed);
                }
            }
        }
    }

    /** Legacy Paper runs with Brigadier versions that sort nodes by name, so there {@code <flag>} is copied before {@code <switch>}. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("commandsWithFlags")
    void clientOfLegacyPaperExpectsEveryWordInAnyOrderOfNodes(
            String name,
            Object command,
            List<String> flags,
            List<String> arguments
    ) {
        imperat.registerCommand(command);
        List<String> lines = acceptedLines(name, flags, arguments);

        try (var paper = new LegacyPaperServer(MockBukkit.getMock())) {
            var legacy = paper.imperat("Legacy");
            legacy.config().registerArgType(QuadCoord.class, new QuadCoordArgumentType());
            legacy.registerCommand(command);
            paper.syncCommands();

            for (boolean sortedByName : List.of(false, true)) {
                var sent = new LegacyClient(paper.root(), player, sortedByName).root();
                assertEquals(redirectsIn(paper.root(), true), redirectsIn(sent, true), "redirects, sorted: " + sortedByName);
                var client = BrigadierHarness.of(sent);
                for (String line : lines) {
                    for (int end = line.indexOf(' '); end >= 0; end = line.indexOf(' ', end + 1)) {
                        String start = line.substring(0, end + 1);
                        assertTrue(client.expectsWordAtEnd(player, start), () -> "'" + start + "' of " + line + ", sorted: " + sortedByName);
                    }
                    assertTrue(client.accepts(player, line), () -> line + ", sorted: " + sortedByName);
                }
            }
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("commandsWithFlags")
    void convertedTreeSuggestsTheSame(String name, Object command, List<String> flags, List<String> arguments) {
        imperat.registerCommand(command);
        var harness = new BrigadierHarness(imperat, name);
        var paper = new PaperTreeModel();
        paper.register(harness.command());
        var converted = BrigadierHarness.of(paper.convertedTree());

        for (String line : acceptedLines(name, flags, arguments)) {
            String start = line.contains(" ") ? line.substring(0, line.lastIndexOf(' ') + 1) : line + " ";
            assertEquals(harness.suggest(player, start), converted.suggest(player, start), start);
        }
    }

    private List<String> acceptedLines(String name, List<String> flags, List<String> arguments) {
        List<String> lines = arguments.stream()
                                     .flatMap(positionals -> linesOf(name, positionals, flags).stream())
                                     .filter(line -> !imperat.execute(imperat.wrapSender(player), line).hasFailed())
                                     .toList();
        assertTrue(lines.size() > arguments.size(), "only " + lines);
        return lines;
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("commandsWithFlags")
    void keepsWorkingWhenCommandsComeAndGo(String name, Object command, List<String> flags, List<String> arguments) {
        imperat.registerCommand(command);
        List<String> lines = acceptedLines(name, flags, arguments).stream().filter(accepted -> !accepted.contains("=")).toList();
        String line = lines.get(lines.size() - 1);
        List<String> labels = List.of(name, "plugin:" + name, "alias", "plugin:alias");

        var paper = new PaperTreeModel();
        paper.register(new BrigadierHarness(imperat, name).command(), "alias");
        requireAccepted(paper, labels, line);
        // Registering it again replaces the first tree label by label, aliases excepted.
        paper.register(new BrigadierHarness(imperat, name).command(), "alias");
        requireAccepted(paper, labels, line);

        labels.forEach(paper::unregister);
        assertTrue(paper.labels().isEmpty());
        imperat.registerCommand(new OtherCmd());
        paper.register(new BrigadierHarness(imperat, "other").command());
        paper.register(new BrigadierHarness(imperat, name).command(), "alias");
        requireAccepted(paper, labels, line);
        requireAccepted(paper, List.of("other", "plugin:other"), "other -delay 5 lamp -silent");
    }

    private void requireAccepted(PaperTreeModel paper, List<String> labels, String line) {
        requireLinkedRedirects(paper.convertedTree());
        for (String label : labels) {
            String typed = label + line.substring(line.indexOf(' '));
            assertTrue(BrigadierHarness.of(paper.convertedTree()).accepts(player, typed), typed);
            assertTrue(clientOf(paper.convertedTree(), true).accepts(player, typed), typed);
        }
    }

    /** A client of {@code tree} after checks that hold for every tree that is sent. */
    private BrigadierHarness clientOf(RootCommandNode<PlayerMock> tree, boolean namespaced) {
        requireLinkedRedirects(tree);
        var sent = PaperTreeModel.sentTo(player, tree, namespaced);
        requireLinkedRedirects(sent);
        // The packet and the player's copy look nodes up by equality, which does not include the redirect.
        // This only covers our own types: whether the string types that Minecraft 26.4 sends instead are equal is not modelled.
        Map<CommandNode<PlayerMock>, CommandNode<PlayerMock>> known = new HashMap<>();
        forEachPath(sent, node -> {
            var equalNode = known.computeIfAbsent(node, first -> first);
            assertEquals(equalNode.getRedirect(), node.getRedirect(), node.getName());
        });
        // A redirect that lost its target would arrive as a literal.
        assertEquals(redirectsIn(tree, namespaced), redirectsIn(sent, namespaced));
        return BrigadierHarness.of(sent);
    }

    private static void requireLinkedRedirects(CommandNode<PlayerMock> tree) {
        forEachPath(tree, node -> assertFalse(node.getRedirect() != null && node.getRedirect().getChildren().isEmpty(), node.getName()));
    }

    private static int redirectsIn(RootCommandNode<PlayerMock> tree, boolean namespaced) {
        var count = new int[1];
        tree.getChildren().stream()
                .filter(label -> namespaced || !label.getName().contains(":"))
                .forEach(label -> forEachPath(label, node -> count[0] += node.getRedirect() == null ? 0 : 1));
        return count[0];
    }

    private static void forEachPath(CommandNode<PlayerMock> node, Consumer<CommandNode<PlayerMock>> action) {
        for (CommandNode<PlayerMock> child : node.getChildren()) {
            action.accept(child);
            forEachPath(child, action);
        }
    }

    /**
     * What counts for the server and for the packet is the number of paths, not of nodes: a node with several parents is
     * copied for each of them.
     */
    @ParameterizedTest
    @CsvSource({
            "toggle, 26",
            "kit,    57",
            "swflag, 101",
            "three,  206",
            "four,   1382",
            "levels, 1301",
            "ban,    14",
            "spawn,  196",
    })
    void staysSmall(String name, int mostPaths) {
        imperat.registerCommands(new SwitchAndFlagCmd(), new RootFlagsCmd(), new SubcommandFlagsCmd());
        imperat.registerCommands(new ThreeCmd(), new FourCmd(), new LevelsCmd(), new OptionalGreedyCmd(), new MultiTokenFlagCmd());
        var paths = new int[1];
        forEachPath(new BrigadierHarness(imperat, name).command(), node -> paths[0]++);

        assertTrue(paths[0] <= mostPaths, name + " has " + paths[0] + " paths");
    }

    /** Core refuses these lines. The tree lets them pass, so that the player learns the reason. */
    @ParameterizedTest
    @ValueSource(strings = {
            "toggle lamp -delay 5 -silent -silent",
            "toggle lamp -silent -delay 5 -delay 6",
            "toggle -silent -delay 5 lamp -unknown",
            "toggle lamp -silent -delay 5 -unknown value",
            "toggle -silent -silent -silent -delay 5 -delay 6 lamp -unknown value and more",
    })
    void leavesSurplusFlagsToImperat(String line) {
        imperat.registerCommand(new RootFlagsCmd());

        assertTrue(imperat.execute(imperat.wrapSender(player), line).hasFailed(), line);
        assertTrue(new BrigadierHarness(imperat, "toggle").accepts(player, line), line);
    }

    /** Core does not notice every repeated flag. */
    @ParameterizedTest
    @ValueSource(strings = {
            "three -silent x y z -silent",
            "three x -silent y -silent -amount 5 z -force",
    })
    void keepsLinesWithARepeatedSwitchThatTheCommandAccepts(String line) {
        imperat.registerCommand(new ThreeCmd());
        assertFalse(imperat.execute(imperat.wrapSender(player), line).hasFailed(), line);

        var paper = new PaperTreeModel();
        var tree = new BrigadierHarness(imperat, "three");
        paper.register(tree.command());

        assertTrue(tree.accepts(player, line), line);
        assertTrue(BrigadierHarness.of(paper.convertedTree()).accepts(player, line), line);
        assertTrue(clientOf(paper.convertedTree(), true).accepts(player, line), line);
    }

    @Test
    void offersOnlyTheFlagsThatAreLeft() {
        imperat.registerCommand(new RootFlagsCmd());
        var tree = new BrigadierHarness(imperat, "toggle");

        assertEquals(List.of("name", "switch", "flag"), tree.hintsAfter(player, "toggle"));
        assertEquals(List.of("name", "switch", "flag"), tree.hintsAfter(player, "toggle -silent"));
        assertEquals(List.of("switch", "flag"), tree.hintsAfter(player, "toggle -silent lamp"));
        assertEquals(List.of("flag"), tree.hintsAfter(player, "toggle -silent lamp -delay=5"));
    }

    @Test
    void buildsArgumentsWithoutFlagsWhenThePlatformHasNoTypeForThem() {
        imperat.registerCommand(new LevelsCmd());
        var withoutFlags = new BaseBrigadierManager<>(imperat) {

            @Override
            public BukkitCommandSource wrapCommandSource(Object source) {
                return imperat.wrapSender(source);
            }

            @Override
            public ArgumentType<?> getArgumentType(Argument<BukkitCommandSource> parameter) {
                return getStringArgType(parameter);
            }

            @Override
            protected ArgumentType<?> flagTokenArgumentType(Predicate<String> accepted) {
                return null;
            }
        };
        var tree = new BrigadierHarness(withoutFlags, imperat, "levels");

        assertTrue(tree.accepts(player, "levels user rank admin 5"));
        assertEquals(List.of("days"), tree.hintsAfter(player, "levels user rank admin"));
    }

    /** Every way to type {@code positionals} with some of {@code flags} between them. Alternatives are separated by '|'. */
    static List<String> linesOf(String label, String positionals, List<String> flags) {
        List<List<String>> lines = new ArrayList<>();
        lines.add(positionals.isEmpty() ? List.of() : List.of(positionals.split(" ")));
        for (String flag : flags) {
            for (List<String> line : List.copyOf(lines)) {
                for (String form : flag.split("\\|")) {
                    for (int i = 0; i <= line.size(); i++) {
                        List<String> longer = new ArrayList<>(line);
                        longer.add(i, form);
                        lines.add(longer);
                    }
                }
            }
        }
        return lines.stream().map(line -> (label + " " + String.join(" ", line)).trim()).toList();
    }

    /** The trees that Imperat used to build, to know that the model shows what a server did with them. */
    @Nested
    class Model {

        @Test
        void refusesARedirectToAnAncestorOutsideTheLabel() {
            LiteralCommandNode<PlayerMock> root = LiteralArgumentBuilder.<PlayerMock>literal("toggle").build();
            root.addChild(argument("name").build());
            root.addChild(flag("flag", "-delay").then(argument("flag_value").redirect(root)).build());

            // The first label is the namespaced one, and the root literal of the command is not below it.
            var paper = new PaperTreeModel();
            var refusal = assertThrows(UnsupportedOperationException.class, () -> paper.register(root));
            assertEquals("Double redirect or hidden subtree detected", refusal.getMessage());
        }

        @Test
        void losesWhatFollowsARedirectToAnAncestorWithSeveralParents() {
            var item = argument("item").build();
            var flagValue = argument("flag_value").redirect(item).build();
            item.addChild(argument("receiver").build());
            item.addChild(flag("flag", "-amount").then(flagValue).build());
            LiteralCommandNode<PlayerMock> root = LiteralArgumentBuilder.<PlayerMock>literal("give").build();
            root.addChild(item);
            var toggle = flag("switch", "-silent").build();
            toggle.addChild(item);
            root.addChild(toggle);

            var paper = new PaperTreeModel();
            paper.register(root);

            String line = "give apple -amount 5 bob";
            assertTrue(BrigadierHarness.of(paper.registeredTree()).accepts(player, line));
            assertFalse(BrigadierHarness.of(paper.convertedTree()).accepts(player, line));
            assertTrue(BrigadierHarness.of(paper.convertedTree()).accepts(player, "give apple -amount 5"));
        }

        private RequiredArgumentBuilder<PlayerMock, String> argument(String name) {
            return RequiredArgumentBuilder.<PlayerMock, String>argument(name, StringArgumentType.string())
                           .executes(context -> 1);
        }

        private RequiredArgumentBuilder<PlayerMock, String> flag(String name, String token) {
            return RequiredArgumentBuilder.<PlayerMock, String>argument(name, new FlagTokenArgumentType(token::equals))
                           .executes(context -> 1);
        }
    }

    /** Value flag, switch and argument on the root itself. */
    @RootCommand("toggle")
    public static final class RootFlagsCmd {

        @Execute
        public void toggle(
                BukkitCommandSource source,
                @Named("name") String name,
                @Flag("delay") Integer delay,
                @Switch("silent") boolean silent
        ) {
        }
    }

    /** The root takes no flags, so nothing leads back to it. */
    @RootCommand("kit")
    public static final class SubcommandFlagsCmd {

        @SubCommand("give")
        public void give(
                BukkitCommandSource source,
                @Named("item") String item,
                @Optional @Named("receiver") String receiver,
                @Flag("amount") Integer amount,
                @Switch("silent") boolean silent
        ) {
        }
    }

    @RootCommand("other")
    public static final class OtherCmd {

        @Execute
        public void toggle(
                BukkitCommandSource source,
                @Named("name") String name,
                @Flag("delay") Integer delay,
                @Switch("silent") boolean silent
        ) {
        }
    }

    @RootCommand("three")
    public static final class ThreeCmd {

        @Execute
        public void three(
                BukkitCommandSource source,
                @Named("a") String a,
                @Named("b") String b,
                @Named("c") String c,
                @Flag("amount") Integer amount,
                @Switch("silent") boolean silent,
                @Switch("force") boolean force
        ) {
        }
    }

    @RootCommand("four")
    public static final class FourCmd {

        @Execute
        public void four(
                BukkitCommandSource source,
                @Named("a") String a,
                @Named("b") String b,
                @Optional @Named("c") Integer c,
                @Optional @Named("d") String d,
                @Flag("amount") Integer amount,
                @Flag("reason") String reason,
                @Switch("silent") boolean silent,
                @Switch("force") boolean force,
                @Switch("all") boolean all
        ) {
        }
    }

    /** Flags on every level: some are known to all of them, some to one only. */
    @RootCommand("levels")
    public static final class LevelsCmd {

        @Execute
        public void root(BukkitCommandSource source, @Flag("amount") Integer amount, @Switch("silent") boolean silent) {
        }

        @SubCommand("user")
        public static final class User {

            @Execute
            public void user(
                    BukkitCommandSource source,
                    @Optional @Named("name") String name,
                    @Flag("reason") String reason,
                    @Switch("silent") boolean silent
            ) {
            }

            @SubCommand("rank")
            public void rank(
                    BukkitCommandSource source,
                    @Named("rank") String rank,
                    @Optional @Named("days") Integer days,
                    @Flag("reason") String reason,
                    @Switch("silent") boolean silent,
                    @Switch("force") boolean force
            ) {
            }
        }
    }
}
