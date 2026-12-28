package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import studio.mevera.imperat.bukkit.test.commands.SwitchAndFlagCmd;

import java.util.List;

class BukkitBrigadierSwitchThenValueFlagTest {

    private BrigadierHarness tree;
    private PlayerMock player;

    @BeforeEach
    void setUp() {
        var server = MockBukkit.mock();
        var imperat = MockBukkit.load(TestImperatPlugin.class).getImperat();
        imperat.registerCommand(new SwitchAndFlagCmd());
        player = server.addPlayer("TestPlayer");
        tree = new BrigadierHarness(imperat, "swflag");
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "swflag apple -silent -amount 5",
            "swflag -silent -amount 5 apple",
            "swflag -silent -force -amount 5 apple",
            "swflag apple -silent -force",
            "swflag apple -amount 5 -silent",
            "swflag apple -amount=5 -silent",
            "swflag apple -silent -amount=5",
            "swflag -silent apple",
            "swflag apple steve -silent -amount 5",
            "swflag apple -silent steve -amount 5",
    })
    void acceptsSwitchesAndValueFlagsInAnyOrder(String line) {
        assertTrue(tree.accepts(player, line), line);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "swflag apple -silent -amount 5",
            "swflag -silent -amount 5 apple",
            "swflag -silent -force -amount 5 apple",
            "swflag apple -amount 5 -silent",
            "swflag apple steve -silent -amount 5",
            "swflag apple -silent steve -amount 5",
    })
    void readsTheTokenAfterAValueFlagAsItsValue(String line) {
        assertEquals("flag_value", tree.nodeConsuming(player, line, "5"), line);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "swflag -silent apple",
            "swflag -amount=5 apple",
            "swflag apple -silent steve",
    })
    void readsNoValueAfterASwitchOrAnInlineFlag(String line) {
        String last = line.substring(line.lastIndexOf(' ') + 1);
        String expected = last.equals("steve") ? "target" : "item";
        assertEquals(expected, tree.nodeConsuming(player, line, last), line);
    }

    @Test
    void suggestsFlagValuesAfterASwitch() {
        List<String> suggestions = tree.suggest(player, "swflag apple -silent -amount ");

        assertTrue(suggestions.containsAll(List.of("1", "64")), suggestions.toString());
    }
}
