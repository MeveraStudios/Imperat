package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.plugin.lifecycle.event.registrar.ReloadableRegistrarEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.command.brigadier.PaperCommandsMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.plugin.lifecycle.event.LifecycleEventRunnerMock;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.backend.capability.BukkitCapability;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;

/** Commands that come and go while the server runs, outside of Paper's {@code COMMANDS} event. */
class ModernPaperLateRegistrationTest {

    private static final String NAMESPACE = "reloadtestplugin:";

    @RootCommand({"early", "e"})
    public static class Early {
        @Execute
        public void run(BukkitCommandSource source) {
        }
    }

    @RootCommand({"late", "l"})
    public static class Late {
        @Execute
        public void run(BukkitCommandSource source) {
        }

        @SubCommand("set")
        public void set(BukkitCommandSource source, @Named("amount") int amount) {
        }
    }

    private static final class CountingPlayer extends PlayerMock {
        private int treesSent;

        CountingPlayer(PaperServerMock server) {
            super(server, "Steve", UUID.randomUUID());
        }

        @Override
        public void updateCommands() {
            treesSent++;
        }
    }

    private final List<String> warnings = new ArrayList<>();
    private PaperServerMock server;
    private ReloadTestPlugin plugin;
    private BukkitImperat<BukkitCommandSource> imperat;

    @AfterEach
    void tearDown() {
        LifecycleEventRunnerMock.INSTANCE.reset();
        MockBukkit.unmock();
    }

    private void start(PaperServerMock.Registrar registrar) {
        server = MockBukkit.mock(new PaperServerMock(registrar));
        LifecycleEventRunnerMock.INSTANCE.reset();
        PaperCommandsMock.INSTANCE.newDispatcher();
        plugin = MockBukkit.load(ReloadTestPlugin.class);
        imperat = plugin.getImperat();
        assertEquals(BukkitCapability.MODERN_NATIVE_BRIGADIER, imperat.capability());
        plugin.getLogger().addHandler(new Handler() {
            @Override
            public void publish(LogRecord record) {
                if (record.getLevel() == Level.WARNING) {
                    warnings.add(record.getMessage());
                }
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        });
    }

    /** A server whose {@code COMMANDS} event is over. */
    private void startRunning() {
        start(new PaperServerMock.ReopenableRegistrar());
        server.fireCommandsEvent(ReloadableRegistrarEvent.Cause.INITIAL);
    }

    private CountingPlayer join() {
        var player = new CountingPlayer(server);
        server.addPlayer(player);
        return player;
    }

    private void assertRegistered(String... labels) {
        for (String label : labels) {
            assertNotNull(server.node(label), "/" + label);
            assertNotNull(server.node(NAMESPACE + label), "/" + NAMESPACE + label);
        }
    }

    private void assertGone(String... labels) {
        for (String label : labels) {
            assertNull(server.node(label), "/" + label);
            assertNull(server.node(NAMESPACE + label), "/" + NAMESPACE + label);
        }
    }

    @Test
    void aLateCommandWorksAtOnceUnderAllItsLabels() {
        startRunning();

        imperat.registerCommand(new Late());

        assertRegistered("late", "l");
        for (String label : List.of("late", "l", NAMESPACE + "late", NAMESPACE + "l")) {
            assertNotNull(server.node(label).getChild("set").getChild("amount"), "the whole tree of /" + label);
        }
        assertEquals(List.of(), warnings);
    }

    @Test
    void theRegistrarIsClosedAgainAfterwards() {
        startRunning();

        imperat.registerCommand(new Late());

        assertThrows(IllegalStateException.class, server.registrar()::getDispatcher);
    }

    @Test
    void anUnregisteredCommandIsGoneAtOnce() {
        start(new PaperServerMock.ReopenableRegistrar());
        imperat.registerCommand(new Early());
        server.fireCommandsEvent(ReloadableRegistrarEvent.Cause.INITIAL);
        imperat.registerCommand(new Late());
        assertRegistered("early", "e", "late", "l");

        imperat.unregisterCommand("early");
        assertGone("early", "e");
        assertRegistered("late", "l");

        imperat.unregisterCommand("late");
        assertGone("late", "l");
    }

    @Test
    void labelsOfAnotherPluginStayItsOwn() {
        start(new PaperServerMock.ReopenableRegistrar());
        server.registrar().register(
                MockBukkit.createMockPlugin("Other").getPluginMeta(),
                LiteralArgumentBuilder.<CommandSourceStack>literal("l").build(), null, List.of());
        var other = server.node("l");
        server.fireCommandsEvent(ReloadableRegistrarEvent.Cause.INITIAL);

        imperat.registerCommand(new Late());
        assertSame(other, server.node("l"), "an alias does not take the command of another plugin");
        assertNotNull(server.node(NAMESPACE + "l"));

        imperat.unregisterCommand("late");
        imperat.registerCommand(new Early());
        imperat.unregisterAllCommands();

        assertSame(other, server.node("l"));
        assertNotNull(server.node("other:l"));
        assertNull(server.node(NAMESPACE + "l"));
        assertGone("late", "early", "e");
    }

    @Test
    void aCommandCanComeBack() {
        startRunning();

        imperat.registerCommand(new Late());
        imperat.unregisterCommand("late");
        imperat.registerCommand(new Late());

        assertRegistered("late", "l");
    }

    @Test
    void aReloadRegistersExactlyTheCurrentCommands() {
        start(new PaperServerMock.ReopenableRegistrar());
        imperat.registerCommand(new Early());
        server.fireCommandsEvent(ReloadableRegistrarEvent.Cause.INITIAL);
        imperat.registerCommand(new Late());
        imperat.unregisterCommand("early");

        server.finishReload();

        assertGone("early", "e");
        assertRegistered("late", "l");
    }

    @Test
    void onlinePlayersGetOneNewTreeForAllChangesOfATick() {
        startRunning();
        var player = join();

        imperat.registerCommand(new Early());
        imperat.registerCommand(new Late());
        assertEquals(0, player.treesSent, "not while more commands may follow");
        server.runNextTick();
        assertEquals(1, player.treesSent);

        imperat.unregisterCommand("early");
        server.runNextTick();
        assertEquals(2, player.treesSent);
    }

    @Test
    void playersGetNoTreeForCommandsRegisteredBeforeTheEvent() {
        start(new PaperServerMock.ReopenableRegistrar());
        var player = join();

        imperat.registerCommand(new Early());
        imperat.unregisterCommand("early");
        server.runNextTick();

        assertEquals(0, player.treesSent);
    }

    @Test
    void playersGetTheirNewTreeBeforeThePluginIsGone() {
        startRunning();
        var player = join();
        imperat.registerCommand(new Late());
        server.runNextTick();

        server.getPluginManager().callEvent(new PluginDisableEvent(plugin));

        assertGone("late", "l");
        assertEquals(2, player.treesSent);
    }

    @Test
    void aStoppingServerSendsNoTrees() {
        startRunning();
        imperat.registerCommand(new Late());
        var player = join();
        server.stop();

        server.getPluginManager().callEvent(new PluginDisableEvent(plugin));

        assertEquals(0, player.treesSent);
    }

    @Test
    void aCommandStaysRegisteredWhenThePlayersCannotBeUpdated() {
        startRunning();
        join();
        server.rejectTasks();

        assertDoesNotThrow(() -> imperat.registerCommand(new Late()));

        assertRegistered("late", "l");
        assertEquals(1, warnings.size(), warnings::toString);
    }

    @Test
    void registeringTheSameCommandAgainRenewsItsAliases() {
        startRunning();
        imperat.registerCommand(new Late());
        var aliases = List.of(server.node("l"), server.node(NAMESPACE + "l"));

        imperat.updateCommand(imperat.getCommand("late"));

        assertRegistered("late", "l");
        assertNotSame(aliases.get(0), server.node("l"));
        assertNotSame(aliases.get(1), server.node(NAMESPACE + "l"));
    }

    @Test
    void anotherThreadLeavesTheTreeToTheServerThread() throws InterruptedException {
        startRunning();

        onAnotherThread(() -> imperat.registerCommand(new Late()));
        assertGone("late", "l");

        server.runNextTick();
        assertRegistered("late", "l");
    }

    @Test
    void aCommandUnregisteredBeforeTheServerThreadGotToItStaysAway() throws InterruptedException {
        startRunning();

        onAnotherThread(() -> {
            imperat.registerCommand(new Late());
            imperat.unregisterCommand("late");
        });
        server.runNextTick();

        assertGone("late", "l");
    }

    @Test
    void aCommandRegisteredWhileTheServerReloadsArrivesWithTheReload() {
        startRunning();
        var next = server.prepareReload();

        imperat.registerCommand(new Late());

        assertNull(next.getRoot().getChild("late"), "another thread is building this tree");
        assertGone("late", "l");
        server.finishReload();
        assertRegistered("late", "l");
    }

    @Test
    void aServerWithoutAWayInGetsAWarningInsteadOfAnException() {
        start(new PaperServerMock.Registrar());
        server.fireCommandsEvent(ReloadableRegistrarEvent.Cause.INITIAL);

        assertDoesNotThrow(() -> imperat.registerCommand(new Late()));

        assertGone("late", "l");
        assertEquals(1, warnings.size(), warnings::toString);
        assertTrue(warnings.getFirst().contains("/late"), warnings::toString);

        server.finishReload();
        assertRegistered("late", "l");
    }

    private static void onAnotherThread(Runnable task) throws InterruptedException {
        var thread = new Thread(task);
        thread.start();
        thread.join();
    }
}
