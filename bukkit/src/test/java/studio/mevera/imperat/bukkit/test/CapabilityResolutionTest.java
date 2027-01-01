package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import studio.mevera.imperat.backend.capability.BukkitCapability;

import java.util.HashSet;
import java.util.Set;

/** Which registration backend each server version gets, given the classes that server ships. */
class CapabilityResolutionTest {

    private static final String BRIGADIER = "com.mojang.brigadier.tree.CommandNode";
    private static final String REGISTERED_EVENT = "com.destroystokyo.paper.event.brigadier.CommandRegisteredEvent";
    private static final String WARDEN = "org.bukkit.entity.Warden";
    private static final String COMMANDS = "io.papermc.paper.command.brigadier.Commands";
    private static final String LIFECYCLE_EVENTS = "io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents";
    private static final Set<String> PROBED_CLASSES =
            Set.of(BRIGADIER, REGISTERED_EVENT, WARDEN, COMMANDS, LIFECYCLE_EVENTS);

    /** The sets of probed classes found on real servers, oldest first per platform. */
    enum ServerClasses {
        NO_BRIGADIER(),
        SPIGOT(BRIGADIER),
        SPIGOT_WARDEN(BRIGADIER, WARDEN),
        PAPER_EVENT(BRIGADIER, REGISTERED_EVENT),
        PAPER_EVENT_WARDEN(BRIGADIER, REGISTERED_EVENT, WARDEN),
        PAPER_LIFECYCLE(BRIGADIER, REGISTERED_EVENT, WARDEN, LIFECYCLE_EVENTS),
        PAPER_COMMANDS_API(BRIGADIER, REGISTERED_EVENT, WARDEN, COMMANDS, LIFECYCLE_EVENTS);

        private final Set<String> present;

        ServerClasses(String... present) {
            this.present = Set.of(present);
        }

        Set<String> missing() {
            Set<String> missing = new HashSet<>(PROBED_CLASSES);
            missing.removeAll(present);
            return missing;
        }
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @ParameterizedTest(name = "{0} with the classes of {1}")
    @CsvSource(textBlock = """
            1.8.8-R0.1-SNAPSHOT,        NO_BRIGADIER,       PLAIN_COMMAND_MAP
            1.12.2-R0.1-SNAPSHOT,       NO_BRIGADIER,       PLAIN_COMMAND_MAP
            1.13-R0.1-SNAPSHOT,         NO_BRIGADIER,       PLAIN_COMMAND_MAP
            1.13-R0.1-SNAPSHOT,         SPIGOT,             COMMODORE_BRIGADIER
            1.13.0-R0.1-SNAPSHOT,       SPIGOT,             COMMODORE_BRIGADIER
            1.13.1-R0.1-SNAPSHOT,       SPIGOT,             COMMODORE_BRIGADIER
            1.13.2-R0.1-SNAPSHOT,       SPIGOT,             COMMODORE_BRIGADIER
            1.14-R0.1-SNAPSHOT,         SPIGOT,             COMMODORE_BRIGADIER
            1.16.5-R0.1-SNAPSHOT,       SPIGOT,             COMMODORE_BRIGADIER
            1.17-R0.1-SNAPSHOT,         SPIGOT,             COMMODORE_BRIGADIER
            1.18.2-R0.1-SNAPSHOT,       SPIGOT,             COMMODORE_BRIGADIER
            1.19-R0.1-SNAPSHOT,         SPIGOT_WARDEN,      PLAIN_COMMAND_MAP
            1.21-R0.1-SNAPSHOT,         SPIGOT_WARDEN,      PLAIN_COMMAND_MAP
            1.21.3-R0.1-SNAPSHOT,       SPIGOT_WARDEN,      PLAIN_COMMAND_MAP
            1.21.4-R0.1-SNAPSHOT,       SPIGOT_WARDEN,      PLAIN_COMMAND_MAP
            1.21.11-R0.1-SNAPSHOT,      SPIGOT_WARDEN,      PLAIN_COMMAND_MAP
            26.1-R0.1-SNAPSHOT,         SPIGOT_WARDEN,      PLAIN_COMMAND_MAP
            26.4.1-R0.1-SNAPSHOT,       SPIGOT_WARDEN,      PLAIN_COMMAND_MAP

            1.13-R0.1-SNAPSHOT,         PAPER_EVENT,        PAPER_LEGACY_BRIGADIER
            1.13.0-R0.1-SNAPSHOT,       PAPER_EVENT,        PAPER_LEGACY_BRIGADIER
            1.13.1-R0.1-SNAPSHOT,       PAPER_EVENT,        PAPER_LEGACY_BRIGADIER
            1.13.2-R0.1-SNAPSHOT,       PAPER_EVENT,        PAPER_LEGACY_BRIGADIER
            1.18.2-R0.1-SNAPSHOT,       PAPER_EVENT,        PAPER_LEGACY_BRIGADIER
            1.19-R0.1-SNAPSHOT,         PAPER_EVENT_WARDEN, PAPER_LEGACY_BRIGADIER
            1.20.4-R0.1-SNAPSHOT,       PAPER_EVENT_WARDEN, PAPER_LEGACY_BRIGADIER
            1.20.5-R0.1-SNAPSHOT,       PAPER_LIFECYCLE,    PAPER_LEGACY_BRIGADIER
            1.20.6-R0.1-SNAPSHOT,       PAPER_LIFECYCLE,    PAPER_LEGACY_BRIGADIER
            1.20.6-R0.1-SNAPSHOT,       PAPER_COMMANDS_API, MODERN_NATIVE_BRIGADIER
            1.21-R0.1-SNAPSHOT,         PAPER_COMMANDS_API, MODERN_NATIVE_BRIGADIER
            1.21.1-R0.1-SNAPSHOT,       PAPER_COMMANDS_API, MODERN_NATIVE_BRIGADIER
            1.21.3-R0.1-SNAPSHOT,       PAPER_COMMANDS_API, MODERN_NATIVE_BRIGADIER
            1.21.4-R0.1-SNAPSHOT,       PAPER_COMMANDS_API, MODERN_NATIVE_BRIGADIER
            1.21.5-R0.1-SNAPSHOT,       PAPER_COMMANDS_API, MODERN_NATIVE_BRIGADIER
            1.21.10-R0.1-SNAPSHOT,      PAPER_COMMANDS_API, MODERN_NATIVE_BRIGADIER
            1.21.11-R0.1-SNAPSHOT,      PAPER_COMMANDS_API, MODERN_NATIVE_BRIGADIER
            26.1.1.build.12-alpha,      PAPER_COMMANDS_API, MODERN_NATIVE_BRIGADIER
            26.4-rc-1.build.5-alpha,    PAPER_COMMANDS_API, MODERN_NATIVE_BRIGADIER
            26.4.build.3-alpha,         PAPER_COMMANDS_API, MODERN_NATIVE_BRIGADIER
            26.4.local-SNAPSHOT,        PAPER_COMMANDS_API, MODERN_NATIVE_BRIGADIER
            """)
    void resolvesTheBackend(String bukkitVersion, ServerClasses classes, BukkitCapability expected) throws Exception {
        assertEquals(expected.name(), resolveOn(SimulatedServer.start(bukkitVersion, classes.missing())));
    }

    /** The name, because the simulated server has its own {@link BukkitCapability} class. */
    private static String resolveOn(SimulatedServer server) throws Exception {
        Object backend = server.loadClass("studio.mevera.imperat.backend.capability.CapabilityResolver")
                                 .getMethod("resolve", Plugin.class)
                                 .invoke(null, server.plugin());
        return backend.getClass().getMethod("kind").invoke(backend).toString();
    }
}
