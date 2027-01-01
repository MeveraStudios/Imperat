package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.brigadier.tree.CommandNode;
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
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.backend.modern.ModernPaperBrigadierManager;
import studio.mevera.imperat.bukkit.test.commands.MultiTokenFlagCmd;
import studio.mevera.imperat.bukkit.test.commands.MultiTokenSubcommandFlagCmd;
import studio.mevera.imperat.bukkit.test.commands.QuadCoord;
import studio.mevera.imperat.bukkit.test.commands.QuadCoordArgumentType;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** A flag whose value has several tokens gets one node for each of them, as an argument does. */
class BukkitBrigadierMultiTokenFlagTest {

    /** Its arguments have the names that the nodes of the flags would like to have. */
    @RootCommand("names")
    public static final class NamesCommand {

        @Execute
        public void names(
                BukkitCommandSource source,
                @Named("flag") String flag,
                @Named("flag_2") String second,
                @Named("flag_value_part2") String part,
                @Flag("at") QuadCoord at
        ) {
            source.reply(flag + " " + second + " " + part + " " + at);
        }
    }

    @RootCommand("secret")
    public static final class SecretCommand {

        @Execute
        public void secret(
                BukkitCommandSource source,
                @Named("name") String name,
                @Flag("at") @Permission("secret.at") QuadCoord at
        ) {
        }
    }

    private static final String AT = "QuadCoord[x=1.0, y=2.0, z=3.0, w=4.0]";

    private TestImperatPlugin plugin;
    private BukkitImperat<BukkitCommandSource> imperat;
    private PlayerMock player;

    @BeforeEach
    void setUp() {
        var server = MockBukkit.mock();
        plugin = MockBukkit.load(TestImperatPlugin.class);
        imperat = plugin.getImperat();
        imperat.config().registerArgType(QuadCoord.class, new QuadCoordArgumentType());
        imperat.registerCommands(new MultiTokenFlagCmd(), new MultiTokenSubcommandFlagCmd(), new NamesCommand(), new SecretCommand());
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
    @CsvSource(delimiter = '|', value = {
            "spawn zombie -at 1 2 3 4                | mob=zombie amount=null at=" + AT + " to=null silent=false",
            "spawn -at 1 2 3 4 zombie                | mob=zombie amount=null at=" + AT + " to=null silent=false",
            "spawn -at 1 2 3 4 zombie 5 -silent      | mob=zombie amount=5 at=" + AT + " to=null silent=true",
            "spawn zombie -at 1 2 3 4 5              | mob=zombie amount=5 at=" + AT + " to=null silent=false",
            "spawn zombie -silent -at 1 2 3 4 5      | mob=zombie amount=5 at=" + AT + " to=null silent=true",
            "area make spawn -corner 1 2 3 4         | name=spawn corner=" + AT + " silent=false",
            "area make -corner 1 2 3 4 spawn         | name=spawn corner=" + AT + " silent=false",
            "area -corner 1 2 3 4 make spawn         | name=spawn corner=" + AT + " silent=false",
            "area -silent -corner 1 2 3 4 make       | name=null corner=" + AT + " silent=true",
            "names -at 1 2 3 4 a b c                 | a b c " + AT,
            "names a -at 1 2 3 4 b c                 | a b c " + AT,
            "names a b c -at 1 2 3 4                 | a b c " + AT
    })
    void everyTokenOfTheValueHasANode(String line, String expected) {
        for (var harness : everyKindOf(line)) {
            assertTrue(harness.accepts(player, line), line);
            assertTrue(harness.asClient().accepts(player, line), () -> "client: " + line);
            harness.run(player, line);
            assertEquals(expected, player.nextMessage());
        }
    }

    /** The value of {@code -to} has one token or four. */
    @ParameterizedTest
    @ValueSource(strings = {
            "spawn zombie -to home", "spawn zombie -to 1 2 3 4", "spawn -to home zombie", "spawn -to 1 2 3 4 zombie",
            "spawn zombie -to home 5", "spawn zombie -to 1 2 3 4 5", "spawn -at 1 2 3 4 -to 1 2 3 4 zombie 5 -silent",
            "spawn -to home -at 1 2 3 4 zombie 5", "spawn zombie -to home -silent"
    })
    void acceptsEveryTokenCount(String line) {
        assertFalse(imperat.execute(imperat.wrapSender(player), line).hasFailed(), line);
        for (var harness : everyKindOf(line)) {
            assertTrue(harness.accepts(player, line), line);
            assertTrue(harness.asClient().accepts(player, line), () -> "client: " + line);
        }
    }

    /** Core explains what is wrong with these, so the tree has to let them pass. */
    @ParameterizedTest
    @ValueSource(strings = {"spawn zombie -at", "spawn zombie -at 1", "spawn zombie -at 1 2", "spawn zombie -at 1 2 3", "spawn zombie -at a b c d"})
    void leavesAnIncompleteValueToImperat(String line) {
        assertTrue(imperat.execute(imperat.wrapSender(player), line).hasFailed(), line);
        for (var harness : everyKindOf(line)) {
            assertTrue(harness.accepts(player, line), line);
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "'spawn zombie -at '              | 10,~",
            "'spawn zombie -at 1'             | 10",
            "'spawn zombie -at 1 '            | 10,~",
            "'spawn zombie -at 1 2 '          | 10,~",
            "'spawn zombie -at 1 2 3 1'       | 10",
            "'spawn zombie -at 1 2 3 4 '      | -silent,-to,5,64",
            "'spawn -at 1 2 3 4 '             | -silent,-to,pig,zombie",
            "'spawn -at 1 2 3 4 p'            | pig",
            "'spawn -silent -at 1 2 '         | 10,~",
            "'spawn zombie -to '              | 20,home",
            "'spawn zombie -to home '         | -at,-silent,5,64",
            "'spawn zombie -to 1 2 '          | -at,-silent,20,home",
            "'spawn zombie -to 1 2 3 '        | -at,-silent,20,home",
            "'spawn zombie -to 1 2 3 4 '      | -at,-silent,5,64"
    })
    void everyTokenIsCompleted(String line, String expected) {
        for (var harness : everyKindOf(line)) {
            assertEquals(List.of(expected.split(",")), harness.suggest(player, line), line);
        }
    }

    /** Behind {@code 1} the value may be complete, or go on. */
    @Test
    void completesWhatFollowsEveryTokenCount() {
        for (var harness : everyKindOf("spawn")) {
            assertEquals(Set.of("-at", "-silent", "5", "64", "20", "home"), new HashSet<>(harness.suggest(player, "spawn zombie -to 1 ")));
        }
    }

    @Test
    void namesItsNodesLikeThoseOfAnArgument() {
        var root = new BrigadierHarness(imperat, "names").command();
        assertEquals(List.of("flag", "switch", "flag_2", "flag_3"), root.getChildren().stream().map(CommandNode::getName).toList());

        CommandNode<PlayerMock> node = root.getChild("flag_3");
        for (String name : List.of("flag_value", "flag_value_part2", "flag_value_part3", "flag_value_part4")) {
            assertEquals(List.of(name), node.getChildren().stream().map(CommandNode::getName).toList());
            node = node.getChild(name);
        }
        assertSame(root.getChild("switch"), node.getRedirect());
    }

    /** A flag with one token per value adds no nodes, and one with several adds one node per token. */
    @Test
    void addsNothingElse() {
        assertEquals(List.of("name", "switch", "flag", "flag_2"), new BrigadierHarness(imperat, "area").hintsAfter(player, "area make"));
        assertEquals(List.of("mob", "switch", "flag", "flag_2"), new BrigadierHarness(imperat, "spawn").hintsAfter(player, "spawn"));
    }

    @Test
    void hidesTheWholeValueWithItsFlag() {
        var harness = new BrigadierHarness(imperat, "secret");
        CommandNode<PlayerMock> node = harness.command().getChild("flag_2");

        assertFalse(harness.accepts(player, "secret bob -at 1 2 3 4"));
        for (var part = node; part != null; part = part.getChildren().isEmpty() ? null : part.getChildren().iterator().next()) {
            assertFalse(part.canUse(player), part.getName());
        }
        player.addAttachment(plugin, "secret.at", true);
        assertTrue(harness.accepts(player, "secret bob -at 1 2 3 4"));
    }
}
