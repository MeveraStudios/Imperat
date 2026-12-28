package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.bukkit.test.commands.OverloadPermissionCmd;
import studio.mevera.imperat.bukkit.test.commands.SameNameDifferentTypeCmd;

class BukkitBrigadierOverloadPermissionTest {

    private TestImperatPlugin plugin;
    private BukkitImperat<BukkitCommandSource> imperat;
    private PlayerMock player;

    @BeforeEach
    void setUp() {
        var server = MockBukkit.mock();
        plugin = MockBukkit.load(TestImperatPlugin.class);
        imperat = plugin.getImperat();
        imperat.registerCommand(new OverloadPermissionCmd());
        imperat.registerCommand(new SameNameDifferentTypeCmd());
        player = server.addPlayer("TestPlayer");
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    private void grant(String permission) {
        player.addAttachment(plugin, permission, true);
    }

    @Test
    void shorterOverloadIsUsableWithOnlyItsPermission() {
        grant("overload.two");
        var tree = new BrigadierHarness(imperat, "overload");

        assertTrue(tree.accepts(player, "overload a b"));
        assertFalse(tree.accepts(player, "overload a b c"));
    }

    @Test
    void longerOverloadIsUsableWithOnlyItsPermission() {
        grant("overload.three");
        var tree = new BrigadierHarness(imperat, "overload");

        assertTrue(tree.accepts(player, "overload a b c"));
    }

    @Test
    void nothingIsUsableWithoutAnyPermission() {
        var tree = new BrigadierHarness(imperat, "overload");

        assertFalse(tree.accepts(player, "overload a b"));
        assertFalse(tree.accepts(player, "overload a b c"));
    }

    @Test
    void sameNamedArgumentsKeepBothPermissions() {
        grant("samename.int");
        assertTrue(new BrigadierHarness(imperat, "samename").accepts(player, "samename 1 x"));
    }

    @Test
    void sameNamedArgumentsKeepBothPermissionsForTheOtherOverload() {
        grant("samename.bool");
        assertTrue(new BrigadierHarness(imperat, "samename").accepts(player, "samename true x"));
    }
}
