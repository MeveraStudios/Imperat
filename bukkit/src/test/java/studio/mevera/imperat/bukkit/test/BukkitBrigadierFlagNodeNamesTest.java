package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
import studio.mevera.imperat.bukkit.test.commands.FlagNamedLiteralsCmd;
import studio.mevera.imperat.bukkit.test.commands.FlagNodeNamesCmd;
import studio.mevera.imperat.bukkit.test.commands.QuadCoord;
import studio.mevera.imperat.bukkit.test.commands.QuadCoordArgumentType;

import java.util.List;

/** Arguments, subcommands and format parts may be named like the nodes that flags are built from. */
class BukkitBrigadierFlagNodeNamesTest {

    private BukkitImperat<BukkitCommandSource> imperat;
    private PlayerMock player;

    @BeforeEach
    void setUp() {
        var server = MockBukkit.mock();
        imperat = MockBukkit.load(TestImperatPlugin.class).getImperat();
        imperat.config().registerArgType(QuadCoord.class, new QuadCoordArgumentType());
        imperat.registerCommand(new FlagNodeNamesCmd());
        imperat.registerCommand(new FlagNamedLiteralsCmd());
        player = server.addPlayer("TestPlayer");
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "names switches bob",
            "names switches bob -amount 5",
            "names switches -amount 5 bob",
            "names switches -silent bob",
            "names switches -silent -amount 5 bob",
            "names switches -amount 5 -silent bob",
            "names flags bob",
            "names flags bob -silent",
            "names flags -amount 5 bob",
            "names flags -silent -amount 5 bob",
            "names flags -amount=5 bob -silent",
            "names values -amount 5 bob",
            "names values bob -silent -amount 5",
            "names all a b c",
            "names all -silent a -amount 5 b c",
            "names all a b -silent -amount 5 c",
            "names all a b c -amount 5 -silent",
            "names optionals apple",
            "names optionals apple a 7 -silent -amount 5",
            "names optionals apple -silent a -amount 5 7",
            "names optionals -amount 5 apple a -silent 7",
            "names parts 1 2 3 4 home",
            "names parts -silent 1 2 3 4 -amount 5 home",
            "names parts 1 2 3 4 home -amount 5 -silent",
            "names either spawn -silent -amount 5 home",
            "names either 1 2 3 4 -amount 5 home -silent",
            "names either -amount 5 1 2 3 4 home",
            "names eitherlast spawn -silent -amount 5",
            "names eitherlast 1 2 3 4 -amount 5 -silent",
            "names eitherlast -silent -amount 5 spawn",
            "names typed 1 -amount 5 kg",
            "names typed 1 -silent -amount 5 kg",
            "names typed true -amount 5 why now",
            "names typed true why -silent -amount 5 now",
            "names typed -silent true why now -amount 5",
            "names mixed apple -silent -amount 5",
            "names mixed apple 7 -silent -amount 5",
            "names mixed apple -amount 5 7",
            "names mixed apple -silent true -amount 5 why",
            "names mixed apple true why -amount 5 -silent",
            "names split 7 -amount 5",
            "names split -amount 5 7",
            "names split true why -silent",
            "names split true -silent why",
            "literals apple -silent -amount 5",
            "literals -silent -amount 5 apple",
            "literals switch bob",
            "literals switch -amount 5 bob -silent",
            "literals switch_2 -silent bob -amount 5",
            "literals flag -silent -amount 5 bob",
            "literals set bob -amount 5",
            "literals item -silent bob -amount 5",
    })
    void acceptsWhatTheCommandAccepts(String line) {
        assertFalse(imperat.execute(imperat.wrapSender(player), line).hasFailed(), line);

        var tree = treeOf(line);
        assertTrue(tree.accepts(player, line), line);
        // A client cannot read '=' in an unquoted string, whatever the nodes are called.
        assertTrue(tree.asClient().accepts(player, line.replace('=', '_')), line);

        assertTrue(BrigadierHarness.withNativeTypes(imperat, labelOf(line)).accepts(player, line), line);
    }

    @ParameterizedTest
    @CsvSource({
            "names,                         flag,   flag_value,   switch",
            "names plain,                   flag,   flag_value,   switch",
            "names plain apple,             flag,   flag_value,   switch",
            "names switches,                flag,   flag_value,   switch_2",
            "names switches bob,            flag,   flag_value,   switch",
            "names flags,                   flag_2, flag_value,   switch",
            "names flags bob,               flag,   flag_value,   switch",
            "names values,                  flag,   flag_value,   switch",
            "names all,                     flag,   flag_value,   switch_2",
            "names all a,                   flag_2, flag_value,   switch",
            "names all a b,                 flag,   flag_value,   switch",
            "names all a b c,               flag,   flag_value,   switch",
            "names optionals,               flag,   flag_value,   switch",
            "names optionals apple,         flag,   flag_value,   switch_2",
            "names optionals apple a,       flag_2, flag_value,   switch",
            "names optionals apple a 7,     flag,   flag_value,   switch",
            "names parts,                   flag,   flag_value,   switch_2",
            "names parts 1 2 3 4,           flag,   flag_value,   switch",
            "names either,                  flag,   flag_value,   switch",
            "names either 1 2 3 4,          flag,   flag_value,   switch_2",
            "names eitherlast,              flag_2, flag_value,   switch",
            "names eitherlast 1 2 3 4,      flag,   flag_value,   switch",
            "names typed 1,                 flag_2, flag_value,   switch",
            "names mixed apple,             flag,   flag_value,   switch_2",
            "names split true,              flag,   flag_value,   switch_2",
            "literals,                      flag_2, flag_value,   switch_3",
            "literals apple,                flag_2, flag_value,   switch_3",
            "literals switch,               flag,   flag_value,   switch",
            "literals set,                  flag,   flag_value,   switch",
            "literals flag,                 flag,   flag_value,   switch",
    })
    void numbersOnlyTheNodesThatClash(String start, String flag, String value, String toggle) {
        String line = start + " -silent -amount 5";
        var tree = treeOf(line);

        assertEquals(toggle, tree.nodeConsuming(player, line, "-silent"));
        assertEquals(flag, tree.nodeConsuming(player, line, "-amount"));
        assertEquals(value, tree.nodeConsuming(player, line, "5"));
    }

    @ParameterizedTest
    @CsvSource({
            "names switches bob -silent,              bob,    switch",
            "names flags bob -amount 5,               bob,    flag",
            "names values bob -amount 5,              bob,    flag_value",
            "names optionals apple bob 7 -silent,     bob,    switch",
            "names optionals apple bob 7 -silent,     7,      flag",
            "names parts 1 2 3 4 home,                1,      switch",
            "names parts 1 2 3 4 home,                2,      flag",
            "names either spawn home,                 home,   switch",
            "names typed 1 kg -silent,                kg,     flag",
            "names typed true why now,                now,    switch",
            "names mixed apple 7 -silent,             7,      switch",
            "names mixed apple true why,              true,   switch",
            "names split true why -silent,            true,   flag",
            "literals apple,                          apple,  item_2",
            "literals item bob -silent,               item,   item",
            "literals switch bob -silent,             switch, switch",
            "literals flag bob -silent,               flag,   flag",
    })
    void argumentsAndSubcommandsKeepTheirNames(String line, String token, String expected) {
        var tree = treeOf(line);

        assertEquals(expected, tree.nodeConsuming(player, line, token));
        assertEquals(expected, tree.asClient().nodeConsuming(player, line, token));
    }

    /** The second token of such a value takes any word, so only the hints tell the nodes apart. */
    @Test
    void tellsTheNextTokenFromTheNextArgumentAndFromFlags() {
        var tree = new BrigadierHarness(imperat, "names");

        assertEquals(List.of("switch", "switch_2", "switch_3", "flag"), tree.hintsAfter(player, "names either spawn"));
        assertEquals(List.of("switch", "switch_2", "flag"), tree.hintsAfter(player, "names eitherlast spawn"));
    }

    @Test
    void suggestsFlagsBesideArgumentsOfTheSameName() {
        var tree = new BrigadierHarness(imperat, "names");

        assertEquals(List.of("-amount", "-silent"), flagsIn(tree.suggest(player, "names all ")));
        assertEquals(List.of("-amount", "-silent"), flagsIn(tree.suggest(player, "names all a -")));
        assertEquals(List.of("-amount"), flagsIn(tree.suggest(player, "names all a b -silent -")));
        assertEquals(List.of("-silent"), flagsIn(tree.suggest(player, "names all a b c -amount 5 -")));
    }

    private static List<String> flagsIn(List<String> suggestions) {
        return suggestions.stream().filter(suggestion -> suggestion.startsWith("-")).toList();
    }

    private BrigadierHarness treeOf(String line) {
        return new BrigadierHarness(imperat, labelOf(line));
    }

    private static String labelOf(String line) {
        return line.substring(0, line.indexOf(' '));
    }
}
