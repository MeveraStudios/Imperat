package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.backend.modern.ModernPaperBrigadierManager;
import studio.mevera.imperat.bukkit.test.commands.OptionalGreedyCmd;

import java.util.List;

/**
 * A Paper client cannot handle flag nodes beside a node that takes the rest of the line. Beside an optional greedy
 * argument its node takes the flags instead, and completes them.
 */
class BukkitBrigadierOptionalGreedyFlagsTest {

    /** The text is the last of several optional arguments. */
    @RootCommand("mail")
    public static final class MailCommand {

        @Execute
        public void mail(
                BukkitCommandSource source,
                @Named("to") String to,
                @Optional @Named("copies") Integer copies,
                @Optional @Named("text") @Greedy String text,
                @Flag("days") @Suggest({"5", "50"}) Integer days,
                @Switch("silent") boolean silent
        ) {
        }
    }

    /** The text stands beside another overload and a subcommand. */
    @RootCommand("note")
    public static final class NoteCommand {

        @Execute
        public void text(
                BukkitCommandSource source,
                @Optional @Named("text") @Greedy @Suggest({"hello you", "bye"}) String text,
                @Flag("days") @Suggest({"5", "50"}) Integer days,
                @Switch("silent") boolean silent
        ) {
        }

        @Execute
        public void range(
                BukkitCommandSource source,
                @Named("from") @Suggest({"1", "11"}) Integer from,
                @Named("until") @Suggest({"2", "22"}) Integer until
        ) {
        }

        @SubCommand("help")
        public void help(BukkitCommandSource source, @Named("page") @Suggest("7") Integer page, @Switch("full") boolean full) {
        }
    }

    /** Only one of the overloads has the text, and only the other one has flags. One node stands for both places. */
    @RootCommand("joined")
    public static final class JoinedCommand {

        @Execute
        public void text(BukkitCommandSource source, @Named("where") String where, @Optional @Named("text") @Greedy String text) {
        }

        @Execute
        public void flags(
                BukkitCommandSource source,
                @Named("where") GameMode where,
                @Flag("days") @Suggest({"5", "50"}) Integer days,
                @Switch("silent") boolean silent
        ) {
        }
    }

    /** Not everyone may give a reason. */
    @RootCommand("kick")
    public static final class KickCommand {

        @Execute
        public void kick(
                BukkitCommandSource source,
                @Named("player") String player,
                @Optional @Named("reason") @Greedy @Permission("kick.reason") String reason,
                @Switch("silent") boolean silent
        ) {
            source.reply("player=" + player + " reason=" + reason + " silent=" + silent);
        }
    }

    /** The permission covers the text and its flags alike. */
    @RootCommand("staff")
    public static final class StaffCommand {

        @Execute
        @Permission("staff.chat")
        public void chat(
                BukkitCommandSource source,
                @Optional @Named("text") @Greedy String text,
                @Switch("silent") boolean silent
        ) {
        }
    }

    /** A location takes the rest of the line, but it is typed as one word, and its node takes no more than that. */
    @RootCommand("home")
    public static final class HomeCommand {

        @Execute
        public void home(BukkitCommandSource source, @Optional @Named("where") Location where, @Switch("silent") boolean silent) {
        }
    }

    private TestImperatPlugin plugin;
    private BukkitImperat<BukkitCommandSource> imperat;
    private PlayerMock player;

    @BeforeEach
    void setUp() {
        var server = MockBukkit.mock();
        plugin = MockBukkit.load(TestImperatPlugin.class);
        imperat = plugin.getImperat();
        imperat.registerCommands(new OptionalGreedyCmd(), new MailCommand(), new NoteCommand(), new KickCommand(), new StaffCommand(), new JoinedCommand(), new HomeCommand());
        player = server.addPlayer("Steve");
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    /** The command with every backend's kind of argument types. */
    private List<BrigadierHarness> everyKindOf(String line) {
        String command = line.split(" ")[0];
        return List.of(
                new BrigadierHarness(imperat, command),
                BrigadierHarness.withNativeTypes(imperat, command),
                new BrigadierHarness(new ModernPaperBrigadierManager<>(imperat), imperat, command)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {"ban", "mail", "note", "staff", "joined"})
    void noFlagNodesBesideTheText(String command) {
        for (var harness : everyKindOf(command)) {
            assertTrue(greedyParents(harness.command()) > 0, "no text");
        }
    }

    /** Checks all nodes, and counts those that lead to a text. */
    private int greedyParents(CommandNode<PlayerMock> node) {
        int count = 0;
        List<CommandNode<PlayerMock>> children = List.copyOf(node.getChildren());
        if (!node.getName().startsWith("flag") && children.stream().anyMatch(BukkitBrigadierOptionalGreedyFlagsTest::isGreedy)) {
            count++;
            children.forEach(child -> assertFalse(child.getName().matches("(flag|switch).*"), () -> child.getName() + " behind " + node.getName()));
        }
        if (isGreedy(node)) {
            assertEquals(List.of(), children.stream().map(CommandNode::getName).filter(name -> name.matches("(flag|switch).*")).toList());
        }
        for (CommandNode<PlayerMock> child : children) {
            count += greedyParents(child);
        }
        return count;
    }

    private static boolean isGreedy(CommandNode<PlayerMock> node) {
        return node instanceof ArgumentCommandNode<PlayerMock, ?> argument
                       && argument.getType() instanceof StringArgumentType string
                       && string.getType() == StringArgumentType.StringType.GREEDY_PHRASE;
    }

    @Test
    void flagsInEarlierPositionsKeepTheirNodes() {
        for (var harness : everyKindOf("mail")) {
            assertEquals(List.of("to", "switch", "flag"), harness.hintsAfter(player, "mail"));
            assertEquals(List.of("copies", "switch", "flag"), harness.hintsAfter(player, "mail bob"));
            assertEquals(List.of("text"), harness.hintsAfter(player, "mail bob 5"));
            assertEquals(List.of("text"), harness.hintsAfter(player, "mail -silent bob 5"));
            assertEquals("switch", harness.nodeConsuming(player, "mail bob -silent", "-silent"));
            assertEquals("flag_value", harness.nodeConsuming(player, "mail bob -days 7 3 hi", "7"));
        }
        assertEquals(List.of("player", "switch", "flag"), new BrigadierHarness(imperat, "ban").hintsAfter(player, "ban"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "ban bob                               | reason=null days=null silent=false",
            "ban bob -silent                       | reason=null days=null silent=true",
            "ban bob -days 5                       | reason=null days=5 silent=false",
            "ban bob -days=5 -silent               | reason=null days=5 silent=true",
            "ban bob spam and eggs                 | reason=spam and eggs days=null silent=false",
            "ban bob -silent spam and eggs         | reason=spam and eggs days=null silent=true",
            "ban bob -silent -days 5 spam and eggs | reason=spam and eggs days=5 silent=true",
            "ban -silent bob -days 5 spam          | reason=spam days=5 silent=true",
            "ban -days 5 -silent bob               | reason=null days=5 silent=true"
    })
    void flagsAreStillExecuted(String line, String expected) {
        for (var harness : everyKindOf(line)) {
            assertTrue(harness.accepts(player, line));
            assertTrue(harness.asClient().accepts(player, line.replace('=', '_')));
            harness.run(player, line);
            assertEquals("player=bob " + expected, player.nextMessage());
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "'ban bob '                  | -days,-silent,hacking,spam and eggs",
            "'ban bob -'                 | -days,-silent",
            "'ban bob -s'                | -silent",
            "'ban bob h'                 | hacking",
            "'ban bob spam and'          | spam and eggs",
            "'ban bob -silent '          | -days,hacking,spam and eggs",
            "'ban bob -silent -'         | -days",
            "'ban bob -silent h'         | hacking",
            "'ban bob -silent spam a'    | spam and eggs",
            "'ban bob -silent hacking '  |",
            "'ban bob -silent hacking -' |",
            "'ban bob -days '            | 5,50",
            "'ban bob -days 5'           | 50",
            "'ban bob -days 5 '          | -silent,hacking,spam and eggs",
            "'ban bob -days 5 spam a'    | spam and eggs",
            "'ban bob -silent -days '    | 5,50",
            "'ban bob -days='            | -days=5,-days=50",
            "'ban bob -silent -days=5'   | -days=50",
            "'ban bob -days=5 '          | -silent,hacking,spam and eggs",
            "'ban -silent bob '          | -days,hacking,spam and eggs",
            "'note '                     | -days,-silent,1,11,bye,hello you,help",
            "'note -silent '             | -days,1,11,bye,hello you,help",
            "'note -silent 1'            | 11",
            "'note -silent he'           | hello you,help",
            "'note -silent hello y'      | hello you",
            "'note -days '               | 5,50"
    })
    void theTextCompletesFlagsAndTheirValues(String line, String expected) {
        List<String> suggestions = expected == null ? List.of() : List.of(expected.split(","));
        for (var harness : everyKindOf(line)) {
            assertEquals(suggestions, harness.suggest(player, line), line);
        }
    }

    @Test
    void theTextAlsoTakesTheFlagsOfAnotherOverload() {
        var harness = new BrigadierHarness(imperat, "joined");

        assertEquals(List.of("text"), harness.hintsAfter(player, "joined survival"));
        assertTrue(harness.accepts(player, "joined survival -silent -days 5"));
        assertEquals(List.of("-days", "-silent"), harness.suggest(player, "joined survival -"));
        assertEquals(List.of("5", "50"), harness.suggest(player, "joined survival -days "));
    }

    @Test
    void aNodeThatTakesOneWordLeavesTheFlagsToTheirNodes() {
        for (var harness : everyKindOf("home")) {
            assertEquals(List.of("where", "switch", "flag"), harness.hintsAfter(player, "home"));
            assertTrue(harness.accepts(player, "home -silent"));
            assertTrue(harness.accepts(player, "home world;1;2;3 -silent"));
        }
    }

    @Test
    void executeRunDoesNotMatter() {
        for (var harness : everyKindOf("ban")) {
            harness.withExecute();
            assertEquals(List.of("-days", "-silent", "hacking", "spam and eggs"), harness.suggest(player, "execute run ban bob "));
            assertEquals(List.of("hacking"), harness.suggest(player, "execute run ban bob -silent h"));
            assertEquals(List.of("5", "50"), harness.suggest(player, "execute as Alex run ban bob -days "));
            harness.run(player, "execute as Alex run ban bob -silent spam and eggs");
            assertEquals("player=bob reason=spam and eggs days=null silent=true", player.nextMessage());
        }
    }

    @Test
    void completionsReplaceOnlyTheirOwnWord() {
        var harness = new BrigadierHarness(imperat, "ban");

        assertEquals(List.of("ban bob -silent hacking"), harness.linesAfterSuggestion(player, "ban bob -silent h"));
        assertEquals(List.of("ban bob -silent spam and eggs"), harness.linesAfterSuggestion(player, "ban bob -silent spam a"));
        assertEquals(List.of("ban bob -silent -days 50"), harness.linesAfterSuggestion(player, "ban bob -silent -days 5"));
    }

    /** The text has no node for this player, so the flags need theirs: Paper refuses a line that fits no node. */
    @Test
    void whoeverMayNotUseTheTextKeepsTheFlagNodes() {
        for (var harness : everyKindOf("kick")) {
            assertEquals(List.of("switch", "flag"), usableAfterPlayer(harness));
            assertTrue(harness.accepts(player, "kick bob -silent"));
            assertFalse(harness.accepts(player, "kick bob spam"));
            harness.run(player, "kick bob -silent");
            assertEquals("player=bob reason=null silent=true", player.nextMessage());

            var permission = player.addAttachment(plugin, "kick.reason", true);
            assertEquals(List.of("reason"), usableAfterPlayer(harness));
            harness.run(player, "kick bob -silent spam and eggs");
            assertEquals("player=bob reason=spam and eggs silent=true", player.nextMessage());
            player.removeAttachment(permission);
        }
    }

    private List<String> usableAfterPlayer(BrigadierHarness harness) {
        return harness.command().getChild("player").getChildren().stream()
                       .filter(node -> node.canUse(player))
                       .map(CommandNode::getName)
                       .toList();
    }
}
