package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.InternalBukkitCommand;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.permissions.PermissionsData;

/** The server's own command object has to agree with the whole permission expression. */
class BukkitPermissionExpressionTest {

    private ServerMock server;
    private TestImperatPlugin plugin;
    private BukkitImperat<BukkitCommandSource> imperat;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        plugin = MockBukkit.load(TestImperatPlugin.class);
        imperat = plugin.getImperat();
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @ParameterizedTest
    @CsvSource({
            "mod.ban|admin.ban, admin.ban, true",
            "mod.ban|admin.ban, mod.ban, true",
            "mod.ban|admin.ban, other, false",
            "!banned, other, true",
            "!banned, banned, false",
            "(admin.ban|mod.ban)&!banned, mod.ban, true",
    })
    void testsTheWholeExpression(String expression, String held, boolean allowed) {
        imperat.registerCommand(Command.<BukkitCommandSource>create(imperat, "guarded")
                                        .permission(PermissionsData.fromText(expression))
                                        .build());
        var player = server.addPlayer("TestPlayer");
        player.addAttachment(plugin, held, true);

        // The command object of the legacy and plain Spigot backends.
        var registered = new InternalBukkitCommand<>(imperat, imperat.getCommand("guarded"));

        assertEquals(allowed, registered.testPermissionSilent(player));
        assertNull(registered.getPermission());
    }
}
