package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.papermc.paper.ServerBuildInfo;
import org.bukkit.Bukkit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockbukkit.mockbukkit.MockBukkit;

import java.util.List;
import java.util.Set;

class VersionTest {

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @ParameterizedTest
    @CsvSource(textBlock = """
            1.8.8-R0.1-SNAPSHOT,       1.8.8,   1,  8,  8
            1.13-R0.1-SNAPSHOT,        1.13,    1,  13, 0
            1.13-pre7-R0.1-SNAPSHOT,   1.13,    1,  13, 0
            1.21-R0.1-SNAPSHOT,        1.21,    1,  21, 0
            1.21.4-R0.1-SNAPSHOT,      1.21.4,  1,  21, 4
            1.21.11-R0.2-SNAPSHOT,     1.21.11, 1,  21, 11
            26.1-R0.1-SNAPSHOT,        26.1,    26, 1,  0
            26.4.build.12-alpha,       26.4,    26, 4,  0
            26.4-rc-1.build.5-alpha,   26.4,    26, 4,  0
            26.4.1.build.94-beta,      26.4.1,  26, 4,  1
            26.4.local-SNAPSHOT,       26.4,    26, 4,  0
            26.4.1.local-SNAPSHOT,     26.4.1,  26, 4,  1
            """)
    void parsesTheBukkitVersion(String bukkitVersion, String exact, int major, int minor, int patch) throws Exception {
        Class<?> version = versionOn(bukkitVersion);

        assertEquals(exact, version.getField("VERSION_EXACT").get(null));
        assertEquals(major, version.getField("MAJOR").getInt(null));
        assertEquals(minor, version.getField("MINOR").getInt(null));
        assertEquals(patch, version.getField("PATCH").getInt(null));
    }

    @Test
    void comparesTwoPartVersionsAsPatchZero() throws Exception {
        Class<?> version = versionOn("1.21-R0.1-SNAPSHOT");

        assertTrue(check(version, "is", 1, 21, 0));
        assertTrue(check(version, "isOrOver", 1, 21, 0));
        assertTrue(check(version, "isOrBelow", 1, 21, 0));
        assertFalse(check(version, "isOver", 1, 21, 0));
        assertFalse(check(version, "isBelow", 1, 21, 0));
        assertTrue(check(version, "isBelow", 1, 21, 1));
        assertTrue(check(version, "isOver", 1, 20, 6));
    }

    @Test
    void ordersYearVersionsAfterEveryOneDotVersion() throws Exception {
        Class<?> version = versionOn("26.1.build.3-alpha");

        assertTrue(check(version, "isOver", 1, 21, 11));
        assertFalse(check(version, "isBelow", 1, 21, 4));
        assertTrue(check(version, "isBelow", 26, 4, 0));
    }

    /** Reads the version numbers, which therefore have to be known first. */
    @ParameterizedTest
    @CsvSource(textBlock = """
            1.12.2-R0.1-SNAPSHOT,  true,  false
            1.13-R0.1-SNAPSHOT,    true,  true
            1.21.4-R0.1-SNAPSHOT,  true,  true
            26.4.build.12-alpha,   true,  true
            1.12.2-R0.1-SNAPSHOT,  false, false
            1.21.4-R0.1-SNAPSHOT,  false, false
            """)
    void knowsTheAsynchronousTabCompletionOfPaper(String bukkitVersion, boolean hasEvent, boolean expected) throws Exception {
        SimulatedServer.start(bukkitVersion, Set.of());
        Set<String> missingClasses = hasEvent ? Set.of() : Set.of("com.destroystokyo.paper.event.server.AsyncTabCompleteEvent");
        Class<?> version = SimulatedServer.without(missingClasses, List.of("studio.mevera.imperat."))
                                   .loadClass("studio.mevera.imperat.Version");

        assertEquals(expected, version.getField("SUPPORTS_PAPER_ASYNC_TAB_COMPLETION").getBoolean(null));
    }

    /** A Paper bootstrapper runs before there is a server to ask. */
    @Test
    void knowsTheVersionBeforeTheServerExists() throws Exception {
        MockBukkit.unmock();
        assertNull(Bukkit.getServer());

        Class<?> version = SimulatedServer.without(Set.of(), List.of("studio.mevera.imperat."))
                                   .loadClass("studio.mevera.imperat.Version");

        assertEquals(ServerBuildInfo.buildInfo().minecraftVersionId(), version.getField("VERSION_EXACT").get(null));
        assertTrue(check(version, "isOrOver", 1, 21, 4));
        assertTrue(version.getField("SUPPORTS_PAPER_ASYNC_TAB_COMPLETION").getBoolean(null));
    }

    private static Class<?> versionOn(String bukkitVersion) throws ClassNotFoundException {
        return SimulatedServer.start(bukkitVersion, Set.of()).loadClass("studio.mevera.imperat.Version");
    }

    private static boolean check(Class<?> version, String comparison, int major, int minor, int patch) throws Exception {
        return (boolean) version.getMethod(comparison, int.class, int.class, int.class).invoke(null, major, minor, patch);
    }
}
