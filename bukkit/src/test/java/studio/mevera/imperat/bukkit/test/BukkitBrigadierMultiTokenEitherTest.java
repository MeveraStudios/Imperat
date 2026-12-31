package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import studio.mevera.imperat.bukkit.test.commands.EitherCoordCmd;
import studio.mevera.imperat.bukkit.test.commands.QuadCoord;
import studio.mevera.imperat.bukkit.test.commands.QuadCoordArgumentType;

class BukkitBrigadierMultiTokenEitherTest {

    private BrigadierHarness tree;
    private PlayerMock player;

    @BeforeEach
    void setUp() {
        var server = MockBukkit.mock();
        var imperat = MockBukkit.load(TestImperatPlugin.class).getImperat();
        imperat.config().registerArgType(QuadCoord.class, new QuadCoordArgumentType());
        imperat.registerCommand(new EitherCoordCmd());
        player = server.addPlayer("TestPlayer");
        tree = new BrigadierHarness(imperat, "either");
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "either last home",
            "either last 1 2 3 4",
            "either then home red",
            "either then 1 2 3 4 red",
            "either opt home",
            "either opt home red",
            "either opt 1 2 3 4",
            "either opt 1 2 3 4 red",
            "either wrap home red",
            "either wrap 1 2 3 4 red",
    })
    void acceptsEveryTokenCountOfEither(String line) {
        assertTrue(tree.accepts(player, line), line);
    }
}
