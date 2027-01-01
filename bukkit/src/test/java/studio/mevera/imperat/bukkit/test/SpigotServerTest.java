package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.bukkit.command.CommandMap;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.event.HandlerList;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.mockbukkit.mockbukkit.MockBukkit;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitConfigBuilder;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.BukkitUtil;
import studio.mevera.imperat.backend.capability.BukkitCapability;

import java.util.List;
import java.util.Set;

/** Runs each test on a simulated Spigot server, with a plugin whose Imperat uses the Commodore backend. */
abstract class SpigotServerTest {

    protected static final Set<String> NOT_ON_SPIGOT = Set.of(
            "org.bukkit.entity.Warden",
            "io.papermc.paper.command.brigadier.Commands",
            "io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents"
    );
    private static final List<String> COMMODORE_CLASSES = List.of(
            "studio.mevera.imperat.backend.capability.impl.",
            "studio.mevera.imperat.commodore.",
            "studio.mevera.imperat.util.reflection.Reflections"
    );

    protected CraftServer server;
    protected BukkitImperat<BukkitCommandSource> imperat;
    private CommandMap otherServersCommandMap;
    private Plugin plugin;

    @BeforeEach
    void startServer() {
        server = MockBukkit.mock(new CraftServer());
        otherServersCommandMap = BukkitUtil.COMMAND_MAP;
        BukkitUtil.COMMAND_MAP = server.spigotCommandMap();
        enablePlugin(NOT_ON_SPIGOT);
    }

    @AfterEach
    void stopServer() {
        BukkitUtil.COMMAND_MAP = otherServersCommandMap;
        MockBukkit.unmock();
    }

    protected void enablePlugin(Set<String> missingClasses) {
        plugin = SimulatedServer.without(missingClasses, COMMODORE_CLASSES).plugin(MockBukkit.createMockPlugin("Greeter"));
        imperat = createImperat(BukkitImperat.builder(plugin));
        assertEquals(BukkitCapability.COMMODORE_BRIGADIER, imperat.capability());
        server.setTabCompleter((sender, line) -> imperat.autoComplete(imperat.wrapSender(sender), line).join());
    }

    protected BukkitImperat<BukkitCommandSource> createImperat(BukkitConfigBuilder<BukkitCommandSource> builder) {
        return builder.build();
    }

    protected void disablePlugin() {
        server.getPluginManager().callEvent(new PluginDisableEvent(plugin));
        HandlerList.unregisterAll(plugin);
    }
}
