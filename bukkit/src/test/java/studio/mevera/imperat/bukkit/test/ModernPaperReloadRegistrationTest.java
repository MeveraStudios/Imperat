package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import io.papermc.paper.plugin.lifecycle.event.registrar.ReloadableRegistrarEvent;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.command.brigadier.PaperCommandsMock;
import org.mockbukkit.mockbukkit.plugin.lifecycle.event.LifecycleEventRunnerMock;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.backend.capability.impl.ModernPaperRegistration;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;

/** Paper builds a new command dispatcher and fires {@code COMMANDS} again on every data reload. */
class ModernPaperReloadRegistrationTest {

    private BukkitImperat<BukkitCommandSource> imperat;
    private ModernPaperRegistration<BukkitCommandSource> registration;

    @BeforeEach
    void setUp() {
        MockBukkit.mock();
        LifecycleEventRunnerMock.INSTANCE.reset();
        PaperCommandsMock.INSTANCE.newDispatcher();
        var plugin = MockBukkit.load(ReloadTestPlugin.class);
        imperat = plugin.getImperat();
        registration = plugin.getRegistration();
    }

    @AfterEach
    void tearDown() {
        LifecycleEventRunnerMock.INSTANCE.reset();
        MockBukkit.unmock();
    }

    @Test
    void registersQueuedCommandsAgainAfterAReload() {
        registration.registerCommand(command("kept"));

        fireCommandsEvent(ReloadableRegistrarEvent.Cause.INITIAL);
        assertNotNull(node("kept"), "registered on the first event");

        reload();
        assertNotNull(node("kept"), "registered again after a reload");
    }

    @Test
    void leavesAnUnregisteredCommandOutOfTheNextReload() {
        var command = command("gone");
        registration.registerCommand(command);
        fireCommandsEvent(ReloadableRegistrarEvent.Cause.INITIAL);

        registration.unregisterCommand(command);
        reload();

        assertNull(node("gone"));
    }

    private Command<BukkitCommandSource> command(String name) {
        return Command.create(imperat, name)
                       .pathway(CommandPathway.<BukkitCommandSource>builder().execute((source, context) -> {
                       }))
                       .build();
    }

    private void reload() {
        PaperCommandsMock.INSTANCE.newDispatcher();
        fireCommandsEvent(ReloadableRegistrarEvent.Cause.RELOAD);
    }

    private void fireCommandsEvent(ReloadableRegistrarEvent.Cause cause) {
        LifecycleEventRunnerMock.INSTANCE.callReloadableRegistrarEvent(
                LifecycleEvents.COMMANDS, PaperCommandsMock.INSTANCE, Plugin.class, cause);
    }

    private Object node(String name) {
        return PaperCommandsMock.INSTANCE.getDispatcherInternal().getRoot().getChild(name);
    }
}
