package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.backend.modern.ModernPaperBrigadierManager;
import studio.mevera.imperat.bukkit.test.commands.SameNamedOverloadsCmd;

import java.util.List;

/** Overloads may share an argument name, whatever the types of the two arguments are. */
class BukkitBrigadierSameNamedOverloadsTest {

    private TestImperatPlugin plugin;
    private BukkitImperat<BukkitCommandSource> imperat;
    private PlayerMock player;

    @BeforeEach
    void setUp() {
        var server = MockBukkit.mock();
        plugin = MockBukkit.load(TestImperatPlugin.class);
        imperat = plugin.getImperat();
        imperat.registerCommand(new SameNamedOverloadsCmd());
        player = server.addPlayer("TestPlayer");
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "same note true",
            "same note hello",
            "same note hello big world",
            "same flagged true -silent",
            "same flagged -silent true",
            "same flagged hello big world",
            "same flagged hello big world -silent",
            "same flagged -silent hello big world",
            "same deep 1 true",
            "same deep true hello",
            "same deep true hello big world",
            "same optional apple",
            "same optional apple true",
            "same optional apple 7 hello big world",
            "same taken true",
            "same taken 7",
            "same taken hello big world",
    })
    void acceptsWhatTheCommandAccepts(String line) {
        assertFalse(imperat.execute(imperat.wrapSender(player), line).hasFailed(), line);

        var words = new BrigadierHarness(imperat, "same");
        assertTrue(words.accepts(player, line), line);
        assertTrue(words.asClient().accepts(player, line), line);

        var natives = BrigadierHarness.withNativeTypes(imperat, "same");
        assertTrue(natives.accepts(player, line), line);
        assertTrue(natives.asClient().accepts(player, line), line);

        assertTrue(onModernPaper().accepts(player, line), line);
    }

    @Test
    void numbersAnArgumentThatTakesOtherInput() {
        for (var tree : List.of(new BrigadierHarness(imperat, "same"), onModernPaper())) {
            assertEquals(List.of("text", "text_2"), tree.hintsAfter(player, "same note").stream().sorted().toList());
            assertEquals("text", tree.nodeConsuming(player, "same optional apple 7 hello", "7"));
            assertEquals(
                    List.of("text", "text_2", "text_3"),
                    tree.hintsAfter(player, "same taken").stream().sorted().toList()
            );
        }
    }

    @Test
    void sharesOneHintBetweenArgumentsThatTakeAnyWord() {
        grant("same.number");
        grant("same.state");

        assertEquals(List.of("value"), new BrigadierHarness(imperat, "same").hintsAfter(player, "same words"));
        assertEquals(List.of("value"), onModernPaper().hintsAfter(player, "same words"));
        // A player who may only use the second overload gets it as value_2, because it has to ask the server then.
        assertEquals(
                List.of("value", "value_3"),
                BrigadierHarness.withNativeTypes(imperat, "same").hintsAfter(player, "same words").stream().sorted().toList()
        );
    }

    @Test
    void suggestsTheValuesOfEveryOverload() {
        grant("same.number");
        grant("same.state");
        var tree = new BrigadierHarness(imperat, "same");

        assertEquals(List.of("10", "20", "false", "true"), tree.suggest(player, "same words "));
        assertEquals(List.of("true"), tree.suggest(player, "same words t"));
    }

    @Test
    void suggestsNothingFromAnOverloadThePlayerMayNotUse() {
        grant("same.state");

        assertEquals(List.of("false", "true"), new BrigadierHarness(imperat, "same").suggest(player, "same words "));
    }

    private BrigadierHarness onModernPaper() {
        return new BrigadierHarness(new ModernPaperBrigadierManager<>(imperat), imperat, "same");
    }

    private void grant(String permission) {
        player.addAttachment(plugin, permission, true);
    }
}
