package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.bukkit.test.commands.LocationCmd;

/** A location that cannot be parsed has to be answered with a message. */
class BukkitLocationMessageTest {

    private BukkitImperat<BukkitCommandSource> imperat;
    private PlayerMock player;

    @BeforeEach
    void setUp() {
        var server = MockBukkit.mock();
        imperat = MockBukkit.load(TestImperatPlugin.class).getImperat();
        imperat.registerCommand(new LocationCmd());
        player = server.addPlayer("TestPlayer");
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @ParameterizedTest
    @CsvSource({
            "whereto nowhere;1;2;3, nowhere",
            "whereto wrong, Wrong location format",
    })
    void repliesWithTheReason(String line, String expected) {
        imperat.execute(imperat.wrapSender(player), line);

        String reply = player.nextMessage();
        assertNotNull(reply, line);
        assertTrue(reply.contains(expected), reply);
    }
}
