package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.annotations.types.PathwayCommand;
import studio.mevera.imperat.exception.InvalidCommandClassException;

/** What a {@link PathwayCommand} method may declare as its first parameter on Bukkit. */
class BukkitPathwaySourceTest {

    private PlayerMock player;
    private BukkitImperat<BukkitCommandSource> imperat;

    @BeforeEach
    void setUp() {
        ServerMock server = MockBukkit.mock();
        imperat = MockBukkit.load(TestImperatPlugin.class).getImperat();
        player = server.addPlayer("Steve");
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    private String run(String line) {
        imperat.execute(imperat.wrapSender(player), line);
        return player.nextMessage();
    }

    @Test
    void acceptsEveryTypeAPlayerCanBeSeenAs() {
        imperat.registerCommand(new Stats());

        assertEquals("source 1", run("stats source 1"));
        assertEquals("player 2", run("stats player 2"));
        assertEquals("offline Steve 3", run("stats offline 3"));
    }

    @Test
    void rejectsAnArgumentInPlaceOfTheSource() {
        var failure = assertThrows(InvalidCommandClassException.class, () -> imperat.registerCommand(new NoSource()));

        assertTrue(failure.getMessage().contains("'stats(OfflinePlayer)'"), failure.getMessage());
        assertNull(imperat.getCommand("stats"));
    }

    public static class Stats {

        @PathwayCommand("stats source <page>")
        public void source(BukkitCommandSource source, int page) {
            source.reply("source " + page);
        }

        @PathwayCommand("stats player <page>")
        public void player(Player player, int page) {
            player.sendMessage("player " + page);
        }

        @PathwayCommand("stats offline <page>")
        public void offline(OfflinePlayer player, int page) {
            player.getPlayer().sendMessage("offline " + player.getName() + " " + page);
        }
    }

    public static class NoSource {

        @PathwayCommand("stats <target>")
        public void stats(OfflinePlayer target) {
        }
    }
}
