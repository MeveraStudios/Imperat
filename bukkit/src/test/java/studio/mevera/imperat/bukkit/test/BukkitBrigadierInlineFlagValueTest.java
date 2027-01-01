package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.RootCommand;

class BukkitBrigadierInlineFlagValueTest {

    private ServerMock server;
    private BukkitImperat<BukkitCommandSource> imperat;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        Plugin plugin = MockBukkit.createMockPlugin();
        imperat = BukkitImperat.builder(plugin).build();
        imperat.registerCommand(new Kick());
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    /** The node of the flag has to take the quoted value along, spaces included. */
    @Test
    void acceptsAQuotedInlineValueWithSpaces() {
        PlayerMock player = server.addPlayer();
        BrigadierHarness harness = new BrigadierHarness(imperat, "kick");

        assertTrue(harness.accepts(player, "kick Bob -r=\"very rude\""));
        assertTrue(harness.accepts(player, "kick Bob -r='very rude'"));
        assertTrue(harness.accepts(player, "kick -r=\"very rude\" Bob"));
    }

    @RootCommand("kick")
    public static class Kick {

        @Execute
        public void run(BukkitCommandSource source, String target, @Flag("r") String reason) {
        }
    }
}
